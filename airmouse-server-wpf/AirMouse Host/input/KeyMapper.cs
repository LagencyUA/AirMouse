using System.Runtime.InteropServices;
using System.Text;

namespace AirMouse_Host.input
{
    public class KeyMapper
    {
        [DllImport("user32.dll", CharSet = CharSet.Unicode)]
        private static extern short VkKeyScan(char ch);

        private readonly Dictionary<string, ushort> map = new(StringComparer.OrdinalIgnoreCase);
        private readonly HashSet<ushort> held = new();
        private readonly object heldLock = new();

        // Keys that must carry KEYEVENTF_EXTENDEDKEY, otherwise Windows treats the arrows / Home / End /
        // Insert / Delete as their numpad twins whenever NumLock is on.
        private static readonly HashSet<ushort> Extended = new()
        {
            0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, // PgUp PgDn End Home arrows
            0x2C, 0x2D, 0x2E,                               // PrintScreen Insert Delete
            0x5B, 0x5C,                                     // Win
            0x90,                                           // NumLock
            0xA3, 0xA5                                      // RCtrl RAlt
        };

        private static readonly HashSet<string> ModifierNames = new(StringComparer.OrdinalIgnoreCase)
        {
            "SHIFT", "CTRL", "CONTROL", "ALT", "WIN", "LWIN", "RWIN", "LSHIFT", "RSHIFT", "LCTRL", "RCTRL", "LALT", "RALT"
        };

        public KeyMapper()
        {
            InitializeStaticKeys();
            InitializeNumericKeys();
            InitializeStandardLatin();
        }

        private void InitializeStaticKeys()
        {
            map["ENTER"] = 0x0D;
            map["ESC"] = 0x1B;
            map["SPACE"] = 0x20;
            map["TAB"] = 0x09;
            map["BACKSPACE"] = 0x08;

            // Modifier keys
            map["CTRL"] = 0x11;
            map["CONTROL"] = 0x11;
            map["LCTRL"] = 0xA2;
            map["RCTRL"] = 0xA3;
            map["SHIFT"] = 0x10;
            map["LSHIFT"] = 0xA0;
            map["RSHIFT"] = 0xA1;
            map["ALT"] = 0x12;
            map["LALT"] = 0xA4;
            map["RALT"] = 0xA5;
            map["WIN"] = 0x5B;
            map["LWIN"] = 0x5B;
            map["RWIN"] = 0x5C;
            map["CAPSLOCK"] = 0x14;
            map["NUMLOCK"] = 0x90;

            for (int i = 1; i <= 12; i++)
                map[$"F{i}"] = (ushort)(0x70 + i - 1);

            map["LEFT"] = 0x25;
            map["UP"] = 0x26;
            map["RIGHT"] = 0x27;
            map["DOWN"] = 0x28;

            map["PRINTSCREEN"] = 0x2C; // was 0x9A (VK_ATTN) in the old table
            map["SCROLLLOCK"] = 0x91;
            map["PAUSE"] = 0x13;
            map["INSERT"] = 0x2D;
            map["DELETE"] = 0x2E;
            map["HOME"] = 0x24;
            map["END"] = 0x23;
            map["PAGEUP"] = 0x21;
            map["PAGEDOWN"] = 0x22;

            map["VOLUME_MUTE"] = 0xAD;
            map["VOLUME_DOWN"] = 0xAE;
            map["VOLUME_UP"] = 0xAF;
            map["MEDIA_NEXT_TRACK"] = 0xB0;
            map["MEDIA_PREV_TRACK"] = 0xB1;
            map["MEDIA_STOP"] = 0xB2;
            map["MEDIA_PLAY_PAUSE"] = 0xB3;
        }

        private void InitializeNumericKeys()
        {
            for (int i = 0; i <= 9; i++)
                map[i.ToString()] = (ushort)(0x30 + i);
        }

        private void InitializeStandardLatin()
        {
            for (char c = 'A'; c <= 'Z'; c++)
                map[c.ToString()] = (ushort)c;
        }

        // ---------- public API ----------

        public void Press(string key)
        {
            var batch = new List<NativeInput.INPUT>(2);
            var vk = GetVkCode(key);
            if (vk != 0)
            {
                batch.Add(Vk(vk, false));
                batch.Add(Vk(vk, true));
            }
            else if (!string.IsNullOrEmpty(key) && key.Length == 1)
            {
                batch.Add(Unicode(key[0], false));
                batch.Add(Unicode(key[0], true));
            }
            SendBatch(batch);
        }

