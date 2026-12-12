namespace AirMouse_Host.input
{
    /// <summary>
    /// Estimates (hostTime - clientTime) from packet arrivals using a sliding-window minimum.
    /// The minimum is reached by the packet that suffered the least network delay, so
    /// "client time + offset" is the earliest moment the sample could have been seen on the host.
    /// The window re-evaluates continuously, which also absorbs clock drift between the two devices.
    /// </summary>
    internal sealed class ClockSync
    {
        private const int Buckets = 12;
        private const double BucketMs = 250.0; // 12 * 250 ms = 3 s window

        private readonly double[] mins = new double[Buckets];
        private readonly long[] ids = new long[Buckets];
        private bool initialised;

        public double Offset { get; private set; }

        public void Reset()
        {
            initialised = false;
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

            int slot = (int)(((id % Buckets) + Buckets) % Buckets);
            if (ids[slot] != id)
            {
                ids[slot] = id;
                mins[slot] = d;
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
