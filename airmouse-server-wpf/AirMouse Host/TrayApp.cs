using AirMouse_Host.input;
using AirMouse_Host.models;
using Microsoft.VisualBasic;
using Microsoft.Win32;
using System.Net;
using System.Net.Sockets;

namespace AirMouse_Host
{
    public class TrayApp : ApplicationContext
    {
        private const string RunKeyPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string RunValueName = "AirMouseHost";

        private readonly NotifyIcon tray;
        private TcpServer server = null!;
        private readonly AuthManager auth;
        private ContextMenuStrip menu = null!;
        private readonly AppSettings Settings;

        // Dynamic elements
        private ToolStripItem currDevLabel = null!;
        private ToolStripMenuItem pinItem = null!;
        private ToolStripMenuItem settingsSubMenu = null!;
        private ToolStripMenuItem togglePinButton = null!;
        private ToolStripMenuItem disconnectClientButton = null!;
        private ToolStripMenuItem ipItem = null!;
        private ToolStripItem currLocalPort = null!;
        private ToolStripMenuItem changePortButton = null!;
        private ToolStripMenuItem smoothingMenu = null!;
        private ToolStripMenuItem startupItem = null!;
        private ToolStripMenuItem win11Item = null!;
        private ToolStripMenuItem legacyItem = null!;
        private ToolStripMenuItem motionLogItem = null!;
        private readonly List<(ToolStripMenuItem item, string key)> backdropItems = new();
        private readonly List<(ToolStripMenuItem item, int percent)> opacityItems = new();

        public TrayApp()
        {
            tray = new NotifyIcon
            {
                Icon = TrayIcons.Get(false),
                Visible = true,
                Text = "AirMouse Host"
            };

            Settings = SettingsManager.Load();
            auth = new AuthManager(Settings);

            BuildSettingsMenu();
            LaunchTcpServer();
        }

        private void LaunchTcpServer()
        {
            server = new TcpServer(Settings, auth);
            server.OnStatusChanged += status => UpdateStatus(status);

            var current = server;
            _ = Task.Run(async () =>
            {
                try
                {
                    await current.StartAsync();
                }
                catch (Exception ex)
                {
                    MessageBox.Show($"Server down: {ex.Message}", "AirMouse Host");
                }
            });
        }

