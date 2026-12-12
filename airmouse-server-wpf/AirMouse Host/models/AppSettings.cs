namespace AirMouse_Host.models
{
    public class AppSettings
    {
        public bool UseStaticPin { get; set; } = false;
        public string StaticPin { get; set; } = "";
        public int Port { get; set; } = 5000;

        /// <summary>LowLatency, Balanced or Smooth.</summary>
        public string SmoothingProfile { get; set; } = "Balanced";
    }
}
