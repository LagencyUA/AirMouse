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
                if (string.IsNullOrEmpty(line))
                    return;

                // nothing but a login is accepted from an unauthenticated socket
                string? firstType = ReadType(line);
                if (firstType == "auth_hello")
                    session = HandleSecureAuth(client, stream, reader, line);
                else if (firstType == "auth")
                    session = HandleLegacyAuth(client, stream, line);
                else
                    return;

                if (session == null)
                    return;

                client.ReceiveTimeout = 0;

                while (!isStopping && ReferenceEquals(currentSession, session))
                {
                    line = reader.ReadLine();
                    if (line == null)
                        break;

                    if (session.Secure != null)
                    {
                        line = session.Secure.Decrypt(line);
                        if (line == null)
                            break; // not a valid encrypted message: drop the connection
                    }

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

        /// <summary>Encrypted login: the PIN is never sent, see net/SecureChannel.cs.</summary>
        private Session? HandleSecureAuth(TcpClient client, NetworkStream stream, StreamReader reader, string helloJson)
        {
            byte[] clientPub, clientNonce;
            string deviceName;
            try
            {
                var hello = JsonSerializer.Deserialize<AuthHelloPacket>(helloJson, JsonOptions);
                if (hello == null || hello.ClientPub == null || hello.ClientNonce == null) return null;
                clientPub = Convert.FromBase64String(hello.ClientPub);
                clientNonce = Convert.FromBase64String(hello.ClientNonce);
                deviceName = hello.DeviceName ?? "Device";
            }
            catch (Exception ex) when (ex is JsonException || ex is FormatException)
            {
                return null;
            }

            var remoteIp = (client.Client.RemoteEndPoint as IPEndPoint)?.Address;
            string? refusal = RefusalReason(remoteIp);
            if (refusal != null)
            {
                WriteLine(stream, JsonSerializer.Serialize(new AuthResponse { Success = false, Message = refusal }));
                return null;
            }

            using var handshake = new HostHandshake();
            WriteLine(stream, JsonSerializer.Serialize(new AuthChallengePacket
            {
                ServerPub = Convert.ToBase64String(handshake.ServerPublicKey),
                ServerNonce = Convert.ToBase64String(handshake.ServerNonce)
            }));

            byte[] proof;
            try
            {
                string? proofLine = reader.ReadLine();
                var packet = proofLine == null ? null : JsonSerializer.Deserialize<AuthProofPacket>(proofLine, JsonOptions);
                if (packet?.Type != "auth_proof" || packet.Proof == null) return null;
                proof = Convert.FromBase64String(packet.Proof);
            }
            catch (Exception ex) when (ex is JsonException || ex is FormatException)
            {
                return null;
            }

            return CompleteLogin(client, stream, deviceName, remoteIp, () =>
            {
                var channel = handshake.Complete(auth.CurrentPin, clientPub, clientNonce, deviceName, proof);
                return (channel != null, channel);
            });
        }

        /// <summary>Old protocol of AirMouse 1.2.x: the PIN comes as plain text. Only when the user allowed it.</summary>
        private Session? HandleLegacyAuth(TcpClient client, NetworkStream stream, string json)
        {
            if (!Settings.AllowLegacyClients)
            {
                WriteLine(stream, JsonSerializer.Serialize(new AuthResponse
                {
                    Success = false,
                    Message = "encryption required: update the AirMouse app"
                }));
                return null;
            }

            AuthPacket? packet;
            try { packet = JsonSerializer.Deserialize<AuthPacket>(json, JsonOptions); }
            catch (JsonException) { return null; }
            if (packet == null) return null;

            var remoteIp = (client.Client.RemoteEndPoint as IPEndPoint)?.Address;
            return CompleteLogin(client, stream, packet.DeviceName ?? "Device", remoteIp,
                () => (auth.Validate(packet.Pin), null));
        }

        private string? RefusalReason(IPAddress? remoteIp)
        {
            lock (sessionLock)
            {
                if (remoteIp != null && IsLockedOut(remoteIp)) return "too many attempts, try again in 30 s";
                if (currentSession != null) return "another device is already connected";
            }
            return null;
        }

        /// <summary>Checks the PIN (via <paramref name="verify"/>), starts the session and answers the phone.</summary>
        private Session? CompleteLogin(TcpClient client, NetworkStream stream, string deviceName, IPAddress? remoteIp,
            Func<(bool ok, SecureChannel? channel)> verify)
        {
            Session? session = null;
            SecureChannel? channel = null;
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
                else
                {
                    var (ok, ch) = verify();
                    if (!ok)
                    {
                        if (remoteIp != null) RegisterFailure(remoteIp);
                        response = new AuthResponse { Success = false, Message = "invalid pin" };
                    }
                    else
                    {
                        if (remoteIp != null) failed.TryRemove(remoteIp, out _);
                        channel = ch;

                        session = new Session
                        {
                            Client = client,
                            DeviceName = deviceName,
                            ConnectedAt = DateTime.Now,
                            RemoteIp = remoteIp,
                            Token = (uint)RandomNumberGenerator.GetInt32(1, int.MaxValue),
                            Secure = channel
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
            }

            // failures are plain text (nothing secret in them), a success is encrypted: only a host that knows
            // the PIN can produce it, so the phone also knows who it is talking to
            string json = JsonSerializer.Serialize(response);
            WriteLine(stream, channel != null && session != null ? channel.Encrypt(json) : json);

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
                string json = JsonSerializer.Serialize(packet);
                lock (s) // encrypt + write as one step so the message counter and the byte order agree
                    WriteLine(s.Client.GetStream(), s.Secure != null ? s.Secure.Encrypt(json) : json);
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