        private void BuildSettingsMenu()
        {
            menu = new ContextMenuStrip();

            // holding Shift while the host starts gives the classic menu once (escape hatch if the new look misbehaves)
            bool styled = Settings.Win11Style && (Control.ModifierKeys & Keys.Shift) == 0;
            menu.Items.Add(Win11Style.CreateInfo($"AirMouse Host v{typeof(TrayApp).Assembly.GetName().Version?.ToString(3)}", styled));
            menu.Items.Add(new ToolStripSeparator());

            // Local IP and Port (click to copy)
            ipItem = new ToolStripMenuItem($"IP: {GetLocalIpAddress()}  (click to copy)", null, (s, e) => CopyToClipboard(GetLocalIpAddress()));
            currLocalPort = Win11Style.CreateInfo($"Port: {Settings.Port}", styled);
            menu.Items.Add(ipItem);
            menu.Items.Add(currLocalPort);
            menu.Items.Add(new ToolStripSeparator());

            // Session PIN and connection status
            pinItem = new ToolStripMenuItem($"PIN: {auth.CurrentPin}  (click to copy)", null, (s, e) => CopyToClipboard(auth.CurrentPin));
            menu.Items.Add(pinItem);

            currDevLabel = Win11Style.CreateInfo("No device is connected", styled);
            menu.Items.Add(currDevLabel);

            disconnectClientButton = new ToolStripMenuItem("Disconnect Device", null, KickClient_Click) { Enabled = false };
            menu.Items.Add(disconnectClientButton);

            menu.Items.Add(new ToolStripSeparator());

            // Settings
            settingsSubMenu = new ToolStripMenuItem("Settings");

            togglePinButton = new ToolStripMenuItem();
            togglePinButton.Click += TogglePinMode_Click;

            changePortButton = new ToolStripMenuItem("Change Port", null, changePort);

            smoothingMenu = new ToolStripMenuItem("Cursor smoothing");
            foreach (var profile in SmoothingProfile.All)
            {
                var p = profile;
                var item = new ToolStripMenuItem(p.Title) { Tag = p.Key, CheckOnClick = false };
                item.Click += (s, e) => SetSmoothing(p);
                smoothingMenu.DropDownItems.Add(item);
            }
            RefreshSmoothingChecks();

            startupItem = new ToolStripMenuItem("Start with Windows") { Checked = IsStartupEnabled() };
            startupItem.Click += (s, e) =>
            {
                SetStartup(!startupItem.Checked);
                startupItem.Checked = IsStartupEnabled();
            };

            legacyItem = new ToolStripMenuItem("Allow old (unencrypted) apps") { Checked = Settings.AllowLegacyClients };
            legacyItem.Click += ToggleLegacyClients_Click;

            settingsSubMenu.DropDownItems.Add(togglePinButton);
            settingsSubMenu.DropDownItems.Add(changePortButton);
            settingsSubMenu.DropDownItems.Add(smoothingMenu);
            settingsSubMenu.DropDownItems.Add(startupItem);
            motionLogItem = new ToolStripMenuItem("Motion log (for troubleshooting)") { Checked = MotionDiag.Enabled };
            motionLogItem.Click += ToggleMotionLog_Click;

            settingsSubMenu.DropDownItems.Add(new ToolStripSeparator());
            settingsSubMenu.DropDownItems.Add(motionLogItem);
            settingsSubMenu.DropDownItems.Add(legacyItem);

            win11Item = new ToolStripMenuItem("Windows 11 style") { Checked = Settings.Win11Style };
            win11Item.Click += ToggleWin11Style_Click;
            if (Win11Style.IsSupported)
            {
                settingsSubMenu.DropDownItems.Add(win11Item);
                if (styled) settingsSubMenu.DropDownItems.Add(BuildBackdropMenu());
            }
            UpdatePinButtonText();

            var exitItem = new ToolStripMenuItem("Exit", null, Exit);
            menu.Items.Add(settingsSubMenu);
            menu.Items.Add(exitItem);

            tray.ContextMenuStrip = menu;

            if (styled)
            {
                Win11Style.Apply(menu, backdrop: Settings.MenuBackdrop, opacity: Settings.MenuOpacity, glyphs: new Dictionary<ToolStripItem, string>
                {
                    { ipItem, "\uE774" },                // globe
                    { pinItem, "\uE72E" },               // lock
                    { disconnectClientButton, "\uE711" },// cancel
                    { settingsSubMenu, "\uE713" },       // gear
                    { exitItem, "\uE7E8" }               // power
                });
                SystemEvents.UserPreferenceChanged += OnUserPreferenceChanged;
            }
        }

        /// <summary>Settings > Menu background: the material of the menu and how opaque its tint is. Applies at once.</summary>
        private ToolStripMenuItem BuildBackdropMenu()
        {
            var root = new ToolStripMenuItem("Menu background")
            {
                ToolTipText = "Acrylic is live blur and needs Windows transparency effects on and power saving off. " +
                              "The blurred snapshot works everywhere."
            };

            foreach (var (key, text) in new[]
            {
                ("acrylic", "Acrylic (live)"),
                ("blur", "Blurred snapshot"),
                ("solid", "Solid colour")
            })
            {
                var item = new ToolStripMenuItem(text);
                string k = key;
                item.Click += (s, e) => { Settings.MenuBackdrop = k; ApplyBackdropSettings(); };
                backdropItems.Add((item, key));
                root.DropDownItems.Add(item);
            }

            root.DropDownItems.Add(new ToolStripSeparator());
            var opacityMenu = new ToolStripMenuItem("Opacity");
            foreach (int percent in new[] { 30, 45, 60, 72, 85, 100 })
            {
                var item = new ToolStripMenuItem($"{percent} %");
                int pc = percent;
                item.Click += (s, e) => { Settings.MenuOpacity = pc; ApplyBackdropSettings(); };
                opacityItems.Add((item, percent));
                opacityMenu.DropDownItems.Add(item);
            }
            root.DropDownItems.Add(opacityMenu);

            RefreshBackdropChecks();
            return root;
        }

