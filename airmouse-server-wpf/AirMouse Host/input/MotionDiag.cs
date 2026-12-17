using System.Text;

namespace AirMouse_Host.input
{
    /// <summary>
    /// Optional log of how the motion stream behaves (tray menu > Settings > "Motion log"). One CSV line per second
    /// in %AppData%\AirMouseHost\motion-log.csv. It exists to find out WHY a cursor is choppy:
    ///   packets / idlePackets   real motion packets and "still here" packets of the last second
    ///   gapP50 / gapP95 / gapMax ms between arrivals of real motion packets (network + sampling jitter)
    ///   clamped      samples whose time had to be pushed forward because the clock offset moved backwards
    ///   starvedMs    time the playback had caught up with the newest sample while the finger was moving (= stalls)
    ///   delayMs      current size of the jitter buffer
    ///   offsetMs     estimated clock offset phone -> host, offsetStepMax the biggest change within the second
    /// </summary>
    internal static class MotionDiag
    {
        public static volatile bool Enabled;

        private static readonly object Gate = new();
        private static readonly List<double> Gaps = new();
        private static int packets, idlePackets, clamped;
        private static double starvedMs, lastArrival = -1, lastOffset = double.NaN, stepMax, offset, delay;
        private static System.Threading.Timer? timer;
        private static string? path;

        public static string LogPath =>
            path ??= Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "AirMouseHost", "motion-log.csv");

        public static void Start()
        {
            lock (Gate)
            {
                if (Enabled) return;
                Directory.CreateDirectory(Path.GetDirectoryName(LogPath)!);
                File.WriteAllText(LogPath, "time,packets,idlePackets,gapP50,gapP95,gapMax,clamped,starvedMs,delayMs,offsetMs,offsetStepMax\n");
                Enabled = true;
                timer = new System.Threading.Timer(_ => Flush(), null, 1000, 1000);
            }
        }

        public static void Stop()
        {
            lock (Gate)
            {
                Enabled = false;
                timer?.Dispose();
                timer = null;
            }
        }

        public static void OnPacket(double nowMs, bool idle, double offsetMs, double delayMs)
        {
            if (!Enabled) return;
            lock (Gate)
            {
                if (idle) { idlePackets++; }
                else
                {
                    packets++;
                    if (lastArrival >= 0 && nowMs - lastArrival < 1000) Gaps.Add(nowMs - lastArrival);
                    lastArrival = nowMs;
                }
                if (!double.IsNaN(lastOffset)) stepMax = Math.Max(stepMax, Math.Abs(offsetMs - lastOffset));
                lastOffset = offsetMs;
                offset = offsetMs;
                delay = delayMs;
            }
        }

        public static void Clamped() { if (Enabled) lock (Gate) clamped++; }
        public static void Starved(double ms) { if (Enabled) lock (Gate) starvedMs += ms; }

        private static void Flush()
        {
            string line;
            lock (Gate)
            {
                if (!Enabled) return;
                Gaps.Sort();
                double P(double q) => Gaps.Count == 0 ? 0 : Gaps[Math.Min(Gaps.Count - 1, (int)(q * Gaps.Count))];
                line = string.Join(",",
                    DateTime.Now.ToString("HH:mm:ss"), packets, idlePackets,
                    P(0.5).ToString("F1"), P(0.95).ToString("F1"), (Gaps.Count == 0 ? 0 : Gaps[^1]).ToString("F1"),
                    clamped, starvedMs.ToString("F0"), delay.ToString("F1"), offset.ToString("F1"), stepMax.ToString("F1"));
                Gaps.Clear();
                packets = idlePackets = clamped = 0;
                starvedMs = 0;
                stepMax = 0;
            }
            try { File.AppendAllText(LogPath, line + "\n", Encoding.UTF8); } catch { }
        }
    }
}
