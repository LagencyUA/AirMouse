using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Drawing.Text;
using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace AirMouse_Host
{
    /// <summary>
    /// Windows 11 look for the tray menu: rounded corners, the blurred (acrylic) backdrop of the system, Segoe Fluent icons,
    /// rounded hover highlight, light or dark like the system. Everything is optional: on Windows 10, with an
    /// older Windows 11 build, when the user turns it off or when anything fails, the menu keeps the classic look.
    ///
    /// The background (tray menu > Settings > Menu background, or MenuBackdrop / MenuOpacity in settings.json):
    ///  "acrylic" (default) asks Windows for the live system backdrop (frame extended into the client area, acrylic
    ///            accent, then DWM backdrop type 3) and paints the menu with alpha 0 so it shows through. Windows
    ///            shows it only when "Transparency effects" are on and power saving is off; otherwise the menu gets
    ///            a flat colour.
    ///  "blur"    the menu paints its own backdrop: a picture of the screen behind it is taken when the menu opens,
    ///            blurred and tinted. Works everywhere, but it is a snapshot, not live.
    ///  "solid"   a plain colour.
    /// The opacity (0-100 %) is how much of the tint covers the blur.
    /// Anything painted with GDI has alpha 0 as well, so ALL text is drawn with GDI+ (see OnRenderItemText).
    /// Mica itself is a wallpaper tint that Windows only shows for the active window, a menu is never active,
    /// so the acrylic blur is the matching material for a menu. If the blur call is refused the menu is painted
    /// with a solid colour instead.
    /// </summary>
    internal static class Win11Style
    {
        // ---- Win32
        [DllImport("dwmapi.dll")]
        private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);

        // The documented system backdrop (DWMWA_SYSTEMBACKDROP_TYPE) gave no blur for a menu window, so the blur is
        // requested the way taskbar / menu themers do it: the "accent policy" of the window (acrylic blur + tint).
        [DllImport("user32.dll")]
        private static extern int SetWindowCompositionAttribute(IntPtr hwnd, ref WindowCompositionAttributeData data);

        [StructLayout(LayoutKind.Sequential)]
        private struct AccentPolicy
        {
            public int AccentState;
            public int AccentFlags;
            public int GradientColor; // 0xAABBGGRR tint laid over the blur
            public int AnimationId;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct WindowCompositionAttributeData
        {
            public int Attribute;
            public IntPtr Data;
            public int SizeOfData;
        }

        [DllImport("dwmapi.dll")]
        private static extern int DwmExtendFrameIntoClientArea(IntPtr hwnd, ref Margins margins);

        [StructLayout(LayoutKind.Sequential)]
        private struct Margins
        {
            public int Left, Right, Top, Bottom;
        }

        private const int DwmwaSystembackdropType = 38;
        private const int DwmsbtTransientWindow = 3; // acrylic for transient windows (menus, flyouts)
        private const int WcaAccentPolicy = 19;
        private const int AccentEnableAcrylicBlurBehind = 4;

        private const int DwmwaUseImmersiveDarkMode = 20;
        private const int DwmwaWindowCornerPreference = 33;
        private const int DwmwcpRound = 2;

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
        private enum BackdropMode { Blur, Acrylic, Solid }

        private static BackdropMode mode = BackdropMode.Acrylic;
        private static int opacityPercent = 72;
        private static bool backdropActive; // "acrylic" mode only: Windows accepted the system backdrop for the menu window
        private static Palette Colors => dark ? Dark : Light;
        private static readonly Dictionary<ToolStripItem, string> Glyphs = new();
        private static readonly List<ToolStripDropDown> Styled = new();

        /// <summary>
        /// A line of information (not clickable). It is a disabled menu item, not a ToolStripLabel: a label does not
        /// get the icon column, so its text started further left than the text of all other items.
        /// </summary>
        internal sealed class InfoItem : ToolStripMenuItem
        {
            public InfoItem(string text) : base(text)
            {
                Enabled = false;
            }
        }

        /// <summary>The info line for the current look: aligned with the items in the new style, the label as before otherwise.</summary>
        public static ToolStripItem CreateInfo(string text, bool styled) =>
            styled && IsSupported ? new InfoItem(text) : new ToolStripLabel(text);

        // ---- public API

        /// <summary>
        /// Styles the menu and every drop-down below it. <paramref name="glyphs"/> maps items to a Segoe Fluent
        /// Icons code point (for example "\uE713") that is shown as the icon of the item.
        /// </summary>
        public static void Apply(ContextMenuStrip menu, IDictionary<ToolStripItem, string>? glyphs = null,
            string? backdrop = null, int opacity = 72)
        {
            if (!IsSupported) return;
            try
            {
                mode = ParseMode(backdrop);
                opacityPercent = Math.Clamp(opacity, 0, 100);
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

        private static BackdropMode ParseMode(string? text) => (text ?? "acrylic").Trim().ToLowerInvariant() switch
        {
            "blur" => BackdropMode.Blur,
            "solid" => BackdropMode.Solid,
            _ => BackdropMode.Acrylic
        };

        /// <summary>Changes the background of the menu while the host runs (takes effect when the menu opens next).</summary>
        public static void Configure(string? backdrop, int opacity)
        {
            mode = ParseMode(backdrop);
            opacityPercent = Math.Clamp(opacity, 0, 100);
            try
            {
                foreach (var dd in Styled)
                {
                    if (dd.IsHandleCreated) ApplyDwm(dd.Handle);
                    dd.Invalidate();
                }
            }
            catch
            {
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
            dropDown.Opened += (s, e) =>
            {
                if (!dropDown.IsHandleCreated) return;
                ApplyDwm(dropDown.Handle);
                dropDown.Invalidate();
            };
            // the picture of the screen behind the menu must be taken BEFORE the menu is on screen
            dropDown.Opening += (s, e) => CaptureBackdrop(dropDown);
            dropDown.Closed += (s, e) => ReleaseBackdrop(dropDown);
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

                if (mode != BackdropMode.Acrylic)
                {
                    DisableBackdrop(hwnd);
                    backdropActive = false;
                    return;
                }

                // 1. the frame goes over the whole window, so the backdrop can show where the menu is transparent
                var margins = new Margins { Left = -1, Right = -1, Top = -1, Bottom = -1 };
                DwmExtendFrameIntoClientArea(hwnd, ref margins);

                // 2. acrylic accent; 3. if Windows refuses: the DWM backdrop type for transient windows
                bool ok = EnableAcrylic(hwnd, TintArgb());
                if (!ok)
                {
                    int backdrop = DwmsbtTransientWindow;
                    ok = DwmSetWindowAttribute(hwnd, DwmwaSystembackdropType, ref backdrop, sizeof(int)) == 0;
                }
                backdropActive = ok;
            }
            catch
            {
                backdropActive = false;
            }
        }

        /// <summary>Tint colour laid over the blur: dark or light, as opaque as the opacity setting says (0xAABBGGRR).</summary>
        private static int TintArgb()
        {
            int alpha = (int)Math.Round(255 * opacityPercent / 100.0);
            int grey = dark ? 32 : 243;
            return unchecked((int)(((uint)alpha << 24) | ((uint)grey << 16) | ((uint)grey << 8) | (uint)grey));
        }

        /// <summary>Back to a normal window (after the user switched from acrylic to blur / solid).</summary>
        private static void DisableBackdrop(IntPtr hwnd)
        {
            var accent = new AccentPolicy { AccentState = 0 };
            int size = Marshal.SizeOf(accent);
            IntPtr buffer = Marshal.AllocHGlobal(size);
            try
            {
                Marshal.StructureToPtr(accent, buffer, false);
                var data = new WindowCompositionAttributeData { Attribute = WcaAccentPolicy, Data = buffer, SizeOfData = size };
                SetWindowCompositionAttribute(hwnd, ref data);
            }
            finally
            {
                Marshal.FreeHGlobal(buffer);
            }
            int none = 1; // DWMSBT_NONE
            DwmSetWindowAttribute(hwnd, DwmwaSystembackdropType, ref none, sizeof(int));
            var margins = new Margins();
            DwmExtendFrameIntoClientArea(hwnd, ref margins);
        }

        private static bool EnableAcrylic(IntPtr hwnd, int tint)
        {
            var accent = new AccentPolicy { AccentState = AccentEnableAcrylicBlurBehind, AccentFlags = 0, GradientColor = tint };
            int size = Marshal.SizeOf(accent);
            IntPtr buffer = Marshal.AllocHGlobal(size);
            try
            {
                Marshal.StructureToPtr(accent, buffer, false);
                var data = new WindowCompositionAttributeData { Attribute = WcaAccentPolicy, Data = buffer, SizeOfData = size };
                return SetWindowCompositionAttribute(hwnd, ref data) != 0;
            }
            finally
            {
                Marshal.FreeHGlobal(buffer);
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

        // ---- "blur" mode: a snapshot of the screen behind the menu, blurred and tinted

        private sealed class Backdrop
        {
            public Bitmap Shot = null!;       // the screen (the one with the mouse pointer) before the menu opened
            public Rectangle ScreenBounds;
            public Bitmap? Blurred;           // the part behind the menu, blurred and tinted
            public Rectangle BlurredFor;      // screen rectangle of the menu it was made for
            public bool BlurredDark;
            public int BlurredOpacity;
        }

        private static readonly Dictionary<ToolStripDropDown, Backdrop> Backdrops = new();

        private static void CaptureBackdrop(ToolStripDropDown dropDown)
        {
            if (mode != BackdropMode.Blur) return;
            try
            {
                ReleaseBackdrop(dropDown);
                var bounds = Screen.FromPoint(Cursor.Position).Bounds;
                var shot = new Bitmap(bounds.Width, bounds.Height, PixelFormat.Format32bppArgb);
                using (var g = Graphics.FromImage(shot))
                    g.CopyFromScreen(bounds.Location, Point.Empty, bounds.Size);
                Backdrops[dropDown] = new Backdrop { Shot = shot, ScreenBounds = bounds };
            }
            catch
            {
                // no snapshot: the menu is painted with a plain colour
            }
        }

        private static void ReleaseBackdrop(ToolStripDropDown dropDown)
        {
            if (!Backdrops.Remove(dropDown, out var old)) return;
            old.Blurred?.Dispose();
            old.Shot.Dispose();
        }

        /// <summary>Paints the blurred snapshot over the whole menu. False = nothing to paint (use the plain colour).</summary>
        private static bool PaintBackdrop(Graphics g, ToolStripDropDown dropDown)
        {
            if (mode != BackdropMode.Blur || !Backdrops.TryGetValue(dropDown, out var b)) return false;
            try
            {
                var screenRect = dropDown.Bounds; // a drop-down is a top-level window: Bounds are screen coordinates
                if (b.Blurred == null || b.BlurredFor != screenRect || b.BlurredDark != dark || b.BlurredOpacity != opacityPercent)
                {
                    b.Blurred?.Dispose();
                    var crop = new Rectangle(screenRect.X - b.ScreenBounds.X, screenRect.Y - b.ScreenBounds.Y, screenRect.Width, screenRect.Height);
                    b.Blurred = BlurRegion(b.Shot, crop, dark);
                    b.BlurredFor = screenRect;
                    b.BlurredDark = dark;
                    b.BlurredOpacity = opacityPercent;
                }
                if (b.Blurred == null) return false;
                g.DrawImageUnscaled(b.Blurred, 0, 0);
                return true;
            }
            catch
            {
                return false;
            }
        }

        private static Bitmap? BlurRegion(Bitmap shot, Rectangle crop, bool darkTheme)
        {
            if (crop.Width <= 0 || crop.Height <= 0) return null;

            // blur a bit more than the menu, so its edges blur with what is around them
            const int pad = 32;
            const int scale = 4;
            var full = new Rectangle(0, 0, shot.Width, shot.Height);
            var area = Rectangle.Intersect(Rectangle.Inflate(crop, pad, pad), full);
            if (area.Width <= 0 || area.Height <= 0) return null;

            int sw = Math.Max(1, area.Width / scale), sh = Math.Max(1, area.Height / scale);
            using var small = new Bitmap(sw, sh, PixelFormat.Format32bppArgb);
            using (var g = Graphics.FromImage(small))
            {
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.DrawImage(shot, new Rectangle(0, 0, sw, sh), area, GraphicsUnit.Pixel);
            }

            BoxBlur(small, 3);
            BoxBlur(small, 3);
            BoxBlur(small, 3);

            var result = new Bitmap(crop.Width, crop.Height, PixelFormat.Format32bppArgb);
            using (var g = Graphics.FromImage(result))
            {
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                // the small picture covers "area"; draw it so that "crop" fills the result
                float k = scale;
                var dest = new RectangleF((area.X - crop.X), (area.Y - crop.Y), sw * k, sh * k);
                g.DrawImage(small, dest);
                // tint: acrylic keeps a little of the colours but stays readable
                int alpha = (int)Math.Round(255 * opacityPercent / 100.0);
                using var tint = new SolidBrush(darkTheme ? Color.FromArgb(alpha, 32, 32, 32) : Color.FromArgb(alpha, 243, 243, 243));
                g.FillRectangle(tint, 0, 0, result.Width, result.Height);
            }
            return result;
        }

        /// <summary>Separable box blur (horizontal, then vertical) of a 32 bpp bitmap, edges clamped.</summary>
        private static void BoxBlur(Bitmap bmp, int radius)
        {
            int w = bmp.Width, h = bmp.Height;
            var rect = new Rectangle(0, 0, w, h);
            var data = bmp.LockBits(rect, ImageLockMode.ReadWrite, PixelFormat.Format32bppArgb);
            try
            {
                int stride = data.Stride;
                var pixels = new byte[stride * h];
                Marshal.Copy(data.Scan0, pixels, 0, pixels.Length);
                var tmp = new byte[pixels.Length];
                int span = radius * 2 + 1;

                for (int y = 0; y < h; y++)
                    for (int c = 0; c < 3; c++)
                        for (int x = 0; x < w; x++)
                        {
                            int sum = 0;
                            for (int k = -radius; k <= radius; k++)
                                sum += pixels[y * stride + Math.Clamp(x + k, 0, w - 1) * 4 + c];
                            tmp[y * stride + x * 4 + c] = (byte)(sum / span);
                        }

                for (int x = 0; x < w; x++)
                    for (int c = 0; c < 3; c++)
                        for (int y = 0; y < h; y++)
                        {
                            int sum = 0;
                            for (int k = -radius; k <= radius; k++)
                                sum += tmp[Math.Clamp(y + k, 0, h - 1) * stride + x * 4 + c];
                            pixels[y * stride + x * 4 + c] = (byte)(sum / span);
                        }

                for (int i = 3; i < pixels.Length; i += 4) pixels[i] = 255;
                Marshal.Copy(pixels, 0, data.Scan0, pixels.Length);
            }
            finally
            {
                bmp.UnlockBits(data);
            }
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

            // draw the glyph large, find where its ink really is and centre THAT in the icon: the em box of the
            // icon font is not centred around the drawn shape, which made the icons sit off-centre
            int big = size * 4;
            using var canvas = new Bitmap(big, big);
            using (var g = Graphics.FromImage(canvas))
            {
                g.Clear(Color.Transparent);
                g.TextRenderingHint = TextRenderingHint.AntiAlias;
                using var font = new Font(fontName, big * 0.7f, FontStyle.Regular, GraphicsUnit.Pixel);
                using var brush = new SolidBrush(Color.White);
                using var format = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
                g.DrawString(glyph, font, brush, new RectangleF(0, 0, big, big), format);
            }

            int minX = big, minY = big, maxX = -1, maxY = -1;
            for (int y = 0; y < big; y++)
                for (int x = 0; x < big; x++)
                    if (canvas.GetPixel(x, y).A > 40)
                    {
                        if (x < minX) minX = x;
                        if (x > maxX) maxX = x;
                        if (y < minY) minY = y;
                        if (y > maxY) maxY = y;
                    }

            var bmp = new Bitmap(size, size);
            if (maxX < 0) return bmp; // nothing was drawn (the font has no such glyph)

            // scale the ink so its larger side is ~75 % of the icon, centred both ways
            float ink = Math.Max(maxX - minX + 1, maxY - minY + 1);
            float scale = size * 0.75f / ink;
            float w = (maxX - minX + 1) * scale, h = (maxY - minY + 1) * scale;
            using var gr = Graphics.FromImage(bmp);
            gr.SmoothingMode = SmoothingMode.AntiAlias;
            gr.InterpolationMode = InterpolationMode.HighQualityBicubic;
            gr.PixelOffsetMode = PixelOffsetMode.HighQuality;

            // recolour: the canvas is white ink, the menu icons use the text colour
            var matrix = new System.Drawing.Imaging.ColorMatrix(new[]
            {
                new float[] { 0, 0, 0, 0, 0 },
                new float[] { 0, 0, 0, 0, 0 },
                new float[] { 0, 0, 0, 0, 0 },
                new float[] { 0, 0, 0, 1, 0 },
                new float[] { color.R / 255f, color.G / 255f, color.B / 255f, 0, 1 }
            });
            using var attributes = new System.Drawing.Imaging.ImageAttributes();
            attributes.SetColorMatrix(matrix);
            gr.DrawImage(canvas,
                new Rectangle((int)Math.Round((size - w) / 2f), (int)Math.Round((size - h) / 2f), (int)Math.Round(w), (int)Math.Round(h)),
                minX, minY, maxX - minX + 1, maxY - minY + 1, GraphicsUnit.Pixel, attributes);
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

            protected override void OnRenderToolStripBackground(ToolStripRenderEventArgs e)
            {
                var g = e.Graphics;
                if (e.ToolStrip is ToolStripDropDown dropDown && PaintBackdrop(g, dropDown))
                    return;

                if (mode == BackdropMode.Acrylic && backdropActive)
                {
                    // alpha 0: the backdrop shows through (SourceCopy writes the pixel as it is, SourceOver would keep it)
                    var mode = g.CompositingMode;
                    g.CompositingMode = CompositingMode.SourceCopy;
                    using var clear = new SolidBrush(Color.FromArgb(0, 0, 0, 0));
                    g.FillRectangle(clear, e.AffectedBounds);
                    g.CompositingMode = mode;
                }
                else
                {
                    using var brush = new SolidBrush(Colors.SolidBackground);
                    g.FillRectangle(brush, e.AffectedBounds);
                }
            }

            protected override void OnRenderToolStripBorder(ToolStripRenderEventArgs e)
            {
                // Windows 11 draws the border of a rounded window itself; only the plain look needs a line
                if (mode != BackdropMode.Solid) return;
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
                var color = e.Item is InfoItem || e.Item is ToolStripLabel ? Colors.TextSecondary
                    : !e.Item.Enabled ? Colors.TextDisabled
                    : Colors.Text;

                // always GDI+: GDI text has alpha 0 and would vanish on a transparent ("acrylic") background
                var g = e.Graphics;
                g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
                using var brush = new SolidBrush(color);
                using var format = new StringFormat(StringFormat.GenericTypographic)
                {
                    Alignment = StringAlignment.Near,
                    LineAlignment = StringAlignment.Center,
                    HotkeyPrefix = HotkeyPrefix.Hide,
                    FormatFlags = StringFormatFlags.NoWrap | StringFormatFlags.NoClip
                };
                // centre on the whole item and nudge down by the descender share: the text rectangle of the renderer
                // is centred on the em box, which makes Latin text look a little high next to the icon
                float nudge = g.DpiY / 96f * 1.0f;
                var area = new RectangleF(e.TextRectangle.X, nudge, e.TextRectangle.Width + 4, e.Item.Height);
                g.DrawString(e.Text, e.TextFont, brush, area, format);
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