        private void ApplyBackdropSettings()
        {
            SettingsManager.Save(Settings);
            Win11Style.Configure(Settings.MenuBackdrop, Settings.MenuOpacity);
            RefreshBackdropChecks();
        }

        private void RefreshBackdropChecks()
        {
            string current = (Settings.MenuBackdrop ?? "acrylic").Trim().ToLowerInvariant();
            if (current != "blur" && current != "solid") current = "acrylic";
            foreach (var (item, key) in backdropItems) item.Checked = key == current;

            // the preset closest to the stored value is the one that is ticked
            int nearest = opacityItems.OrderBy(o => Math.Abs(o.percent - Settings.MenuOpacity)).First().percent;
            foreach (var (item, percent) in opacityItems) item.Checked = percent == nearest;
        }

        private void OnUserPreferenceChanged(object? sender, UserPreferenceChangedEventArgs e)
        {
            if (e.Category != UserPreferenceCategory.General) return;
            if (menu.IsHandleCreated) menu.BeginInvoke(new Action(Win11Style.OnSystemThemeChanged));
            else Win11Style.OnSystemThemeChanged();
        }

        private void ToggleWin11Style_Click(object? sender, EventArgs e)
        {
            Settings.Win11Style = !Settings.Win11Style;
            SettingsManager.Save(Settings);
            win11Item.Checked = Settings.Win11Style;
            MessageBox.Show("The menu style changes the next time AirMouse Host starts.", "AirMouse Host");
        }

