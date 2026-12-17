using AirMouse_Host.input;
var cases = new (string keys, bool ok)[] {
 ("CTRL,C", true), ("CTRL,SHIFT,ESC", true), ("ALT,TAB", true), ("WIN,D", true), ("CTRL,SHIFT,ALT,T", true),
 ("CTRL,ALT,DELETE", false), ("LCTRL,RALT,DEL", false), ("ALT,F4", false), ("ALT,F4,SHIFT", false), ("WIN,L", false), ("LWIN,l", false),
 ("WIN,R", false), ("CTRL,SHIFT,WIN,B", false), ("CTRL,WIN,F4", false), ("CTRL,CTRL,C", false), ("CTRL,SHIFT,ALT,WIN,C", false), ("", false), ("CTRL,,C", false)};
int bad = 0;
foreach (var (k, ok) in cases) { var r = KeyComboPolicy.Check(k.Length == 0 ? new string[0] : k.Split(',')); bool got = r == null; if (got != ok) { bad++; Console.WriteLine($"MISMATCH {k}: got {r}"); } }
Console.WriteLine($"C#: {cases.Length - bad}/{cases.Length} ok");
