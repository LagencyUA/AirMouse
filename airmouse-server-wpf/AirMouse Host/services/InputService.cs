using AirMouse_Host.input;
using AirMouse_Host.models;
using System.Text.Json;

namespace AirMouse_Host.services
{
    internal sealed class InputService : IDisposable
    {
        private static readonly JsonSerializerOptions JsonOptions = new() { PropertyNameCaseInsensitive = true };

        private readonly KeyMapper keyboard = new();

        public MouseHandler Mouse { get; }

        public InputService(SmoothingProfile profile)
        {
            Mouse = new MouseHandler(profile);
        }

        /// <summary>
        /// Payload is a JSON document stored as a string inside the packet (kept for compatibility
        /// with saved layouts). It is parsed exactly once, no exception-driven fallbacks.
        /// </summary>
        public void Process(string? action, string? payload)
        {
            if (string.IsNullOrEmpty(action) || payload == null) return;

            try
            {
                switch (action)
                {
                    case "mouse_move":
                    {
                        var d = JsonSerializer.Deserialize<MousePayload>(payload, JsonOptions);
                        if (d != null) Mouse.Move(d.DX.GetValueOrDefault(), d.DY.GetValueOrDefault());
                        break;
                    }
                    case "mouse_button":
                    {
                        var d = JsonSerializer.Deserialize<MousePayload>(payload, JsonOptions);
                        if (d != null) Mouse.Click(d.Button, d.State);
                        break;
                    }
                    case "mouse_scroll":
                    {
                        var d = JsonSerializer.Deserialize<MousePayload>(payload, JsonOptions);
                        if (d != null) Mouse.Scroll(d.Scroll.GetValueOrDefault());
                        break;
                    }
                    case "mouse_hscroll":
                    {
                        var d = JsonSerializer.Deserialize<MousePayload>(payload, JsonOptions);
                        if (d != null) Mouse.HScroll(d.Scroll.GetValueOrDefault());
                        break;
                    }
                    case "mouse_zoom":
                    {
                        var d = JsonSerializer.Deserialize<MousePayload>(payload, JsonOptions);
                        if (d != null) Mouse.Zoom(d.Scroll.GetValueOrDefault());
                        break;
                    }
                    case "key_press":
                        HandleKey(payload);
                        break;
                    case "key_combo":
                    {
                        var d = JsonSerializer.Deserialize<KeyPayload>(payload, JsonOptions);
                        keyboard.Combo(d?.Keys);
                        break;
                    }
                    case "keyboard_text":
                        HandleKeyboardText(payload);
                        break;
                }
            }
            catch (JsonException ex)
            {
                System.Diagnostics.Debug.WriteLine($"Bad payload for {action}: {ex.Message}");
            }
        }

        private void HandleKey(string payload)
        {
            var data = JsonSerializer.Deserialize<KeyPayload>(payload, JsonOptions);
            if (data == null || string.IsNullOrEmpty(data.Key)) return;

            switch ((data.State ?? "press").ToLowerInvariant())
            {
                case "down": keyboard.PressDown(data.Key); break;
                case "up": keyboard.Release(data.Key); break;
                default: keyboard.Press(data.Key); break;
            }
        }

        private void HandleKeyboardText(string payload)
        {
            using var doc = JsonDocument.Parse(payload);
            foreach (var p in doc.RootElement.EnumerateObject())
            {
                if (string.Equals(p.Name, "Text", StringComparison.OrdinalIgnoreCase) && p.Value.ValueKind == JsonValueKind.String)
                {
                    keyboard.TypeText(p.Value.GetString()); // whitespace preserved exactly
                    return;
                }
            }
        }

        public void ReleaseAll()
        {
            Mouse.ReleaseAll();
            keyboard.ReleaseAll();
        }

        public void Dispose() => Mouse.Dispose();
    }
}
