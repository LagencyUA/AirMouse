using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;

namespace AirMouse_Host
{
    /// <summary>Draws the tray icon at runtime (mouse glyph + connection dot) so no resource file is needed.</summary>
    internal static class TrayIcons
    {
        [DllImport("user32.dll")]
        private static extern bool DestroyIcon(IntPtr handle);

        private static Icon? idle;
        private static Icon? connected;

        public static Icon Get(bool isConnected) => isConnected ? (connected ??= Create(true)) : (idle ??= Create(false));

        private static Icon Create(bool isConnected)
        {
            using var bmp = new Bitmap(32, 32);
            using (var g = Graphics.FromImage(bmp))
            {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.Clear(Color.Transparent);

                using var body = new GraphicsPath();
                var r = new RectangleF(7, 2, 18, 27);
                float d = 18f; // fully rounded top/bottom
                body.AddArc(r.X, r.Y, d, d, 180, 180);
                body.AddArc(r.X, r.Bottom - d, d, d, 0, 180);
                body.CloseFigure();

                using var fill = new SolidBrush(Color.FromArgb(235, 240, 244, 250));
                using var pen = new Pen(Color.FromArgb(255, 40, 48, 64), 2f);
                g.FillPath(fill, body);
                g.DrawPath(pen, body);
                g.DrawLine(pen, 16, 3, 16, 14);
                g.DrawLine(pen, 7.5f, 14, 24.5f, 14);

                using var dot = new SolidBrush(isConnected ? Color.FromArgb(46, 204, 113) : Color.FromArgb(160, 168, 180));
                using var ring = new Pen(Color.White, 1.5f);
                g.FillEllipse(dot, 19, 19, 11, 11);
                g.DrawEllipse(ring, 19, 19, 11, 11);
            }

            IntPtr hIcon = bmp.GetHicon();
            try
            {
                using var temp = Icon.FromHandle(hIcon);
                return (Icon)temp.Clone();
            }
            finally
            {
                DestroyIcon(hIcon);
            }
        }
    }
}
