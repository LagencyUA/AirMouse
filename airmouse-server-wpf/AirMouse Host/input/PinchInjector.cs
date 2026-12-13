using System.Diagnostics;
using System.Runtime.InteropServices;

namespace AirMouse_Host.input
{
    /// <summary>
    /// Native pinch-to-zoom: injects a two-finger touch gesture through the Win32 synthetic pointer API
    /// (Windows 10 1809+), the same way a real touchscreen / precision touchpad would. Apps then zoom through
    /// Direct Manipulation (smooth, per-app native behaviour) instead of Ctrl + wheel or Ctrl + '+' / '-'.
    ///
    /// A synthetic touch device is created once at startup. A gesture is
    ///   Begin()   DOWN frame, two fingers symmetric around the cursor
    ///   Update()  UPDATE frames, fingers move apart / together symmetrically
    ///   End()     UP frame
    /// Every frame carries both contacts in one InjectSyntheticPointerInput call, positions in physical screen
    /// pixels (the process is Per-Monitor-V2 DPI aware), clamped to the monitor, with strictly increasing
    /// dwTime / PerformanceCount.
    /// </summary>
    internal sealed class PinchInjector : IDisposable
    {
        // ---- native ---------------------------------------------------------------------------------------

        private const uint PT_TOUCH = 2;
        private const uint POINTER_FEEDBACK_NONE = 3; // no touch visualisation circles on screen

        private const uint POINTER_FLAG_INRANGE = 0x00000002;
        private const uint POINTER_FLAG_INCONTACT = 0x00000004;
        private const uint POINTER_FLAG_DOWN = 0x00010000;
        private const uint POINTER_FLAG_UPDATE = 0x00020000;
        private const uint POINTER_FLAG_UP = 0x00040000;

        private const uint TOUCH_MASK_CONTACTAREA = 0x1;
        private const uint TOUCH_MASK_ORIENTATION = 0x2;
        private const uint TOUCH_MASK_PRESSURE = 0x4;

        private const uint MONITOR_DEFAULTTONEAREST = 2;

        [StructLayout(LayoutKind.Sequential)]
        internal struct POINT { public int x; public int y; }

        [StructLayout(LayoutKind.Sequential)]
        internal struct RECT { public int left; public int top; public int right; public int bottom; }

        [StructLayout(LayoutKind.Sequential)]
        internal struct POINTER_INFO
        {
            public uint pointerType;
            public uint pointerId;
            public uint frameId;
            public uint pointerFlags;
            public IntPtr sourceDevice;
            public IntPtr hwndTarget;
            public POINT ptPixelLocation;
            public POINT ptHimetricLocation;
            public POINT ptPixelLocationRaw;
            public POINT ptHimetricLocationRaw;
            public uint dwTime;
            public uint historyCount;
            public int InputData;
            public uint dwKeyStates;
            public ulong PerformanceCount;
            public int ButtonChangeType;
        }

        [StructLayout(LayoutKind.Sequential)]
        internal struct POINTER_TOUCH_INFO
        {
            public POINTER_INFO pointerInfo;
            public uint touchFlags;
            public uint touchMask;
            public RECT rcContact;
            public RECT rcContactRaw;
            public uint orientation;
            public uint pressure;
        }

        /// <summary>POINTER_TYPE_INFO: type + union(touch, pen, ...). The touch member is the largest one.</summary>
        [StructLayout(LayoutKind.Sequential)]
        internal struct POINTER_TYPE_INFO
        {
            public uint type;
            public POINTER_TOUCH_INFO touchInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct MONITORINFO
        {
            public uint cbSize;
            public RECT rcMonitor;
            public RECT rcWork;
            public uint dwFlags;
        }

        [DllImport("user32.dll", SetLastError = true)]
        private static extern IntPtr CreateSyntheticPointerDevice(uint pointerType, uint maxCount, uint mode);

        [DllImport("user32.dll", SetLastError = true)]
        private static extern bool InjectSyntheticPointerInput(IntPtr device, [In] POINTER_TYPE_INFO[] info, uint count);

        [DllImport("user32.dll")]
        private static extern void DestroySyntheticPointerDevice(IntPtr device);

        [DllImport("user32.dll")]
        private static extern bool GetCursorPos(out POINT point);

        [DllImport("user32.dll")]
        private static extern IntPtr MonitorFromPoint(POINT point, uint flags);

        [DllImport("user32.dll")]
        private static extern bool GetMonitorInfo(IntPtr monitor, ref MONITORINFO info);

        // ---- gesture geometry (physical pixels) ----------------------------------------------------------

        private const double StartDistance = 160;  // distance between the fingers when the gesture starts
        private const double MinDistance = 24;

        private readonly object gate = new();
        private readonly POINTER_TYPE_INFO[] frame = new POINTER_TYPE_INFO[2];
        private IntPtr device;
        private bool active;
        private double distance;
        private double maxDistance;
        private int centerX, centerY;
        private RECT bounds;
        private uint lastTime;
        private ulong lastCounter;

