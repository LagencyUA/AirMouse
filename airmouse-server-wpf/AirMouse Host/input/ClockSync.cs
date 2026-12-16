namespace AirMouse_Host.input
{
    /// <summary>
    /// Estimates (hostTime - clientTime) from packet arrivals using a sliding-window minimum.
    /// The minimum is reached by the packet that suffered the least network delay, so
    /// "client time + offset" is the earliest moment the sample could have been seen on the host.
    /// The window re-evaluates continuously, which also absorbs clock drift between the two devices.
    ///
    /// After a pause longer than the window (the user stopped touching the pad for a few seconds) every bucket is
    /// stale. The first packets after the pause are often late (the phone's Wi-Fi was asleep), so taking the offset
    /// from them would put the whole timeline too late, and it would then slide back over the next seconds while the
    /// window finds better packets: a cursor that stalls and jumps for a few seconds. So the last good offset, plus
    /// what two crystals can drift in that time, is used as a stand-in until the window has real data again.
    /// </summary>
    internal sealed class ClockSync
    {
        private const int Buckets = 12;
        private const double BucketMs = 250.0; // 12 * 250 ms = 3 s window

        private readonly double[] mins = new double[Buckets];
        private readonly long[] ids = new long[Buckets];
        private bool initialised;

        // clock drift between two devices is tens of ppm; never trust more than a few ms per minute
        private const double DriftPerMs = 50e-6;
        private const double MaxDriftMs = 25.0;
        private bool haveLast;
        private double lastHostMs;

        public double Offset { get; private set; }

        public void Reset()
        {
            initialised = false;
            haveLast = false;
            Offset = 0;
        }

        /// <param name="hostNowMs">host monotonic time at arrival</param>
        /// <param name="clientMs">client sample time (unwrapped)</param>
        public double Update(double hostNowMs, double clientMs)
        {
            double d = hostNowMs - clientMs;
            long id = (long)Math.Floor(hostNowMs / BucketMs);

            if (!initialised)
            {
                for (int i = 0; i < Buckets; i++)
                {
                    mins[i] = double.PositiveInfinity;
                    ids[i] = long.MinValue;
                }
                initialised = true;
            }

            // everything we knew has expired: start from the last offset instead of from this (maybe late) packet
            bool afterPause = haveLast && hostNowMs - lastHostMs > Buckets * BucketMs;
            double seed = afterPause ? Offset + Math.Min((hostNowMs - lastHostMs) * DriftPerMs, MaxDriftMs) : double.PositiveInfinity;
            lastHostMs = hostNowMs;
            haveLast = true;

            int slot = (int)(((id % Buckets) + Buckets) % Buckets);
            if (ids[slot] != id)
            {
                ids[slot] = id;
                mins[slot] = Math.Min(d, seed);
            }
            else if (d < mins[slot])
            {
                mins[slot] = d;
            }

            double best = double.PositiveInfinity;
            for (int i = 0; i < Buckets; i++)
            {
                if (id - ids[i] < Buckets && mins[i] < best)
                    best = mins[i];
            }

            Offset = best;
            return Offset;
        }
    }
}
