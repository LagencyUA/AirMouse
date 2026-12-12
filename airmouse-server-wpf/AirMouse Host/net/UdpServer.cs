using AirMouse_Host.input;
using AirMouse_Host.models;
using System.Buffers.Binary;
using System.Net;
using System.Net.Sockets;
using System.Text;

namespace AirMouse_Host.net
{
    /// <summary>
    /// UDP side channel on the same port number as the TCP listener.
    ///
    ///   header  : 'A' 'M' type flags
    ///   MOTION  : header | token u32 | seq u32 | clientMs i32 | x i32 | y i32 | wheel i32 [| hwheel i32]   (28 or 32 bytes, little endian)
    ///   HELLO   : header | token u32                                   -> ACK  (same layout)
    ///   PING    : header | token u32 | echo u32                        -> PONG (same layout)
    ///   DISCOVER: header                                               -> ANNOUNCE: header | port u16 | busy u8 | nameLen u8 | name
    ///
    /// Motion values are cumulative counters (1/256 px), so a lost or reordered packet never loses distance.
    /// </summary>
    internal sealed class UdpServer : IDisposable
    {
        private const byte M0 = (byte)'A';
        private const byte M1 = (byte)'M';
        private const byte TypeMotion = 1;
        private const byte TypeHello = 2;
        private const byte TypeAck = 3;
        private const byte TypeDiscover = 4;
        private const byte TypeAnnounce = 5;
        private const byte TypePing = 6;
        private const byte TypePong = 7;

        private readonly MouseHandler mouse;
        private readonly Func<Session?> getSession;
        private Socket? socket;
        private Thread? thread;
        private volatile bool stop;
        private int port;

        public bool IsRunning => socket != null && !stop;
        public int Port => port;

        public UdpServer(MouseHandler mouse, Func<Session?> getSession)
        {
            this.mouse = mouse;
            this.getSession = getSession;
        }

        public bool Start(int udpPort)
        {
            try
            {
                var s = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
                s.ReceiveBufferSize = 256 * 1024;
                s.Bind(new IPEndPoint(IPAddress.Any, udpPort));
                try
                {
                    // Windows: ICMP "port unreachable" from a vanished phone must not break ReceiveFrom.
                    const int SIO_UDP_CONNRESET = -1744830452;
                    s.IOControl(SIO_UDP_CONNRESET, new byte[] { 0 }, null);
                }
                catch { }

                socket = s;
                port = udpPort;
                stop = false;
                thread = new Thread(Run)
                {
                    IsBackground = true,
                    Name = "AirMouse UDP",
                    Priority = ThreadPriority.AboveNormal
                };
                thread.Start();
                return true;
            }
            catch (Exception ex)
            {
                System.Diagnostics.Debug.WriteLine($"UDP disabled: {ex.Message}");
                socket = null;
                return false;
            }
        }

        public void Dispose()
        {
            stop = true;
            try { socket?.Close(); } catch { }
            thread?.Join(300);
            socket = null;
        }

        private void Run()
        {
            var buf = new byte[512];
            var any = new IPEndPoint(IPAddress.Any, 0);
            var sock = socket;

            while (!stop && sock != null)
            {
                int n;
                EndPoint remote = any;
                try
                {
                    n = sock.ReceiveFrom(buf, ref remote);
                }
                catch (ObjectDisposedException) { break; }
                catch (SocketException)
                {
                    if (stop) break;
                    continue;
                }

                double now = mouse.NowMs; // stamp as early as possible

                if (n < 4 || buf[0] != M0 || buf[1] != M1)
                    continue;

                try
                {
                    Handle(sock, buf, n, (IPEndPoint)remote, now);
                }
                catch (Exception ex)
                {
                    System.Diagnostics.Debug.WriteLine($"UDP packet error: {ex.Message}");
                }
            }
        }

        private void Handle(Socket sock, byte[] buf, int n, IPEndPoint remote, double now)
        {
            switch (buf[2])
            {
                case TypeMotion:
                {
                    if (n < 28) return;
                    var s = Authorised(buf, remote);
                    if (s == null) return;
                    s.Touch();
                    var span = new ReadOnlySpan<byte>(buf, 0, n);
                    uint seq = BinaryPrimitives.ReadUInt32LittleEndian(span.Slice(8));
                    int t = BinaryPrimitives.ReadInt32LittleEndian(span.Slice(12));
                    int x = BinaryPrimitives.ReadInt32LittleEndian(span.Slice(16));
                    int y = BinaryPrimitives.ReadInt32LittleEndian(span.Slice(20));
                    int w = BinaryPrimitives.ReadInt32LittleEndian(span.Slice(24));
                    int h = n >= 32 ? BinaryPrimitives.ReadInt32LittleEndian(span.Slice(28)) : 0; // optional horizontal wheel
                    mouse.Ingress.OnPacket(seq, t, x, y, w, h, now);
                    break;
                }
                case TypeHello:
                {
                    if (n < 8) return;
                    var s = Authorised(buf, remote);
                    if (s == null) return;
                    s.Touch();
                    s.UdpReady = true;
                    buf[2] = TypeAck;
                    sock.SendTo(buf, 0, 8, SocketFlags.None, remote);
                    break;
                }
                case TypePing:
                {
                    if (n < 12) return;
                    var s = Authorised(buf, remote);
                    if (s == null) return;
                    s.Touch();
                    buf[2] = TypePong;
                    sock.SendTo(buf, 0, 12, SocketFlags.None, remote);
                    break;
                }
                case TypeDiscover:
                {
                    var name = Encoding.UTF8.GetBytes(Environment.MachineName);
                    int len = Math.Min(name.Length, 60);
                    var reply = new byte[8 + len];
                    reply[0] = M0; reply[1] = M1; reply[2] = TypeAnnounce;
                    BinaryPrimitives.WriteUInt16LittleEndian(reply.AsSpan(4), (ushort)port);
                    reply[6] = (byte)(getSession() != null ? 1 : 0);
                    reply[7] = (byte)len;
                    Buffer.BlockCopy(name, 0, reply, 8, len);
                    sock.SendTo(reply, 0, reply.Length, SocketFlags.None, remote);
                    break;
                }
            }
        }

        private Session? Authorised(byte[] buf, IPEndPoint remote)
        {
            var s = getSession();
            if (s == null) return null;
            uint token = BinaryPrimitives.ReadUInt32LittleEndian(new ReadOnlySpan<byte>(buf, 4, 4));
            if (token != s.Token) return null;
            if (s.RemoteIp != null && !s.RemoteIp.Equals(remote.Address)) return null;
            return s;
        }
    }
}