        private void ToggleMotionLog_Click(object? sender, EventArgs e)
        {
            if (MotionDiag.Enabled)
            {
                MotionDiag.Stop();
            }
            else
            {
                MotionDiag.Start();
                MessageBox.Show(
                    "The host now writes one line per second about the motion stream to:\n\n" + MotionDiag.LogPath +
                    "\n\nUse the pointer for a while (including a pause and then moving again), turn the log off here and send the file.",
                    "Motion log", MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
            motionLogItem.Checked = MotionDiag.Enabled;
        }

        private void ToggleLegacyClients_Click(object? sender, EventArgs e)
        {
            if (!Settings.AllowLegacyClients)
            {
                var answer = MessageBox.Show(
                    "Phones with AirMouse 1.2.x send the PIN as plain text and their keyboard input is not encrypted. " +
                    "Anyone on your network can read it.\n\nAllow them anyway?",
                    "Allow old apps", MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2);
                if (answer != DialogResult.Yes) return;
            }

            Settings.AllowLegacyClients = !Settings.AllowLegacyClients;
            SettingsManager.Save(Settings);
            legacyItem.Checked = Settings.AllowLegacyClients;
        }

        private void SetSmoothing(SmoothingProfile profile)
        {
            Settings.SmoothingProfile = profile.Key;
            SettingsManager.Save(Settings);
            server.SetSmoothing(profile);
            RefreshSmoothingChecks();
        }

        private void RefreshSmoothingChecks()
        {
            foreach (ToolStripMenuItem item in smoothingMenu.DropDownItems)
                item.Checked = string.Equals(item.Tag as string, SmoothingProfile.FromKey(Settings.SmoothingProfile).Key, StringComparison.Ordinal);
        }

        private void UpdateStatus(string status)
        {
            if (menu.InvokeRequired)
            {
                menu.BeginInvoke(new Action(() => UpdateStatus(status)));
                return;
            }

            bool isConnected = server.CurrentSession != null;

            currDevLabel.Text = isConnected ? $"Connected: {status}" : status;
            disconnectClientButton.Enabled = isConnected;
            tray.Icon = TrayIcons.Get(isConnected);
            tray.Text = isConnected ? Truncate($"AirMouse - {status}", 63) : "AirMouse Host - waiting";

            if (!isConnected)
            {
                auth.RefreshPin();
                pinItem.Text = $"PIN: {auth.CurrentPin}  (click to copy)";
            }

            ipItem.Text = $"IP: {GetLocalIpAddress()}  (click to copy)";
        }

        private static string Truncate(string s, int max) => s.Length <= max ? s : s.Substring(0, max);

        private static void CopyToClipboard(string text)
        {
            try { Clipboard.SetText(text); } catch { }
        }

        private void TogglePinMode_Click(object? sender, EventArgs e)
        {
            if (!auth.Settings.UseStaticPin)
            {
                string? input = PromptInput("Enter Static PIN", "Please enter your permanent PIN code:", auth.Settings.StaticPin);

                if (!string.IsNullOrWhiteSpace(input))
                    auth.ToggleStaticPin(true, input.Trim());
            }
            else
            {
                auth.ToggleStaticPin(false);
            }

            UpdatePinButtonText();
        }

        private void UpdatePinButtonText()
        {
            togglePinButton.Text = auth.Settings.UseStaticPin ? "Switch to Dynamic PIN" : "Set Static PIN...";
            pinItem.Text = $"PIN: {auth.CurrentPin}  (click to copy)";
        }

        private static string? PromptInput(string title, string promptText, string defaultValue)
        {
            string input = Interaction.InputBox(promptText, title, defaultValue);
            return string.IsNullOrEmpty(input) ? null : input;
        }

        private void KickClient_Click(object? sender, EventArgs e)
        {
            server.DisconnectFromHost("Forcefully disconnected by host");
        }

        public void Exit(object? sender, EventArgs e)
        {
            SystemEvents.UserPreferenceChanged -= OnUserPreferenceChanged;
            tray.Visible = false;
            server.Stop(); // closes the session, TCP + UDP sockets and the motion thread
            tray.Dispose();
            Application.Exit();
        }

        public string GetLocalIpAddress()
        {
            try
            {
                using var socket = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, 0);
                socket.Connect("8.8.8.8", 65530);

                if (socket.LocalEndPoint is IPEndPoint endPoint)
                    return endPoint.Address.ToString();
            }
            catch
            {
                return "127.0.0.1";
            }

            return "127.0.0.1";
        }

        public void changePort(object? sender, EventArgs e)
        {
            string? input = PromptInput("Change Port", "Enter new port number (1024-65535):", Settings.Port.ToString());
            if (int.TryParse(input, out int newPort) && newPort >= 1024 && newPort <= 65535)
            {
                server.Stop();

                Settings.Port = newPort;
                SettingsManager.Save(Settings);

                LaunchTcpServer();

                currLocalPort.Text = $"Port: {Settings.Port}";
                ipItem.Text = $"IP: {GetLocalIpAddress()}  (click to copy)";
            }
            else
            {
                MessageBox.Show("Invalid port number. Please enter a value between 1024 and 65535.");
            }
        }

        // ---------- start with Windows ----------

        private static bool IsStartupEnabled()
        {
            try
            {
                using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, false);
                return key?.GetValue(RunValueName) != null;
            }
            catch
            {
                return false;
            }
        }

        private static void SetStartup(bool enable)
        {
            try
            {
                using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, true);
                if (key == null) return;

                if (enable)
                    key.SetValue(RunValueName, $"\"{Application.ExecutablePath}\"");
                else
                    key.DeleteValue(RunValueName, false);
            }
            catch (Exception ex)
            {
                MessageBox.Show($"Could not change startup setting: {ex.Message}");
            }
        }
    }
}
