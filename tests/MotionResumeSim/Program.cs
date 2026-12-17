using AirMouse_Host.input;

// Strokes separated by idle gaps: what does the pointer do in the first moments of a stroke?
//   dotnet run -- Balanced              the radios fall asleep during the gap (first packets are held for up to 100 ms)
//   dotnet run -- Balanced keepalive    the phone sends "still here" samples during the gap, the radios stay awake
// Prints the worst deviation (px) of the emitted path from a constant-lag ideal per time window after a stroke starts.

// Simulated client: touchpad stroke at 1 px/ms, samples every 8 ms. Idle 4.5 s, stroke 3 s, repeat.
// Network: 3 ms + 0..2 ms jitter. After an idle gap the Wi-Fi radio sleeps: packets that are sent in the first
// 120 ms after the stroke starts are held until the next 100 ms "beacon" and delivered together.
class Sink : IMotionSink { public long X; public void Emit(int dx, int dy, int w, int h) { X += dx; } }

class Pkt { public double Arrive; public uint Seq; public int ClientMs; public int X; }

static class P
{
    static void Main(string[] args)
    {
        var profile = args.Length > 0 ? SmoothingProfile.FromKey(args[0]) : SmoothingProfile.Balanced;
        var rnd = new Random(7);
        var packets = new List<Pkt>();
        var strokes = new List<(double start, double end)>();
        double t = 1000; uint seq = 0;
        bool keepAlive = args.Length > 1 && args[1] == "keepalive";
        for (int s = 0; s < 6; s++)
        {
            double start = t, end = t + 3000; strokes.Add((start, end));
            if (keepAlive && s > 0)
                for (double c = start - 4500 + 40; c < start; c += 40) // "still here" samples during the idle gap
                    packets.Add(new Pkt { Arrive = c + 3 + rnd.NextDouble() * 2, Seq = ++seq, ClientMs = (int)c, X = (int)((2992 + (s - 1) * 3000) * 256) });
            for (double c = start; c < end; c += 8)
            {
                double arrive = c + 3 + rnd.NextDouble() * 2;
                if (!keepAlive && c - start < 120) arrive = Math.Ceiling((c + 3) / 100.0) * 100.0 + 100.0 * (s % 2 == 0 ? 0 : 0) + rnd.NextDouble();
                packets.Add(new Pkt { Arrive = arrive, Seq = ++seq, ClientMs = (int)c, X = (int)((c - start + s * 3000) * 256) });
            }
            t = end + 4500;
        }
        packets.Sort((a, b) => a.Arrive.CompareTo(b.Arrive));

        var sink = new Sink();
        var player = new MotionPlayer(sink, profile);
        var ingress = new MotionIngress(player);
        int pi = 0;
        var pos = new List<(double t, double x)>();
        double endT = strokes[^1].end + 500;
        for (double now = 0; now < endT; now += 1.0)
        {
            while (pi < packets.Count && packets[pi].Arrive <= now) { var p = packets[pi++]; ingress.OnPacket(p.Seq, p.ClientMs, p.X, 0, 0, 0, p.Arrive); }
            player.Tick(now);
            pos.Add((now, sink.X));
        }

        // smoothness: during each stroke, compare the emitted path with the ideal line (1 px/ms) delayed by a constant lag
        Console.WriteLine($"profile {profile.Key}");
        Console.WriteLine("worst |error| in px (the path vs a constant-lag ideal) per time window after the stroke starts");
        Console.WriteLine("stroke |   0-150ms | 150-400ms | 400-1000ms | 1-2 s | 2-3 s");
        for (int s = 0; s < strokes.Count; s++)
        {
            var (a, b) = strokes[s];
            // x emitted relative to start of stroke
            var seg = pos.Where(q => q.t >= a && q.t <= b).ToList();
            if (seg.Count == 0) continue;
            double x0 = seg[0].x;
            // lag fitted on the steady part (last second)
            double bestLag = 0, bestErr = 1e18;
            for (double lag = 0; lag < 150; lag += 0.5)
            {
                double e = 0; int n = 0;
                foreach (var q in seg.Where(q => q.t > b - 1000)) { double ideal = (q.t - a - lag); e += Math.Abs((q.x - x0) - ideal); n++; }
                e /= Math.Max(n, 1); if (e < bestErr) { bestErr = e; bestLag = lag; }
            }
            double W(double from, double to) => seg.Where(q => q.t >= a + from && q.t < a + to).Select(q => Math.Abs((q.x - x0) - (q.t - a - bestLag))).DefaultIfEmpty(0).Max();
            Console.WriteLine($"{s,6} | {W(0, 150),9:F1} | {W(150, 400),9:F1} | {W(400, 1000),10:F1} | {W(1000, 2000),5:F1} | {W(2000, 3000),5:F1}");
        }
    }
}
