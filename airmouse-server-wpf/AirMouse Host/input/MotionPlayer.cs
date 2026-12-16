using System.Diagnostics;

namespace AirMouse_Host.input
{
    internal interface IMotionSink
    {
        /// <summary>Relative cursor move, vertical and horizontal wheel delta, sent in one OS call.</summary>
        void Emit(int dx, int dy, int wheel, int hwheel);
    }

    public readonly struct SmoothingProfile
    {
        public string Key { get; }
        public string Title { get; }
        public double MinDelayMs { get; }
        public double MaxDelayMs { get; }
        /// <summary>Fraction of recent samples the buffer must cover without a stall (0..1).</summary>
        public double Coverage { get; }
        /// <summary>Extra safety margin added on top of the measured value, ms.</summary>
        public double MarginMs { get; }

        public SmoothingProfile(string key, string title, double min, double max, double coverage, double margin)
        {
            Key = key; Title = title; MinDelayMs = min; MaxDelayMs = max; Coverage = coverage; MarginMs = margin;
        }

        public static readonly SmoothingProfile LowLatency = new("LowLatency", "Low latency", 2, 25, 0.90, 0.0);
        public static readonly SmoothingProfile Balanced = new("Balanced", "Balanced", 5, 45, 0.97, 1.5);
        public static readonly SmoothingProfile Smooth = new("Smooth", "Smoothest", 12, 80, 0.995, 4.0);

        public static readonly SmoothingProfile[] All = { LowLatency, Balanced, Smooth };

        public static SmoothingProfile FromKey(string? key)
        {
            foreach (var p in All)
                if (string.Equals(p.Key, key, StringComparison.OrdinalIgnoreCase))
                    return p;
            return Balanced;
        }
    }

    /// <summary>
    /// Plays a timestamped trajectory back through an adaptive jitter buffer.
    ///
    /// Input  : samples (host-timeline ms, cumulative x, y, wheel).
    /// Output : on every tick the path is sampled at (now - delay), linearly interpolated,
    ///          converted to whole pixels from the *cumulative* position (so rounding never
    ///          accumulates), and emitted as one relative move.
    ///
    /// Compared with the previous EMA + exponential catch-up filter this is distance conserving,
    /// has no state that survives a stroke, and its output rate/phase does not depend on
    /// when packets happened to arrive - only on the timestamps the client recorded.
    /// </summary>
    internal sealed class MotionPlayer : IDisposable
    {
        private const int Capacity = 1024;

        private readonly double[] ts = new double[Capacity];
        private readonly double[] xs = new double[Capacity];
        private readonly double[] ys = new double[Capacity];
        private readonly double[] ws = new double[Capacity];
        private readonly double[] hs = new double[Capacity];
        private int head;
        private int count;

        private readonly object gate = new();
        private readonly object emitLock = new();
        private readonly IMotionSink sink;
        private readonly Stopwatch clock = Stopwatch.StartNew();
        private readonly ManualResetEventSlim wake = new(false);

        private SmoothingProfile profile;
        private double delay;
        private double lastTickMs;
        private double lastSampleT = double.NegativeInfinity;
        private bool lastWasKeepAlive;
        private double lastRealArrivalMs = double.NegativeInfinity;

        // How old was the previous sample when the next one arrived? The buffer must be at least
        // that long, otherwise the playhead reaches the newest sample before the next exists
        // (stall) and then jumps. This covers sampling interval + network jitter in one number.
        private const int AgeCapacity = 512;
        private const double AgeWindowMs = 1500.0;
        private readonly double[] ageTime = new double[AgeCapacity];
        private readonly double[] ageValue = new double[AgeCapacity];
        private readonly double[] scratch = new double[AgeCapacity];
        private int ageHead, ageCount;
        private double lastDelayUpdateMs;

        private bool hasBase;
        private double baseX, baseY, baseW, baseH;
        private int sentX, sentY, sentW, sentH;

        private Thread? thread;
        private volatile bool stop;

        public MotionPlayer(IMotionSink sink, SmoothingProfile profile)
        {
            this.sink = sink;
            this.profile = profile;
            delay = profile.MinDelayMs;
        }

