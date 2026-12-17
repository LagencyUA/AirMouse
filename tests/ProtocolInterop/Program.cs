using System.Net; using System.Net.Sockets; using System.Text; using System.Text.Json;
using AirMouse_Host.net;
const string Pin = "Ab3xYz";
int connections = int.Parse(args[0]);
var l = new TcpListener(IPAddress.Loopback, 5599); l.Start(); Console.WriteLine("ready");
for (int i = 0; i < connections; i++) {
  using var c = l.AcceptTcpClient(); var st = c.GetStream();
  var rd = new StreamReader(st, new UTF8Encoding(false));
  void Send(string s) { var b = Encoding.UTF8.GetBytes(s + "\n"); st.Write(b, 0, b.Length); }
  var hello = JsonDocument.Parse(rd.ReadLine()!).RootElement;
  var cpub = Convert.FromBase64String(hello.GetProperty("ClientPub").GetString()!);
  var cn = Convert.FromBase64String(hello.GetProperty("ClientNonce").GetString()!);
  var dev = hello.GetProperty("DeviceName").GetString()!;
  using var hs = new HostHandshake();
  Send(JsonSerializer.Serialize(new { Type = "auth_challenge", ServerPub = Convert.ToBase64String(hs.ServerPublicKey), ServerNonce = Convert.ToBase64String(hs.ServerNonce) }));
  var proof = Convert.FromBase64String(JsonDocument.Parse(rd.ReadLine()!).RootElement.GetProperty("Proof").GetString()!);
  var ch = hs.Complete(Pin, cpub, cn, dev, proof);
  if (ch == null) { Send("{\"Type\":\"auth_response\",\"Success\":false,\"Message\":\"invalid pin\"}"); Console.WriteLine($"conn {i}: rejected"); continue; }
  Send(ch.Encrypt("{\"Type\":\"auth_response\",\"Success\":true,\"Token\":123}"));
  for (int k = 0; k < 3; k++) { var plain = ch.Decrypt(rd.ReadLine()!); Console.WriteLine($"conn {i}: host got: {plain}"); Send(ch.Encrypt("ECHO:" + plain)); }
  Console.WriteLine($"conn {i}: ok");
}
