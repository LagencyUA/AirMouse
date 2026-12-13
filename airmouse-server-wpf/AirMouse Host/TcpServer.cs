using AirMouse_Host.input;
using AirMouse_Host.models;
using AirMouse_Host.net;
using AirMouse_Host.services;
using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace AirMouse_Host
{
    public class TcpServer
    {
        private static readonly JsonSerializerOptions JsonOptions = new() { PropertyNameCaseInsensitive = true };

        private const int AuthTimeoutMs = 5000;
        private const long IdleTimeoutMs = 45000; // client pings every few seconds on TCP and UDP; generous so a locked phone survives short stalls

        private TcpListener? server;
        private readonly AuthManager auth;
        private readonly object sessionLock = new();
        private volatile Session? currentSession;
        private readonly AppSettings Settings;
        private readonly InputService inputService;
        private readonly UdpServer udp;
        private System.Threading.Timer? watchdog;
        private volatile bool isStopping;

        // Very small brute-force guard for the PIN: 5 failures -> 30 s lockout per address.
        private readonly ConcurrentDictionary<IPAddress, (int failures, long lockedUntil)> failed = new();

        public Session? CurrentSession => currentSession;
        public event Action<string>? OnStatusChanged;

        internal MouseHandler Mouse => inputService.Mouse;

        public TcpServer(AppSettings settings, AuthManager authManager)
        {
            auth = authManager;
            Settings = settings;
            inputService = new InputService(SmoothingProfile.FromKey(settings.SmoothingProfile));
            udp = new UdpServer(inputService.Mouse, () => currentSession);
        }

        public void SetSmoothing(SmoothingProfile profile) => inputService.Mouse.SetProfile(profile);

        public async Task StartAsync()
        {
            isStopping = false;
            server = new TcpListener(IPAddress.Any, Settings.Port);
            server.Start();

            // Same port number, UDP. If it cannot be opened the app silently falls back to TCP-only motion.
            udp.Start(Settings.Port);
            watchdog = new System.Threading.Timer(_ => CheckIdle(), null, 3000, 3000);

            OnStatusChanged?.Invoke("Waiting for device to connect");

            try
            {
                while (!isStopping)
                {
                    TcpClient client = await server.AcceptTcpClientAsync();
                    _ = Task.Run(() => HandleClient(client));
                }
            }
            catch (Exception)
            {
                if (isStopping)
                    return;
                throw;
            }
        }

        private void HandleClient(TcpClient client)
        {
            Session? session = null;
            try
            {
                client.NoDelay = true; // Nagle + delayed ACK = 40 ms stalls
                ConfigureKeepAlive(client.Client);
                client.ReceiveTimeout = AuthTimeoutMs; // unauthenticated peers get 5 s, not forever

                var stream = client.GetStream();
                var reader = new StreamReader(stream, new UTF8Encoding(false), false, 4096);

                string? line = reader.ReadLine();
                if (string.IsNullOrEmpty(line) || ReadType(line) != "auth")
                    return; // the old code let unauthenticated sockets drive input while another session was active

                session = HandleAuth(client, stream, line);
                if (session == null)
                    return;

                client.ReceiveTimeout = 0;

                while (!isStopping && ReferenceEquals(currentSession, session))
                {
                    line = reader.ReadLine();
                    if (line == null)
                        break;

                    session.Touch();
                    Execute(session, line);
                }
            }
            catch (Exception ex) when (ex is IOException || ex is ObjectDisposedException || ex is SocketException)
            {
                // peer went away
            }
            catch (Exception ex)
            {
                System.Diagnostics.Debug.WriteLine($"Client error: {ex}");
            }
            finally
            {
                if (session != null && ReferenceEquals(currentSession, session))
                    Disconnect();
                else
                    try { client.Close(); } catch { }
            }
        }

        private static string? ReadType(string json)
        {
            try
            {
                using var doc = JsonDocument.Parse(json);
                return doc.RootElement.TryGetProperty("Type", out var t) ? t.GetString() : null;
            }
            catch (JsonException)
            {
                return null;
            }
        }

        private Session? HandleAuth(TcpClient client, NetworkStream stream, string json)
        {
            AuthPacket? packet;
            try { packet = JsonSerializer.Deserialize<AuthPacket>(json, JsonOptions); }
            catch (JsonException) { return null; }
            if (packet == null) return null;

            var remoteIp = (client.Client.RemoteEndPoint as IPEndPoint)?.Address;
            Session? session = null;
            AuthResponse response;

            lock (sessionLock)
            {
                if (remoteIp != null && IsLockedOut(remoteIp))
                {
                    response = new AuthResponse { Success = false, Message = "too many attempts, try again in 30 s" };
                }
                else if (currentSession != null)
                {
                    response = new AuthResponse { Success = false, Message = "another device is already connected" };
                }
                else if (!auth.Validate(packet.Pin))
                {
                    if (remoteIp != null) RegisterFailure(remoteIp);
                    response = new AuthResponse { Success = false, Message = "invalid pin" };
                }
                else
                {
                    if (remoteIp != null) failed.TryRemove(remoteIp, out _);

                    session = new Session
                    {
                        Client = client,
                        DeviceName = packet.DeviceName ?? "Device",
                        ConnectedAt = DateTime.Now,
                        RemoteIp = remoteIp,
                        Token = (uint)RandomNumberGenerator.GetInt32(1, int.MaxValue)
                    };

                    response = new AuthResponse
                    {
                        Success = true,
                        Message = "connected",
                        Token = session.Token,
                        UdpPort = udp.IsRunning ? udp.Port : 0,
                        HostName = Environment.MachineName,
                        HostVersion = typeof(TcpServer).Assembly.GetName().Version?.ToString(3)
                    };

                    currentSession = session;
                }
            }

            WriteLine(stream, JsonSerializer.Serialize(response));

            if (session == null)
                return null;

            inputService.Mouse.ResetMotion();
            OnStatusChanged?.Invoke(session.DeviceName);
            System.Diagnostics.Debug.WriteLine("Session started");
            return session;
        }

        private bool IsLockedOut(IPAddress ip)
        {
            return failed.TryGetValue(ip, out var f) && f.lockedUntil > Environment.TickCount64;
        }

        private void RegisterFailure(IPAddress ip)
        {
            failed.AddOrUpdate(ip,
                _ => (1, 0),
                (_, old) =>
                {
                    int n = old.failures + 1;
                    return n >= 5 ? (0, Environment.TickCount64 + 30000) : (n, 0);
                });
        }

        private void Execute(Session session, string json)
        {
            try
            {
                using var doc = JsonDocument.Parse(json);
                var root = doc.RootElement;
                string? type = root.TryGetProperty("Type", out var t) ? t.GetString() : null;

                switch (type)
                {
                    case "input":
                        string? action = root.TryGetProperty("Action", out var a) ? a.GetString() : null;
                        string? payload = root.TryGetProperty("Payload", out var p) ? p.GetString() : null;
                        inputService.Process(action, payload);
                        break;

                    case "system":
                        string? sysAction = root.TryGetProperty("Action", out var sa) ? sa.GetString() : null;
                        if (sysAction == "disconnect")
                        {
                            System.Diagnostics.Debug.WriteLine("Client disconnected");
                            Disconnect();
                        }
                        // "ping": nothing to do, Touch() above already refreshed the idle timer
                        break;
                }
            }
            catch (JsonException ex)
            {
                System.Diagnostics.Debug.WriteLine($"Bad packet: {ex.Message}");
            }
        }

        private void CheckIdle()
        {
            var s = currentSession;
            if (s != null && Environment.TickCount64 - s.LastActivity > IdleTimeoutMs)
            {
                System.Diagnostics.Debug.WriteLine("Session timed out");
                Disconnect();
            }
        }

        private void Disconnect()
        {
            Session? s;
            lock (sessionLock)
            {
                s = currentSession;
                currentSession = null;
            }

            if (s == null)
                return;

            try { s.Client.Close(); } catch { }
            inputService.ReleaseAll(); // never leave a drag or a modifier stuck
            inputService.Mouse.ResetMotion();
            OnStatusChanged?.Invoke("Waiting for device to connect");
        }

        public void DisconnectFromHost(string message = "Server closed connection")
        {
            var s = currentSession;
            if (s == null)
                return;

            try
            {
                var packet = new SystemPacket { Type = "system", Action = "disconnect", Message = message };
                WriteLine(s.Client.GetStream(), JsonSerializer.Serialize(packet));
            }
            catch { }

            Disconnect();
        }

        public void Stop()
        {
            isStopping = true;
            DisconnectFromHost("Server is shutting down");
            try { server?.Stop(); } catch { }
            watchdog?.Dispose();
            udp.Dispose();
            inputService.Dispose();
        }

        private static void WriteLine(NetworkStream stream, string json)
        {
            byte[] bytes = Encoding.UTF8.GetBytes(json + "\n");
            try { stream.Write(bytes, 0, bytes.Length); } catch { }
        }

        private static void ConfigureKeepAlive(Socket socket)
        {
            try
            {
                socket.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.KeepAlive, true);
                socket.SetSocketOption(SocketOptionLevel.Tcp, SocketOptionName.TcpKeepAliveTime, 10);
                socket.SetSocketOption(SocketOptionLevel.Tcp, SocketOptionName.TcpKeepAliveInterval, 3);
                socket.SetSocketOption(SocketOptionLevel.Tcp, SocketOptionName.TcpKeepAliveRetryCount, 3);
            }
            catch { }
        }
    }
}
