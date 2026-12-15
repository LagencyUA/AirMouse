namespace AirMouse_Host.input
{
    /// <summary>
    /// Which key combinations a phone may send (the "key_combo" action: key combination widgets and
    /// sticky modifiers + key). The same rules exist in the app (util/KeyComboPolicy.kt) so the editor can warn,
    /// but the host is the one that enforces them, whatever a layout file or a modified app sends.
    ///
    ///  - at most <see cref="MaxKeys"/> keys, no key twice
    ///  - a combination that CONTAINS a blocked one is blocked too (Ctrl+Alt+Shift+Del is still Ctrl+Alt+Del)
    /// </summary>
    internal static class KeyComboPolicy
    {
        public const int MaxKeys = 4;

        /// <summary>Combinations that close, lock, restart or otherwise take the PC away from its user.</summary>
        private static readonly string[][] Blocked =
        {
            new[] { "CTRL", "ALT", "DELETE" },   // security screen / sign out / shutdown menu
            new[] { "ALT", "F4" },               // closes the window, on the desktop opens the shutdown dialog
            new[] { "WIN", "L" },                // locks the PC; nobody is there to unlock it
            new[] { "WIN", "R" },                // Run dialog: starts any program
            new[] { "CTRL", "SHIFT", "WIN", "B" }, // restarts the graphics driver (black screen)
            new[] { "CTRL", "WIN", "F4" },       // closes the virtual desktop with all its windows
        };

        /// <summary>null = allowed, otherwise the reason.</summary>
        public static string? Check(IReadOnlyList<string>? keys)
        {
            if (keys == null || keys.Count == 0) return "empty";
            if (keys.Count > MaxKeys) return "too many keys";

            var set = new HashSet<string>();
            foreach (var k in keys)
            {
                var c = Canonical(k);
                if (c.Length == 0) return "empty key";
                if (!set.Add(c)) return "key used twice";
            }

            foreach (var combo in Blocked)
                if (combo.All(set.Contains))
                    return "blocked: " + string.Join("+", combo);

            return null;
        }

        private static string Canonical(string? key)
        {
            string k = (key ?? "").Trim().ToUpperInvariant();
            return k switch
            {
                "CONTROL" or "LCTRL" or "RCTRL" => "CTRL",
                "LSHIFT" or "RSHIFT" => "SHIFT",
                "LALT" or "RALT" => "ALT",
                "LWIN" or "RWIN" => "WIN",
                "DEL" => "DELETE",
                "ESCAPE" => "ESC",
                _ => k
            };
        }
    }
}
