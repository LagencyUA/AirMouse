namespace AirMouse_Host
{
    internal static class Program
    {
        [STAThread]
        static void Main()
        {
            // A second copy would fail to bind the port and confuse the phone.
            using var mutex = new Mutex(true, "AirMouseHost.SingleInstance", out bool isFirst);
            if (!isFirst)
            {
                MessageBox.Show("AirMouse Host is already running (look in the system tray).", "AirMouse Host");
                return;
            }

            ApplicationConfiguration.Initialize();
            Application.Run(new TrayApp());
        }
    }
}