        /// <summary>True when the synthetic touch device exists (Windows 10 1809 or newer).</summary>
        public bool IsAvailable => device != IntPtr.Zero;
        public bool IsActive { get { lock (gate) return active; } }

        public PinchInjector()
        {
            try
            {
                device = CreateSyntheticPointerDevice(PT_TOUCH, 2, POINTER_FEEDBACK_NONE);
            }
            catch (Exception) // missing export (old Windows) or not Windows at all
            {
                device = IntPtr.Zero;
            }
        }

        public bool Begin()
        {
            lock (gate)
            {
                if (device == IntPtr.Zero) return false;
                if (active) return true;
                if (!GetCursorPos(out var cursor)) return false;

                var info = new MONITORINFO { cbSize = (uint)Marshal.SizeOf<MONITORINFO>() };
                IntPtr monitor = MonitorFromPoint(cursor, MONITOR_DEFAULTTONEAREST);
                if (monitor == IntPtr.Zero || !GetMonitorInfo(monitor, ref info)) return false;
                bounds = info.rcMonitor;

                // the gesture is centred on the cursor (apps zoom around that point); near an edge the centre
                // moves inwards just enough for the start distance to fit
                double half = StartDistance / 2;
                centerX = (int)Math.Clamp(cursor.x, bounds.left + half + 1, bounds.right - 2 - half);
                centerY = Math.Clamp(cursor.y, bounds.top + 1, bounds.bottom - 2);
                maxDistance = 2 * Math.Min(centerX - bounds.left - 1, bounds.right - 2 - centerX);
                maxDistance = Math.Max(maxDistance, StartDistance);
                distance = StartDistance;

                if (!Inject(POINTER_FLAG_DOWN | POINTER_FLAG_INRANGE | POINTER_FLAG_INCONTACT, up: false))
                    return false;
                active = true;
                return true;
            }
        }

        /// <summary>Move the fingers apart (positive) or together (negative) by <paramref name="deltaPixels"/>.</summary>
        public void Update(double deltaPixels)
        {
            lock (gate)
            {
                if (!active) return;
                double next = Math.Clamp(distance + deltaPixels, MinDistance, maxDistance);
                if (Math.Abs(next - distance) < 0.5) return;
                distance = next;
                Inject(POINTER_FLAG_UPDATE | POINTER_FLAG_INRANGE | POINTER_FLAG_INCONTACT, up: false);
            }
        }

        public void End()
        {
            lock (gate)
            {
                if (!active) return;
                active = false;
                Inject(POINTER_FLAG_UP, up: true);
            }
        }

        private bool Inject(uint flags, bool up)
        {
            int half = (int)Math.Round(distance / 2);

            // dwTime (ms) and PerformanceCount (us) must grow on every frame or Direct Manipulation ignores it
            uint time = (uint)Environment.TickCount;
            if (time <= lastTime) time = lastTime + 1;
            lastTime = time;
            ulong counter = (ulong)(Stopwatch.GetTimestamp() * (1_000_000.0 / Stopwatch.Frequency));
            if (counter <= lastCounter) counter = lastCounter + 1;
            lastCounter = counter;

            for (uint i = 0; i < 2; i++)
            {
                int x = i == 0 ? centerX - half : centerX + half;
                x = Math.Clamp(x, bounds.left, bounds.right - 1);
                int y = Math.Clamp(centerY, bounds.top, bounds.bottom - 1);

                var contact = new POINTER_TOUCH_INFO();
                contact.pointerInfo.pointerType = PT_TOUCH;
                contact.pointerInfo.pointerId = i;
                contact.pointerInfo.pointerFlags = flags;
                contact.pointerInfo.ptPixelLocation = new POINT { x = x, y = y };
                contact.pointerInfo.ptPixelLocationRaw = contact.pointerInfo.ptPixelLocation;
                contact.pointerInfo.dwTime = time;
                contact.pointerInfo.PerformanceCount = counter;
                contact.touchMask = TOUCH_MASK_CONTACTAREA | TOUCH_MASK_ORIENTATION | TOUCH_MASK_PRESSURE;
                contact.rcContact = new RECT { left = x - 3, top = y - 3, right = x + 3, bottom = y + 3 };
                contact.rcContactRaw = contact.rcContact;
                contact.orientation = 90;
                contact.pressure = up ? 0u : 32000u;

                frame[i] = new POINTER_TYPE_INFO { type = PT_TOUCH, touchInfo = contact };
            }

            return InjectSyntheticPointerInput(device, frame, 2);
        }

        public void Dispose()
        {
            End();
            lock (gate)
            {
                if (device != IntPtr.Zero)
                {
                    try { DestroySyntheticPointerDevice(device); } catch { }
                    device = IntPtr.Zero;
                }
            }
        }
    }
}
