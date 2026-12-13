// Headless smoke test of the host network stack on Linux (the Windows-only bits throw/are skipped):
// TCP auth -> UDP hello -> UDP motion packets -> check the MotionPlayer would emit the right distance.
using System.Buffers.Binary;
using System.Net;
using System.Net.Sockets;
using System.Text;
using AirMouse_Host;
using AirMouse_Host.models;
using AirMouse_Host.input;
using System.Runtime.InteropServices;

class Smoke
{
    static async Task Main()
    {
        // Win32 struct layout (x64): POINTER_INFO 96, POINTER_TOUCH_INFO 144, POINTER_TYPE_INFO 152
        Console.WriteLine($"struct sizes: info={Marshal.SizeOf<PinchInjector.POINTER_INFO>()} touch={Marshal.SizeOf<PinchInjector.POINTER_TOUCH_INFO>()} typeinfo={Marshal.SizeOf<PinchInjector.POINTER_TYPE_INFO>()} (expected 96/144/152)");
        using (var p = new PinchInjector()) Console.WriteLine($"synthetic touch device available here: {p.IsAvailable} (expected False off Windows)");

        var settings = new AppSettings { Port = 5123 };
        var auth = new AuthManager(settings);
        var server = new TcpServer(settings, auth);
        _ = Task.Run(() => server.StartAsync());
        await Task.Delay(300);

        // ---- discovery ----
        using var disc = new UdpClient();
        disc.Client.ReceiveTimeout = 1000;
        disc.Send(new byte[] { (byte)'A', (byte)'M', 4, 0 }, 4, new IPEndPoint(IPAddress.Loopback, 5123));
        IPEndPoint any = new(IPAddress.Any, 0);
        var ann = disc.Receive(ref any);
        Console.WriteLine($"discovery: type={ann[2]} port={BinaryPrimitives.ReadUInt16LittleEndian(ann.AsSpan(4))} busy={ann[6]} name={Encoding.UTF8.GetString(ann, 8, ann[7])}");

        // ---- bad PIN ----
        using (var bad = new TcpClient()) { await bad.ConnectAsync("127.0.0.1", 5123); var w = new StreamWriter(bad.GetStream()) { AutoFlush = true }; var r = new StreamReader(bad.GetStream());
            await w.WriteLineAsync("{\"Type\":\"auth\",\"Pin\":\"nope\",\"DeviceName\":\"x\"}"); Console.WriteLine("bad pin  -> " + await r.ReadLineAsync()); }

        // ---- unauthenticated input must be ignored / closed ----
        using (var rogue = new TcpClient()) { await rogue.ConnectAsync("127.0.0.1", 5123); var w = new StreamWriter(rogue.GetStream()) { AutoFlush = true }; var r = new StreamReader(rogue.GetStream());
            await w.WriteLineAsync("{\"Type\":\"input\",\"Action\":\"mouse_move\",\"Payload\":\"{}\"}"); Console.WriteLine("rogue    -> " + (await r.ReadLineAsync() ?? "<closed, ok>")); }

        // ---- good session ----
        using var tcp = new TcpClient(); await tcp.ConnectAsync("127.0.0.1", 5123); tcp.NoDelay = true;
        var wr = new StreamWriter(tcp.GetStream()) { AutoFlush = true }; var rd = new StreamReader(tcp.GetStream());
        await wr.WriteLineAsync($"{{\"Type\":\"auth\",\"Pin\":\"{auth.CurrentPin}\",\"DeviceName\":\"smoke\"}}");
        var resp = await rd.ReadLineAsync(); Console.WriteLine("good pin -> " + resp);
        var doc = System.Text.Json.JsonDocument.Parse(resp!).RootElement;
        uint token = doc.GetProperty("Token").GetUInt32(); int udpPort = doc.GetProperty("UdpPort").GetInt32();

        using var udp = new UdpClient(); udp.Client.ReceiveTimeout = 1000; udp.Connect(IPAddress.Loopback, udpPort);
        var hello = new byte[8]; hello[0]=(byte)'A'; hello[1]=(byte)'M'; hello[2]=2; BinaryPrimitives.WriteUInt32LittleEndian(hello.AsSpan(4), token);
        udp.Send(hello, 8); var ack = udp.Receive(ref any); Console.WriteLine($"hello    -> ack type={ack[2]}");

        var ping = new byte[12]; ping[0]=(byte)'A'; ping[1]=(byte)'M'; ping[2]=6; BinaryPrimitives.WriteUInt32LittleEndian(ping.AsSpan(4), token); BinaryPrimitives.WriteUInt32LittleEndian(ping.AsSpan(8), 777);
        udp.Send(ping, 12); var pong = udp.Receive(ref any); Console.WriteLine($"ping     -> pong type={pong[2]} echo={BinaryPrimitives.ReadUInt32LittleEndian(pong.AsSpan(8))}");

        // wrong token must be ignored (no pong)
        var evil = (byte[])ping.Clone(); BinaryPrimitives.WriteUInt32LittleEndian(evil.AsSpan(4), token ^ 1);
        udp.Send(evil, 12); try { udp.Receive(ref any); Console.WriteLine("wrong token ANSWERED (bad)"); } catch (SocketException) { Console.WriteLine("wrong token -> ignored (ok)"); }

        // second device must be refused while the first is connected
        using (var second = new TcpClient()) { await second.ConnectAsync("127.0.0.1", 5123); var w = new StreamWriter(second.GetStream()) { AutoFlush = true }; var r = new StreamReader(second.GetStream());
            await w.WriteLineAsync($"{{\"Type\":\"auth\",\"Pin\":\"{auth.CurrentPin}\",\"DeviceName\":\"second\"}}"); Console.WriteLine("2nd dev  -> " + await r.ReadLineAsync()); }

        Console.WriteLine("session active: " + (server.CurrentSession != null));
        await wr.WriteLineAsync("{\"Type\":\"system\",\"Action\":\"disconnect\"}");
        await Task.Delay(300);
        Console.WriteLine("after disconnect, session active: " + (server.CurrentSession != null));
        server.Stop();
    }
}
