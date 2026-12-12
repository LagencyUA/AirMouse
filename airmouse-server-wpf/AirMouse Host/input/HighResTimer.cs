using System.Runtime.InteropServices;

namespace AirMouse_Host.input
{
    /// <summary>
    /// ~1 ms accurate sleep. Uses a high-resolution waitable timer (Windows 10 1803+),
    /// falls back to timeBeginPeriod(1) + Sleep(1) on older systems.
    /// Task.Delay / Thread.Sleep on the default 15.6 ms system tick was the main reason
    /// the old "6 ms" interpolation loop produced uneven ~64 Hz output.
    /// </summary>
    internal sealed class HighResTimer : IDisposable
    {
        private const uint CREATE_WAITABLE_TIMER_HIGH_RESOLUTION = 0x00000002;
        private const uint TIMER_ALL_ACCESS = 0x1F0003;

        [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
        private static extern IntPtr CreateWaitableTimerExW(IntPtr attrs, string? name, uint flags, uint access);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool SetWaitableTimer(IntPtr timer, ref long dueTime, int period, IntPtr completion, IntPtr arg, bool resume);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern uint WaitForSingleObject(IntPtr handle, uint milliseconds);

        [DllImport("kernel32.dll")]
        private static extern bool CloseHandle(IntPtr handle);

        [DllImport("winmm.dll")]
        private static extern uint timeBeginPeriod(uint ms);

        [DllImport("winmm.dll")]
        private static extern uint timeEndPeriod(uint ms);

        private IntPtr handle;
        private bool periodRaised;

        public bool IsHighResolution => handle != IntPtr.Zero;

        public HighResTimer()
        {
            try
            {
                handle = CreateWaitableTimerExW(IntPtr.Zero, null, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION, TIMER_ALL_ACCESS);
            }
            catch
            {
                handle = IntPtr.Zero;
            }

            if (handle == IntPtr.Zero)
            {
                try { periodRaised = timeBeginPeriod(1) == 0; } catch { periodRaised = false; }
            }
        }

        public void Wait(double milliseconds)
        {
            if (handle != IntPtr.Zero)
            {
                long due = -(long)(milliseconds * 10000.0); // negative = relative, 100 ns units
                if (SetWaitableTimer(handle, ref due, 0, IntPtr.Zero, IntPtr.Zero, false))
                {
                    WaitForSingleObject(handle, 100);
                    return;
                }
            }

            Thread.Sleep(milliseconds < 1 ? 1 : (int)milliseconds);
        }

        public void Dispose()
        {
            if (handle != IntPtr.Zero)
            {
                try { CloseHandle(handle); } catch { }
                handle = IntPtr.Zero;
            }

            if (periodRaised)
            {
                try { timeEndPeriod(1); } catch { }
                periodRaised = false;
            }
        }
    }
}
