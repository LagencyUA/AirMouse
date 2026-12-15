using System.Net;
using System.Net.Sockets;

namespace AirMouse_Host.models
{
    public class Session
    {
        public TcpClient Client { get; set; } = null!;

        public string DeviceName { get; set; } = "";

        public DateTime ConnectedAt { get; set; }

        /// <summary>Random per-session secret; the UDP motion channel is only accepted with it.</summary>
        public uint Token { get; set; }

        public IPAddress? RemoteIp { get; set; }

        /// <summary>Environment.TickCount64 of the last packet seen on TCP or UDP.</summary>
        private long lastActivity = Environment.TickCount64;
        public long LastActivity => Interlocked.Read(ref lastActivity);
        public void Touch() => Interlocked.Exchange(ref lastActivity, Environment.TickCount64);

        public volatile bool UdpReady;

        /// <summary>Encryption of the TCP channel; null only for old (plain text) clients.</summary>
        internal net.SecureChannel? Secure { get; set; }
    }
}
