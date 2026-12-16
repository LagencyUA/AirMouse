namespace AirMouse_Host.input
{
    /// <summary>
    /// Turns raw motion packets into samples on the host timeline.
    ///
    /// UDP packets carry *cumulative* fixed-point counters (1/256 px) plus the client's sample time.
    /// Cumulative values make the channel loss- and reorder-tolerant: a missing packet is simply
    /// covered by the next one and an old packet can be discarded by sequence number.
    /// The same host-composed cumulative path is also fed by the TCP fallback (relative deltas).
    /// </summary>
    internal sealed class MotionIngress
    {
        private readonly MotionPlayer player;
        private readonly ClockSync sync = new();
        private readonly object gate = new();

        private bool haveSeq;
        private uint lastSeq;

        private bool haveClientTime;
        private int lastClient32;
        private double clientUnwrapped;

        private bool haveCum;
        private int lastX, lastY, lastW, lastH;
        private double cumX, cumY, cumW, cumH;

        public MotionIngress(MotionPlayer player)
        {
            this.player = player;
        }

        public double ClockOffsetMs => sync.Offset;

        public void Reset()
        {
            lock (gate)
            {
                haveSeq = false;
                haveClientTime = false;
                haveCum = false;
                cumX = cumY = cumW = cumH = 0;
                sync.Reset();
            }
            player.Reset();
        }

        /// <param name="seq">packet sequence number</param>
        /// <param name="clientMs">client sample time, ms, wraps at 2^32</param>
        /// <param name="x">cumulative X, 1/256 px</param>
        /// <param name="y">cumulative Y, 1/256 px</param>
        /// <param name="w">cumulative wheel, 1/256 wheel units (120 = one notch)</param>
        /// <param name="h">cumulative horizontal wheel, 1/256 wheel units</param>
        /// <param name="nowMs">host monotonic arrival time</param>
        public void OnPacket(uint seq, int clientMs, int x, int y, int w, int h, double nowMs)
        {
            lock (gate)
            {
                if (haveSeq && unchecked((int)(seq - lastSeq)) <= 0)
                    return; // duplicate or older than something we already applied
                haveSeq = true;
                lastSeq = seq;

                if (!haveClientTime)
                {
                    clientUnwrapped = clientMs;
                    haveClientTime = true;
                }
                else
                {
                    clientUnwrapped += unchecked(clientMs - lastClient32);
                }
                lastClient32 = clientMs;

                double offset = sync.Update(nowMs, clientUnwrapped);
                double tHost = clientUnwrapped + offset;

                if (!haveCum)
                {
                    haveCum = true;
                    lastX = x; lastY = y; lastW = w; lastH = h;
                }

                bool moved = x != lastX || y != lastY || w != lastW || h != lastH;
                cumX += unchecked(x - lastX) / 256.0;
                cumY += unchecked(y - lastY) / 256.0;
                cumW += unchecked(w - lastW) / 256.0;
                cumH += unchecked(h - lastH) / 256.0;
                lastX = x; lastY = y; lastW = w; lastH = h;

                // "still here" packets (the phone keeps the radio and the clock estimate warm while the screen is open)
                // carry no movement: they feed the clock estimate and anchor the path, nothing else
                player.Add(tHost, cumX, cumY, cumW, cumH, nowMs, keepAlive: !moved);
                if (MotionDiag.Enabled) MotionDiag.OnPacket(nowMs, !moved, offset, player.CurrentDelayMs);
            }
        }

        /// <summary>TCP fallback: relative deltas, timestamped by arrival.</summary>
        public void AddRelative(double dx, double dy, double dw, double dh, double nowMs)
        {
            lock (gate)
            {
                cumX += dx; cumY += dy; cumW += dw; cumH += dh;
                player.Add(nowMs, cumX, cumY, cumW, cumH, nowMs);
            }
        }
    }
}