        public void PressDown(string key)
        {
            var vk = GetVkCode(key);
            if (vk != 0)
            {
                lock (heldLock) held.Add(vk);
                SendBatch(new List<NativeInput.INPUT> { Vk(vk, false) });
            }
            else if (!string.IsNullOrEmpty(key) && key.Length == 1)
            {
                SendBatch(new List<NativeInput.INPUT> { Unicode(key[0], false) });
            }
        }

        public void Release(string key)
        {
            var vk = GetVkCode(key);
            if (vk != 0)
            {
                lock (heldLock) held.Remove(vk);
                SendBatch(new List<NativeInput.INPUT> { Vk(vk, true) });
            }
            else if (!string.IsNullOrEmpty(key) && key.Length == 1)
            {
                SendBatch(new List<NativeInput.INPUT> { Unicode(key[0], true) });
            }
        }

        public void Combo(List<string>? keys)
        {
            // limit and blocklist (Ctrl+Alt+Del, Alt+F4, Win+L ...): see KeyComboPolicy
            string? refused = KeyComboPolicy.Check(keys);
            if (refused != null)
            {
                System.Diagnostics.Debug.WriteLine($"Key combination refused: {refused}");
                return;
            }

            var modifiers = new List<ushort>();
            var regular = new List<ushort>();

            foreach (var key in keys)
            {
                ushort vk = GetVkCode(key);
                if (vk == 0)
                    continue;

                if (ModifierNames.Contains(key))
                    modifiers.Add(vk);
                else
                    regular.Add(vk);
            }

            // One atomic SendInput: modifiers down, keys down/up, modifiers up (reverse order).
            var batch = new List<NativeInput.INPUT>(modifiers.Count * 2 + regular.Count * 2);
            foreach (var m in modifiers) batch.Add(Vk(m, false));
            foreach (var r in regular) { batch.Add(Vk(r, false)); batch.Add(Vk(r, true)); }
            for (int i = modifiers.Count - 1; i >= 0; i--) batch.Add(Vk(modifiers[i], true));
            SendBatch(batch);
        }

        /// <summary>Release every key the phone left held (link dropped while a modifier was down).</summary>
        public void ReleaseAll()
        {
            ushort[] snapshot;
            lock (heldLock)
            {
                snapshot = held.ToArray();
                held.Clear();
            }
            if (snapshot.Length == 0) return;

            var batch = new List<NativeInput.INPUT>(snapshot.Length);
            foreach (var vk in snapshot) batch.Add(Vk(vk, true));
            SendBatch(batch);
        }

        public ushort GetVkCode(string? key)
        {
            if (string.IsNullOrEmpty(key)) return 0;

            if (map.TryGetValue(key, out ushort staticCode))
                return staticCode;

            if (key.Length == 1)
            {
                short scanResult = VkKeyScan(key[0]);
                byte vkCode = (byte)(scanResult & 0xFF);
                if (vkCode != 0xFF)
                    return vkCode;
            }

            return 0; // Unknown key
        }

        /// <summary>Typed as Unicode, so any layout / language works. Sent in large atomic batches.</summary>
        public void TypeText(string? text)
        {
            if (string.IsNullOrEmpty(text))
                return;

            var batch = new List<NativeInput.INPUT>(Math.Min(text.Length * 2, 256));

            foreach (char c in text)
            {
                if (c == '\r') continue;
                if (c == '\n')
                {
                    batch.Add(Vk(0x0D, false)); batch.Add(Vk(0x0D, true));
                }
                else if (c == '\t')
                {
                    batch.Add(Vk(0x09, false)); batch.Add(Vk(0x09, true));
                }
                else
                {
                    batch.Add(Unicode(c, false));
                    batch.Add(Unicode(c, true));
                }

                if (batch.Count >= 240)
                {
                    SendBatch(batch);
                    batch.Clear();
                }
            }

            SendBatch(batch);
        }

        // ---------- helpers ----------

        private static NativeInput.INPUT Vk(ushort vk, bool keyUp)
        {
            uint flags = keyUp ? NativeInput.KEYEVENTF_KEYUP : 0;
            if (Extended.Contains(vk))
                flags |= NativeInput.KEYEVENTF_EXTENDEDKEY;

            ushort scan = 0;
            try { scan = (ushort)NativeInput.MapVirtualKey(vk, 0); } catch { }
            return NativeInput.Key(vk, scan, flags);
        }

        private static NativeInput.INPUT Unicode(char c, bool keyUp)
        {
            uint flags = NativeInput.KEYEVENTF_UNICODE | (keyUp ? NativeInput.KEYEVENTF_KEYUP : 0);
            return NativeInput.Key(0, c, flags);
        }

        private static void SendBatch(List<NativeInput.INPUT> batch)
        {
            if (batch.Count == 0) return;
            NativeInput.Send(batch.ToArray(), batch.Count);
        }
    }
}
