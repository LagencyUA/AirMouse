namespace AirMouse_Host.models
{
    internal class AuthResponse
    {
        public string Type { get; set; } = "auth_response";

        public bool Success { get; set; }

        public string? Message { get; set; }

        /// <summary>Session secret for the UDP motion channel (0 = UDP unavailable).</summary>
        public uint Token { get; set; }

        /// <summary>UDP port of the motion channel (0 = UDP unavailable).</summary>
        public int UdpPort { get; set; }

        public string? HostName { get; set; }
    }
}
