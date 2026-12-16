using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace AirMouse_Host
{
    /// <summary>
    /// Windows 11 look for the tray menu: rounded corners, the Mica backdrop of the system, Segoe Fluent icons,
    /// rounded hover highlight, light or dark like the system. Everything is optional: on Windows 10, with an
    /// older Windows 11 build, when the user turns it off or when anything fails, the menu keeps the classic look.
    ///
    /// How the backdrop works: DWM draws Mica behind the window and shows it where the window is "glass". For a
    /// window whose frame is extended into the client area (DwmExtendFrameIntoClientArea) glass is every pixel
    /// that is painted pure black. So the menu background is black (never use pure black for anything else here:
    /// the text colours below are 1 off black on purpose) and the items are drawn on top of it.
    /// When Mica is not available for the window, DWM shows the Mica base colour and the menu still looks right.
    /// </summary>
    internal static class Win11Style
    {
        // ---- Win32
        [DllImport("dwmapi.dll")]
        private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);

        [DllImport("dwmapi.dll")]
        private static extern int DwmExtendFrameIntoClientArea(IntPtr hwnd, ref Margins margins);

        [StructLayout(LayoutKind.Sequential)]
        private struct Margins
        {
            public int Left, Right, Top, Bottom;
        }

        private const int DwmwaUseImmersiveDarkMode = 20;
        private const int DwmwaWindowCornerPreference = 33;
        private const int DwmwaSystembackdropType = 38;
        private const int DwmwcpRound = 2;
        private const int DwmsbtMainWindow = 2; // Mica

        /// <summary>Rounded corners need Windows 11 (build 22000), the Mica switch needs 22H2 (build 22621).</summary>
        public static bool IsSupported => Environment.OSVersion.Version.Build >= 22621;

        // ---- colours (never pure black: that is the "glass" colour)
        private sealed class Palette
        {
            public Color Text, TextSecondary, TextDisabled, Hover, Separator, SolidBackground, SolidBorder;
        }

        private static readonly Palette Dark = new()
        {
            Text = Color.FromArgb(255, 255, 255, 255),
            TextSecondary = Color.FromArgb(255, 170, 170, 175),
            TextDisabled = Color.FromArgb(255, 110, 110, 115),
            Hover = Color.FromArgb(255, 58, 58, 60),
            Separator = Color.FromArgb(255, 70, 70, 72),
            SolidBackground = Color.FromArgb(255, 43, 43, 43),
            SolidBorder = Color.FromArgb(255, 70, 70, 72)
        };

        private static readonly Palette Light = new()
        {
            Text = Color.FromArgb(255, 27, 27, 27),
            TextSecondary = Color.FromArgb(255, 96, 96, 100),
            TextDisabled = Color.FromArgb(255, 160, 160, 165),
            Hover = Color.FromArgb(255, 228, 228, 230),
            Separator = Color.FromArgb(255, 218, 218, 220),
            SolidBackground = Color.FromArgb(255, 249, 249, 249),
            SolidBorder = Color.FromArgb(255, 218, 218, 220)
        };

        private static bool dark;
        private static bool backdropActive; // DWM accepted the backdrop for the menu window
        private static Palette Colors => dark ? Dark : Light;
        private static readonly Dictionary<ToolStripItem, string> Glyphs = new();
        private static readonly List<ToolStripDropDown> Styled = new();

        // ---- public API

        /// <summary>
        /// Styles the menu and every drop-down below it. <paramref name="glyphs"/> maps items to a Segoe Fluent
        /// Icons code point (for example "\uE713") that is shown as the icon of the item.
        /// </summary>
        public static void Apply(ContextMenuStrip menu, IDictionary<ToolStripItem, string>? glyphs = null)
        {
            if (!IsSupported) return;
            try
            {
                dark = IsSystemDark();
                if (glyphs != null)
                    foreach (var pair in glyphs) Glyphs[pair.Key] = pair.Value;
                Style(menu);
                RefreshIcons();
            }
            catch
            {
                // whatever went wrong: the classic menu is better than a broken one
            }
        }

        /// <summary>The system switched between light and dark.</summary>
        public static void OnSystemThemeChanged()
        {
            if (!IsSupported || Styled.Count == 0) return;
            try
            {
                bool now = IsSystemDark();
                if (now == dark) return;
                dark = now;
                foreach (var dd in Styled)
                {
                    if (dd.IsHandleCreated) ApplyDwm(dd.Handle);
                    dd.Invalidate();
                }
                RefreshIcons();
            }
            catch
            {
            }
        }

        // ---- styling

        private static void Style(ToolStripDropDown dropDown)
        {
            dropDown.Renderer = new FluentRenderer();
            dropDown.BackColor = Color.Black;           // glass, see the class comment
            dropDown.Font = MenuFont();
            dropDown.Padding = new Padding(4, 4, 4, 4);
            if (dropDown is ToolStripDropDownMenu menu)
            {
                menu.ShowImageMargin = true;   // room for the icons (and the check marks)
                menu.ShowCheckMargin = false;
            }

            // after Show the window exists: give it the Windows 11 attributes (also after it was re-created)
            dropDown.VisibleChanged += (s, e) =>
            {
                if (dropDown.Visible && dropDown.IsHandleCreated) ApplyDwm(dropDown.Handle);
            };
            Styled.Add(dropDown);

            foreach (ToolStripItem item in dropDown.Items)
            {
                if (item is ToolStripSeparator) continue;
                item.Padding = new Padding(6, 6, 6, 6);
                item.ForeColor = Colors.Text;
                if (item is ToolStripMenuItem mi && mi.HasDropDownItems)
                    Style(mi.DropDown);
            }
        }

        private static void ApplyDwm(IntPtr hwnd)
        {
            try
            {
                int useDark = dark ? 1 : 0;
                DwmSetWindowAttribute(hwnd, DwmwaUseImmersiveDarkMode, ref useDark, sizeof(int));

                int corner = DwmwcpRound;
                DwmSetWindowAttribute(hwnd, DwmwaWindowCornerPreference, ref corner, sizeof(int));

                int backdrop = DwmsbtMainWindow;
                int hr = DwmSetWindowAttribute(hwnd, DwmwaSystembackdropType, ref backdrop, sizeof(int));
                backdropActive = hr == 0;
                if (backdropActive)
                {
                    var margins = new Margins { Left = -1, Right = -1, Top = -1, Bottom = -1 };
                    DwmExtendFrameIntoClientArea(hwnd, ref margins);
                }
            }
            catch
            {
                backdropActive = false;
            }
        }

        private static bool IsSystemDark()
        {
            try
            {
                using var key = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize");
                // the taskbar and the tray menus follow the SYSTEM theme (not the app theme)
                return key?.GetValue("SystemUsesLightTheme") is int light && light == 0;
            }
            catch
            {
                return false;
            }
        }

        private static Font MenuFont()
        {
            foreach (var name in new[] { "Segoe UI Variable Text", "Segoe UI" })
                if (FontFamily.Families.Any(f => f.Name == name))
                    return new Font(name, 9.5f);
            return SystemFonts.MenuFont ?? SystemFonts.DefaultFont;
        }

        // ---- icons (Segoe Fluent Icons on Windows 11, Segoe MDL2 Assets before)

        private static string? IconFont() =>
            new[] { "Segoe Fluent Icons", "Segoe MDL2 Assets" }.FirstOrDefault(n => FontFamily.Families.Any(f => f.Name == n));

        private static void RefreshIcons()
        {
            string? fontName = IconFont();
            if (fontName == null) return;
            foreach (var pair in Glyphs)
            {
                var old = pair.Key.Image;
                pair.Key.Image = RenderGlyph(fontName, pair.Value, Colors.Text);
                old?.Dispose();
            }
        }

        private static Bitmap RenderGlyph(string fontName, string glyph, Color color)
        {
            int size = (int)Math.Round(16 * (SystemInformation.SmallIconSize.Width / 16.0));
            var bmp = new Bitmap(size, size);
            using var g = Graphics.FromImage(bmp);
            g.Clear(Color.Transparent);
            g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
            using var font = new Font(fontName, size * 0.62f, FontStyle.Regular, GraphicsUnit.Pixel);
            using var brush = new SolidBrush(color);
            var format = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
            g.DrawString(glyph, font, brush, new RectangleF(0, 0, size, size), format);
            return bmp;
        }

        // ---- drawing

        private sealed class FluentColors : ProfessionalColorTable
        {
            public override Color ToolStripDropDownBackground => Color.Black;
            public override Color ImageMarginGradientBegin => Color.Black;
            public override Color ImageMarginGradientMiddle => Color.Black;
            public override Color ImageMarginGradientEnd => Color.Black;
        }

        private sealed class FluentRenderer : ToolStripProfessionalRenderer
        {
            public FluentRenderer() : base(new FluentColors())
            {
                RoundedEdges = false;
            }

            private static Color Background => backdropActive ? Color.Black : Colors.SolidBackground;

            protected override void OnRenderToolStripBackground(ToolStripRenderEventArgs e)
            {
                using var brush = new SolidBrush(Background);
                e.Graphics.FillRectangle(brush, e.AffectedBounds);
            }

            protected override void OnRenderToolStripBorder(ToolStripRenderEventArgs e)
            {
                // Mica: DWM draws the window border. Without it a thin line keeps the menu apart from the desktop.
                if (backdropActive) return;
                using var pen = new Pen(Colors.SolidBorder);
                var r = new Rectangle(0, 0, e.ToolStrip.Width - 1, e.ToolStrip.Height - 1);
                e.Graphics.DrawRectangle(pen, r);
            }

            protected override void OnRenderImageMargin(ToolStripRenderEventArgs e)
            {
                // no separate strip behind the icons
            }

            protected override void OnRenderMenuItemBackground(ToolStripItemRenderEventArgs e)
            {
                var item = e.Item;
                if (!item.Selected && !item.Pressed) return;
                if (!item.Enabled) return;

                var g = e.Graphics;
                g.SmoothingMode = SmoothingMode.AntiAlias;
                var bounds = new Rectangle(2, 1, item.Width - 4, item.Height - 2);
                using var path = RoundedRect(bounds, 6);
                using var brush = new SolidBrush(Colors.Hover);
                g.FillPath(brush, path);
            }

            protected override void OnRenderSeparator(ToolStripSeparatorRenderEventArgs e)
            {
                int y = e.Item.Height / 2;
                using var pen = new Pen(Colors.Separator);
                e.Graphics.DrawLine(pen, 8, y, e.Item.Width - 8, y);
            }

            protected override void OnRenderItemText(ToolStripItemTextRenderEventArgs e)
            {
                e.TextColor = !e.Item.Enabled ? Colors.TextDisabled
                    : e.Item is ToolStripLabel ? Colors.TextSecondary
                    : Colors.Text;
                base.OnRenderItemText(e);
            }

            protected override void OnRenderArrow(ToolStripArrowRenderEventArgs e)
            {
                e.ArrowColor = Colors.TextSecondary;
                base.OnRenderArrow(e);
            }

            protected override void OnRenderItemCheck(ToolStripItemImageRenderEventArgs e)
            {
                // a plain check mark in the text colour (the default one is drawn on a bordered box)
                var r = e.ImageRectangle;
                var g = e.Graphics;
                g.SmoothingMode = SmoothingMode.AntiAlias;
                using var pen = new Pen(Colors.Text, 1.8f) { StartCap = LineCap.Round, EndCap = LineCap.Round, LineJoin = LineJoin.Round };
                float cx = r.X + r.Width / 2f, cy = r.Y + r.Height / 2f;
                g.DrawLines(pen, new[]
                {
                    new PointF(cx - 4, cy), new PointF(cx - 1, cy + 3), new PointF(cx + 4.5f, cy - 3.5f)
                });
            }

            private static GraphicsPath RoundedRect(Rectangle r, int radius)
            {
                int d = radius * 2;
                var path = new GraphicsPath();
                path.AddArc(r.X, r.Y, d, d, 180, 90);
                path.AddArc(r.Right - d, r.Y, d, d, 270, 90);
                path.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90);
                path.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
                path.CloseFigure();
                return path;
            }
        }
    }
}
