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

        // ---- pinch zoom -------------------------------------------------------------------------------
        // Preferred: a real two-finger touch gesture injected through the synthetic pointer API (PinchInjector),
        // so apps zoom natively and smoothly. The finger spread arrives as "wheel" units on the motion channel
        // (1 unit = 1/4 screen pixel) and goes through the same jitter buffer as scrolling.
        // Fallback for Windows without that API: Ctrl is held and the units become fine wheel deltas.

        private enum ZoomMode { None, Touch, CtrlWheel }

        private const double UnitsPerPixel = 4.0;
        private const double WheelPerUnit = 7.0 / 16.0; // fallback: 8 units per phone pixel -> 3.5 wheel units

        private readonly PinchInjector pinch = new();
        private readonly object zoomLock = new();
        private ZoomMode zoomMode = ZoomMode.None;
        private int zoomGeneration;
        private double wheelRemainder;

        public bool NativePinchAvailable => pinch.IsAvailable;

        public void BeginZoom()
        {
            player.Flush(); // never while holding zoomLock: Emit (emitLock) takes zoomLock, Flush takes emitLock

            lock (zoomLock)
            {
                zoomGeneration++; // cancels a release that is still pending from the previous pinch
                if (zoomMode != ZoomMode.None) return;

                if (pinch.Begin())
                {
                    zoomMode = ZoomMode.Touch;
                }
                else
                {
                    SendCtrl(false);
                    zoomMode = ZoomMode.CtrlWheel;
                    wheelRemainder = 0;
                }
            }
        }

        /// <summary>
        /// The gesture ends only after the samples still waiting in the jitter buffer were played, otherwise the
        /// last part of the pinch would be lost (touch) or turn into a normal scroll (Ctrl fallback).
        /// </summary>
        public void EndZoom()
        {
            int generation;
            lock (zoomLock) generation = zoomGeneration;

            int wait = (int)player.CurrentDelayMs + 60;
            Task.Delay(wait).ContinueWith(_ =>
            {
                player.Flush();
                lock (zoomLock)
                {
                    if (zoomMode == ZoomMode.None || zoomGeneration != generation) return;
                    FinishZoomLocked();
                }
            });
        }

        private void FinishZoomLocked()
        {
            if (zoomMode == ZoomMode.Touch) pinch.End();
            else if (zoomMode == ZoomMode.CtrlWheel) SendCtrl(true);
            zoomMode = ZoomMode.None;
        }

        /// <summary>Called by the player for every wheel delta while a pinch is active.</summary>
        private void ApplyZoom(int units)
        {
            lock (zoomLock)
            {
                if (zoomMode == ZoomMode.Touch)
                {
                    pinch.Update(units / UnitsPerPixel);
                }
                else if (zoomMode == ZoomMode.CtrlWheel)
                {
                    wheelRemainder += units * WheelPerUnit;
                    int wheel = (int)wheelRemainder;
                    wheelRemainder -= wheel;
                    if (wheel != 0)
                    {
                        var buf = new NativeInput.INPUT[1];
                        buf[0] = NativeInput.Mouse(0, 0, unchecked((uint)wheel), NativeInput.MOUSEEVENTF_WHEEL);
                        NativeInput.Send(buf, 1);
                    }
                }
            }
        }

        private static void SendCtrl(bool up)
        {
            var buf = new NativeInput.INPUT[1];
            buf[0] = NativeInput.Key(0x11, 0x1D, up ? NativeInput.KEYEVENTF_KEYUP : 0);
            NativeInput.Send(buf, 1);
        }

        void IMotionSink.Emit(int dx, int dy, int wheel, int hwheel)
        {
            // while a pinch is active the "wheel" channel carries the finger spread, not a scroll
            int zoomUnits = 0;
            if (wheel != 0 && zoomMode != ZoomMode.None)
            {
                zoomUnits = wheel;
                wheel = 0;
            }

            int n = 0;
            if (dx != 0 || dy != 0)
                emitBuffer[n++] = NativeInput.Mouse(dx, dy, 0, NativeInput.MOUSEEVENTF_MOVE);
            if (wheel != 0)
                emitBuffer[n++] = NativeInput.Mouse(0, 0, unchecked((uint)wheel), NativeInput.MOUSEEVENTF_WHEEL);
            if (hwheel != 0)
                emitBuffer[n++] = NativeInput.Mouse(0, 0, unchecked((uint)hwheel), NativeInput.MOUSEEVENTF_HWHEEL);
            NativeInput.Send(emitBuffer, n);

            if (zoomUnits != 0) ApplyZoom(zoomUnits);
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
            lock (zoomLock)
            {
                if (zoomMode != ZoomMode.None) FinishZoomLocked();
            }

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

        public void Dispose()
        {
            lock (zoomLock)
            {
                if (zoomMode != ZoomMode.None) FinishZoomLocked();
            }
            pinch.Dispose();
            player.Dispose();
        }
    }
}
