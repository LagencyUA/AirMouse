namespace AirMouse_Host.input
{
    /// <summary>
    /// Mouse output. Movement and wheel go through <see cref="MotionPlayer"/> (jitter buffer + interpolation);
    /// buttons are injected immediately, after flushing pending motion so the click lands where the finger is.
    /// </summary>
    internal sealed class MouseHandler : IMotionSink, IDisposable
    {
        private readonly MotionPlayer player;
        private readonly NativeInput.INPUT[] emitBuffer = new NativeInput.INPUT[3]; // used by the player thread only
        private readonly bool[] held = new bool[5]; // left, right, middle, x1, x2
        private readonly object heldLock = new();

        public MotionIngress Ingress { get; }
        public double NowMs => player.NowMs;
        public double CurrentDelayMs => player.CurrentDelayMs;

        public MouseHandler(SmoothingProfile profile)
        {
            player = new MotionPlayer(this, profile);
            Ingress = new MotionIngress(player);
            player.Start();
        }

        public void SetProfile(SmoothingProfile profile) => player.SetProfile(profile);

        public void ResetMotion() => Ingress.Reset();

        /// <summary>TCP fallback path (UDP blocked): relative delta, timestamped on arrival.</summary>
        public void Move(int dx, int dy)
        {
            if (dx == 0 && dy == 0) return;
            Ingress.AddRelative(dx, dy, 0, 0, player.NowMs);
        }

        public void Scroll(int delta)
        {
            if (delta == 0) return;
            Ingress.AddRelative(0, 0, delta, 0, player.NowMs);
        }

        public void HScroll(int delta)
        {
            if (delta == 0) return;
            Ingress.AddRelative(0, 0, 0, delta, player.NowMs);
        }

        /// <summary>
        /// Pinch zoom: Ctrl + wheel. Ctrl down, wheel and Ctrl up go out in ONE SendInput call, so Ctrl can never
        /// get stuck and can never be released before the wheel event it belongs to.
        /// </summary>
        public void Zoom(int delta)
        {
            if (delta == 0) return;
            player.Flush();
            var buf = new NativeInput.INPUT[3];
            buf[0] = NativeInput.Key(0x11, 0x1D, 0);
            buf[1] = NativeInput.Mouse(0, 0, unchecked((uint)delta), NativeInput.MOUSEEVENTF_WHEEL);
            buf[2] = NativeInput.Key(0x11, 0x1D, NativeInput.KEYEVENTF_KEYUP);
            NativeInput.Send(buf, 3);
        }

        void IMotionSink.Emit(int dx, int dy, int wheel, int hwheel)
        {
            int n = 0;
            if (dx != 0 || dy != 0)
                emitBuffer[n++] = NativeInput.Mouse(dx, dy, 0, NativeInput.MOUSEEVENTF_MOVE);
            if (wheel != 0)
                emitBuffer[n++] = NativeInput.Mouse(0, 0, unchecked((uint)wheel), NativeInput.MOUSEEVENTF_WHEEL);
            if (hwheel != 0)
                emitBuffer[n++] = NativeInput.Mouse(0, 0, unchecked((uint)hwheel), NativeInput.MOUSEEVENTF_HWHEEL);
            NativeInput.Send(emitBuffer, n);
        }

        public void Click(string? button, string? state)
        {
            if (string.IsNullOrEmpty(button)) return;

            int idx;
            uint downFlag, upFlag, data = 0;
            switch (button.ToLowerInvariant())
            {
                case "left": idx = 0; downFlag = NativeInput.MOUSEEVENTF_LEFTDOWN; upFlag = NativeInput.MOUSEEVENTF_LEFTUP; break;
                case "right": idx = 1; downFlag = NativeInput.MOUSEEVENTF_RIGHTDOWN; upFlag = NativeInput.MOUSEEVENTF_RIGHTUP; break;
                case "middle": idx = 2; downFlag = NativeInput.MOUSEEVENTF_MIDDLEDOWN; upFlag = NativeInput.MOUSEEVENTF_MIDDLEUP; break;
                case "x1": idx = 3; downFlag = NativeInput.MOUSEEVENTF_XDOWN; upFlag = NativeInput.MOUSEEVENTF_XUP; data = NativeInput.XBUTTON1; break;
                case "x2": idx = 4; downFlag = NativeInput.MOUSEEVENTF_XDOWN; upFlag = NativeInput.MOUSEEVENTF_XUP; data = NativeInput.XBUTTON2; break;
                default: return;
            }

            player.Flush();

            switch ((state ?? string.Empty).ToLowerInvariant())
            {
                case "down":
                    lock (heldLock) held[idx] = true;
                    SendButtons(downFlag, 0, data);
                    break;
                case "up":
                    lock (heldLock) held[idx] = false;
                    SendButtons(upFlag, 0, data);
                    break;
                default: // click: down + up in one atomic call
                    SendButtons(downFlag, upFlag, data);
                    break;
            }
        }

        private static void SendButtons(uint first, uint second, uint data)
        {
            var buf = new NativeInput.INPUT[2];
            int n = 0;
            buf[n++] = NativeInput.Mouse(0, 0, data, first);
            if (second != 0)
                buf[n++] = NativeInput.Mouse(0, 0, data, second);
            NativeInput.Send(buf, n);
        }

        /// <summary>Release anything the phone left pressed (drag in progress when the link dropped).</summary>
        public void ReleaseAll()
        {
            uint[] ups =
            {
                NativeInput.MOUSEEVENTF_LEFTUP, NativeInput.MOUSEEVENTF_RIGHTUP, NativeInput.MOUSEEVENTF_MIDDLEUP,
                NativeInput.MOUSEEVENTF_XUP, NativeInput.MOUSEEVENTF_XUP
            };
            uint[] data = { 0, 0, 0, NativeInput.XBUTTON1, NativeInput.XBUTTON2 };

            for (int i = 0; i < held.Length; i++)
            {
                bool wasDown;
                lock (heldLock) { wasDown = held[i]; held[i] = false; }
                if (wasDown) SendButtons(ups[i], 0, data[i]);
            }
        }

        public void Dispose() => player.Dispose();
    }
}
