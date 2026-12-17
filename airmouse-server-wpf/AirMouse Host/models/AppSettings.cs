namespace AirMouse_Host.models
{
    public class AppSettings
    {
        public bool UseStaticPin { get; set; } = false;
        public string StaticPin { get; set; } = "";
        public int Port { get; set; } = 5000;

        /// <summary>
        /// Let phones with AirMouse 1.2.x log in with the old protocol that sends the PIN as plain text.
        /// Off by default: the new protocol never sends the PIN and encrypts the keyboard traffic.
        /// </summary>
        public bool AllowLegacyClients { get; set; } = false;

        /// <summary>Windows 11 look of the tray menu (rounded, Mica, icons). Ignored where it is not supported.</summary>
        public bool Win11Style { get; set; } = true;

        /// <summary>
        /// Background of the Windows 11 style menu: "blur" (a blurred snapshot of the screen behind the menu),
        /// "acrylic" (ask Windows for the live system backdrop; works only where Windows shows it) or "solid".
        /// </summary>
        public string MenuBackdrop { get; set; } = "blur";

        /// <summary>LowLatency, Balanced or Smooth.</summary>
        public string SmoothingProfile { get; set; } = "Balanced";
    }
}