        public double NowMs => clock.Elapsed.TotalMilliseconds;
        public double CurrentDelayMs { get { lock (gate) return delay; } }

        public void SetProfile(SmoothingProfile p)
        {
            lock (gate)
            {
                profile = p;
                delay = Math.Clamp(delay, p.MinDelayMs, p.MaxDelayMs);
            }
        }

        public void Start()
        {
            if (thread != null) return;
            thread = new Thread(Run)
            {
                IsBackground = true,
                Name = "AirMouse motion player",
                Priority = ThreadPriority.AboveNormal
            };
            thread.Start();
        }

        public void Dispose()
        {
            stop = true;
            wake.Set();
            thread?.Join(500);
        }

        /// <summary>Forget the current path (new session). Pending motion is dropped.</summary>
        public void Reset()
        {
            lock (gate)
            {
                head = 0;
                count = 0;
                hasBase = false;
                sentX = sentY = sentW = sentH = 0;
                lastSampleT = double.NegativeInfinity;
                lastWasKeepAlive = false;
                ageHead = ageCount = 0;
                delay = profile.MinDelayMs;
            }
        }

        /// <summary>
        /// Add a sample. <paramref name="tMs"/> is on the host timeline; x/y/w are cumulative.
        /// </summary>
        public void Add(double tMs, double x, double y, double w, double h, double nowMs, bool keepAlive = false)
        {
            lock (gate)
            {
                if (!hasBase)
                {
                    hasBase = true;
                    baseX = x; baseY = y; baseW = w; baseH = h;
                    sentX = sentY = sentW = sentH = 0;
                }

                double t = tMs;
                if (count > 0 && t < lastSampleT + 0.001)
                {
                    t = lastSampleT + 0.001; // keep the timeline strictly increasing
                    MotionDiag.Clamped();
                }

                // The age of a sample tells how long the buffer must be. A "still here" sample (nothing moved) and the
                // first real sample after one say nothing about that: the pointer is not visibly stalling.
                bool recordAge = !keepAlive && !lastWasKeepAlive;
                lastWasKeepAlive = keepAlive;
                if (!keepAlive) lastRealArrivalMs = nowMs;

                if (recordAge && count > 0 && t - lastSampleT < 100.0)
                {
                    // age of the previous sample at the moment its successor shows up
                    int ai = (ageHead + ageCount) % AgeCapacity;
                    if (ageCount == AgeCapacity)
                    {
                        ageHead = (ageHead + 1) % AgeCapacity;
                        ageCount--;
                    }
                    ageTime[ai] = nowMs;
                    ageValue[ai] = Math.Max(0.0, nowMs - lastSampleT);
                    ageCount++;
                }

                if (count == Capacity)
                {
                    head = (head + 1) % Capacity;
                    count--;
                }

                int idx = (head + count) % Capacity;
                ts[idx] = t; xs[idx] = x; ys[idx] = y; ws[idx] = w; hs[idx] = h;
                count++;
                lastSampleT = t;
            }

            wake.Set();
        }

        /// <summary>
        /// Jump to the newest known position right now (used before button events so a click
        /// lands where the finger actually is, not 'delay' ms behind).
        /// </summary>
        public void Flush()
        {
            lock (emitLock)
            {
                int dx, dy, dw, dh;
                lock (gate)
                {
                    if (!hasBase || count == 0) return;
                    int last = (head + count - 1) % Capacity;
                    head = last;
                    count = 1;
                    Quantise(xs[last], ys[last], ws[last], hs[last], out dx, out dy, out dw, out dh);
                }

                if (dx != 0 || dy != 0 || dw != 0 || dh != 0)
                    sink.Emit(dx, dy, dw, dh);
            }
        }

