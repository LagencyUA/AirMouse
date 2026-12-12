using AirMouse_Host.input;

// Deterministic simulation of the whole path:
//   finger (touch samples) -> client -> Wi-Fi (jitter) -> host smoothing -> SendInput times
// and a comparison of the OLD pipeline (8 ms poll + TCP + EMA + 15.6 ms timer) with the NEW one.

record Emit(double T, int Dx);
record Sample(double T, double X);

class Sink : IMotionSink
{
    public double Now;
    public List<Emit> Log = new();
    public void Emit(int dx, int dy, int wheel, int hwheel) { if (dx != 0) Log.Add(new Emit(Now, dx)); }
}

static class Sim
{
    // ---- finger model: ease-in, constant velocity, ease-out (1-D, px) ----
    public static Func<double, double> Finger(double velocity, double rampMs, double holdMs)
    {
        double r = rampMs / 1000.0, h = holdMs / 1000.0;
        return t =>
        {
            double s = t / 1000.0;
            if (s <= 0) return 0;
            double rampDist = 0.5 * velocity * r;
            if (s < r) return velocity * s * s / (2 * r);
            if (s < r + h) return rampDist + velocity * (s - r);
            if (s < 2 * r + h) { double u = s - r - h; return rampDist + velocity * h + velocity * u - velocity * u * u / (2 * r); }
            return velocity * (r + h);
        };
    }

    // ---- Wi-Fi model: base + jitter + occasional spikes ----
    public static bool Bad = true;
    static double NetDelay(Random rnd)
    {
        double p = rnd.NextDouble();
        if (!Bad) return 2 + rnd.NextDouble() * 3;           // clean Wi-Fi: 2-5 ms
        if (p < 0.70) return 2 + rnd.NextDouble() * 2;      // 2-4 ms
        if (p < 0.95) return 4 + rnd.NextDouble() * 6;      // 4-10 ms
        return 12 + rnd.NextDouble() * 25;                  // 12-37 ms spike
    }

    // ---------------- OLD pipeline ----------------
    public static List<Emit> RunOld(Func<double, double> finger, double durMs, int seed, double touchHz, bool tcpHol)
    {
        var rnd = new Random(seed);
        var touch = new List<Sample>();
        double step = 1000.0 / touchHz;
        for (double t = 0; t <= durMs; t += step)
            touch.Add(new Sample(t, finger(t)));

        // client: pendingDX; Handler.postDelayed(8 ms) with main-thread jitter (+0..4 ms)
        var packets = new List<(double arrive, int dx)>();
        double pending = 0, lastX = 0; int ti = 0;
        double nextPoll = 8;
        double lastArrive = 0;
        for (double now = 0; now <= durMs + 200; now += 0.25)
        {
            while (ti < touch.Count && touch[ti].T <= now) { pending += touch[ti].X - lastX; lastX = touch[ti].X; ti++; }
            if (now >= nextPoll)
            {
                int d = (int)pending; // truncation like Kotlin toInt()
                if (d != 0)
                {
                    pending -= d;
                    double arr = now + NetDelay(rnd);
                    if (tcpHol) arr = Math.Max(arr, lastArrive + 0.05); // in-order TCP (head-of-line blocking)
                    lastArrive = arr;
                    packets.Add((arr, d));
                }
                nextPoll = now + 8 + rnd.NextDouble() * 4;
            }
        }
        packets.Sort((a, b) => a.arrive.CompareTo(b.arrive));

        // host: EMA in Move(); 15.625 ms timer tick; alpha=0.5 exponential catch-up
        var log = new List<Emit>();
        double smooth = 0, target = 0, remained = 0; int pi = 0;
        for (double tick = 15.625; tick <= durMs + 400; tick += 15.625)
        {
            while (pi < packets.Count && packets[pi].arrive <= tick)
            {
                double dx = packets[pi].dx;
                double speed = Math.Abs(dx);
                double alpha = speed < 3 ? 0.22 : speed < 10 ? 0.38 : speed < 25 ? 0.54 : 0.70;
                smooth = alpha * dx + (1 - alpha) * smooth;
                target += smooth;
                pi++;
            }
            double move = target * 0.5;
            target -= move;
            double total = move + remained;
            int f = (int)Math.Round(total);
            remained = total - f;
            if (f != 0) log.Add(new Emit(tick, f));
        }
        return log;
    }

    // ---------------- NEW pipeline ----------------
    public static List<Emit> RunNew(Func<double, double> finger, double durMs, int seed, double touchHz, SmoothingProfile prof, out double finalDelay)
    {
        var rnd = new Random(seed);
        double clientClockOffset = 987654.321; // unsynchronised device clocks
        var touch = new List<Sample>();
        double step = 1000.0 / touchHz;
        for (double t = 0; t <= durMs; t += step)
            touch.Add(new Sample(t, finger(t)));

        // every touch sample is sent immediately as a UDP packet (no head-of-line blocking)
        var packets = new List<(double arrive, uint seq, int t32, int x)>();
        uint seq = 0;
        foreach (var s in touch)
        {
            double sendAt = s.T + rnd.NextDouble() * 1.0; // UI-thread dispatch latency
            double arr = sendAt + NetDelay(rnd);
            if (Bad && rnd.NextDouble() < 0.01) continue;  // 1 % loss on the bad link
            packets.Add((arr, seq, (int)Math.Round(s.T + clientClockOffset), (int)Math.Round(s.X * 256)));
            seq++;
        }
        packets.Sort((a, b) => a.arrive.CompareTo(b.arrive)); // reordering is possible

        var sink = new Sink();
        var player = new MotionPlayer(sink, prof);
        var ingress = new MotionIngress(player);
        ingress.Reset();
        int pi = 0;
        for (double tick = 1; tick <= durMs + 400; tick += 1.0 + rnd.NextDouble() * 0.15)
        {
            while (pi < packets.Count && packets[pi].arrive <= tick)
            {
                var p = packets[pi++];
                ingress.OnPacket(p.seq, p.t32, p.x, 0, 0, 0, p.arrive);
            }
            sink.Now = tick;
            player.Tick(tick);
        }
        finalDelay = player.CurrentDelayMs;
        return sink.Log;
    }