        private void Quantise(double px, double py, double pw, double ph, out int dx, out int dy, out int dw, out int dh)
        {
            int tx = (int)Math.Floor(px - baseX + 0.5);
            int ty = (int)Math.Floor(py - baseY + 0.5);
            int tw = (int)Math.Floor(pw - baseW + 0.5);
            int th = (int)Math.Floor(ph - baseH + 0.5);
            dx = tx - sentX; dy = ty - sentY; dw = tw - sentW; dh = th - sentH;
            sentX = tx; sentY = ty; sentW = tw; sentH = th;
        }

        // Called under 'gate'. Fast attack, slow release.
        private void UpdateDelay(double nowMs, double elapsedMs)
        {
            while (ageCount > 0 && nowMs - ageTime[ageHead] > AgeWindowMs)
            {
                ageHead = (ageHead + 1) % AgeCapacity;
                ageCount--;
            }

            if (ageCount < 8)
                return; // idle or too little data: keep the current value

            for (int i = 0; i < ageCount; i++)
                scratch[i] = ageValue[(ageHead + i) % AgeCapacity];
            Array.Sort(scratch, 0, ageCount);

            int idx = (int)Math.Ceiling(profile.Coverage * ageCount) - 1;
            idx = Math.Clamp(idx, 0, ageCount - 1);
            double wanted = Math.Clamp(scratch[idx] + profile.MarginMs, profile.MinDelayMs, profile.MaxDelayMs);

            if (wanted > delay)
                delay = wanted;                                   // grow immediately
            else
                delay = Math.Max(wanted, delay - 6.0 * Math.Min(elapsedMs, 200.0) / 1000.0); // shrink ~6 ms/s
        }

        /// <summary>
        /// One playout step. Public so the algorithm can be driven deterministically in tests.
        /// Returns true while there is still motion left to play.
        /// </summary>
        public bool Tick(double nowMs)
        {
            lock (emitLock)
            {
                int dx, dy, dw, dh;
                bool active;

                lock (gate)
                {
                    double dt = nowMs - lastTickMs;
                    lastTickMs = nowMs;

                    if (!hasBase || count == 0)
                        return false;

                    if (nowMs - lastDelayUpdateMs >= 50.0)
                    {
                        UpdateDelay(nowMs, nowMs - lastDelayUpdateMs);
                        lastDelayUpdateMs = nowMs;
                    }

                    double target = nowMs - delay;

                    // diagnostics: the playhead is past the newest sample while the finger is (was just) moving = a stall
                    if (MotionDiag.Enabled && nowMs - lastRealArrivalMs < 120.0 && target > ts[(head + count - 1) % Capacity])
                        MotionDiag.Starved(Math.Min(dt, 20.0));

                    while (count >= 2 && ts[(head + 1) % Capacity] <= target)
                    {
                        head = (head + 1) % Capacity;
                        count--;
                    }

                    double px, py, pw, ph;
                    if (count >= 2 && target > ts[head])
                    {
                        int i1 = (head + 1) % Capacity;
                        double span = ts[i1] - ts[head];
                        double f = span > 1e-9 ? (target - ts[head]) / span : 1.0;
                        px = xs[head] + (xs[i1] - xs[head]) * f;
                        py = ys[head] + (ys[i1] - ys[head]) * f;
                        pw = ws[head] + (ws[i1] - ws[head]) * f;
                        ph = hs[head] + (hs[i1] - hs[head]) * f;
                        active = true;
                    }
                    else
                    {
                        // Before the first sample or holding on the newest one.
                        px = xs[head]; py = ys[head]; pw = ws[head]; ph = hs[head];
                        active = count >= 2 || target < ts[head];
                    }

                    Quantise(px, py, pw, ph, out dx, out dy, out dw, out dh);
                }

                if (dx != 0 || dy != 0 || dw != 0 || dh != 0)
                    sink.Emit(dx, dy, dw, dh);

                return active;
            }
        }

        private void Run()
        {
            using var timer = new HighResTimer();

            while (!stop)
            {
                if (Tick(NowMs))
                {
                    timer.Wait(1.0);
                    continue;
                }

                // Idle: sleep until a sample arrives instead of burning 1000 wakeups/s.
                wake.Reset();
                if (!Tick(NowMs))
                    wake.Wait(250);
            }
        }
    }
}