    // ---------------- metrics ----------------
    static double PosAt(List<Emit> log, double t)
    {
        // cursor position (integer pixels) at time t
        double p = 0;
        foreach (var e in log) { if (e.T > t) break; p += e.Dx; }
        return p;
    }

    public static (double cv, double worst, double lagMs, double endErr) Measure(List<Emit> log, Func<double, double> finger, double startMs, double endMs, double fps, double fingerEnd)
    {
        // per-frame displacement over the constant-velocity window
        double frame = 1000.0 / fps;
        var disp = new List<double>();
        // prefix sums for speed
        var times = log.Select(e => e.T).ToArray();
        var cum = new double[log.Count + 1];
        for (int i = 0; i < log.Count; i++) cum[i + 1] = cum[i] + log[i].Dx;
        double At(double t) { int lo = 0, hi = times.Length; while (lo < hi) { int m = (lo + hi) / 2; if (times[m] <= t) lo = m + 1; else hi = m; } return cum[lo]; }

        for (double t = startMs; t + frame <= endMs; t += frame) disp.Add(At(t + frame) - At(t));
        double mean = disp.Average();
        double sd = Math.Sqrt(disp.Select(d => (d - mean) * (d - mean)).Average());
        double worst = disp.Max(d => Math.Abs(d - mean));

        // lag: shift of ideal finger curve that best matches the cursor over the window
        double bestLag = 0, bestErr = double.MaxValue;
        for (double lag = 0; lag <= 120; lag += 0.5)
        {
            double err = 0; int n = 0;
            for (double t = startMs; t <= endMs; t += frame / 2)
            { double d = At(t) - finger(t - lag); err += d * d; n++; }
            err = err / n;
            if (err < bestErr) { bestErr = err; bestLag = lag; }
        }
        double endErr = At(1e9) - fingerEnd;
        return (sd / Math.Abs(mean), worst, bestLag, endErr);
    }
}

class Program
{
    static void Main()
    {
        var scenarios = new (string name, double v, double hz, double fps)[]
        {
            ("fast swipe 1500 px/s, touch 120 Hz, 60 Hz display", 1500, 120, 60),
            ("medium 600 px/s, touch 120 Hz, 60 Hz display", 600, 120, 60),
            ("slow precise 150 px/s, touch 120 Hz, 60 Hz display", 150, 120, 60),
            ("medium 600 px/s, touch 60 Hz, 144 Hz display", 600, 60, 144),
            ("medium 600 px/s, touch 240 Hz, 144 Hz display", 600, 240, 144),
        };

        int runs = 30;
        Console.WriteLine("Per-frame cursor displacement while the finger moves at constant speed.");
        Console.WriteLine("  CV    = std-dev / mean of per-frame displacement (lower = smoother)");
        Console.WriteLine("  worst = largest single-frame deviation from the mean, in px");
        Console.WriteLine("  lag   = best-fit delay of cursor vs finger, ms");
        Console.WriteLine("  loss  = cursor distance lost at the end of the stroke, px (0 = exact)");
        Console.WriteLine($"  (mean of {runs} randomised runs, Wi-Fi model: 70% 2-4 ms, 25% 4-10 ms, 5% 12-37 ms spikes)\n");

        foreach (bool bad in new[] { false, true })
        {
        Sim.Bad = bad;
        Console.WriteLine(bad ? "################ BAD Wi-Fi (spikes 12-37 ms, 1% loss) ################" : "################ CLEAN Wi-Fi (2-5 ms) ################");
        foreach (var sc in scenarios)
        {
            double ramp = 150, hold = 700;
            var finger = Sim.Finger(sc.v, ramp, hold);
            double dur = 2 * ramp + hold;
            double fingerEnd = finger(dur + 1);
            double w0 = ramp + 120, w1 = ramp + hold - 60;

            Console.WriteLine(sc.name);
            Console.WriteLine($"  {"pipeline",-30}{"CV",8}{"worst px",10}{"lag ms",9}{"loss px",9}");

            void Row(string label, Func<int, List<Emit>> run)
            {
                double cv = 0, worst = 0, lag = 0, loss = 0;
                for (int s = 1; s <= runs; s++)
                {
                    var m = Sim.Measure(run(s), finger, w0, w1, sc.fps, fingerEnd);
                    cv += m.cv; worst += m.worst; lag += m.lagMs; loss += Math.Abs(m.endErr);
                }
                Console.WriteLine($"  {label,-30}{cv / runs,8:F3}{worst / runs,10:F1}{lag / runs,9:F1}{loss / runs,9:F1}");
            }

            Row("OLD (TCP+8ms poll+EMA)", s => Sim.RunOld(finger, dur, s, sc.hz, true));
            Row("NEW low latency", s => Sim.RunNew(finger, dur, s, sc.hz, SmoothingProfile.LowLatency, out _));
            Row("NEW balanced", s => Sim.RunNew(finger, dur, s, sc.hz, SmoothingProfile.Balanced, out _));
            Row("NEW smoothest", s => Sim.RunNew(finger, dur, s, sc.hz, SmoothingProfile.Smooth, out _));
            Console.WriteLine();
        }
        }
    }
}
