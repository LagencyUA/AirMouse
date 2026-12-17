import com.lagency.airmouse.util.KeyComboPolicy
fun main() {
    val cases = listOf("CTRL,C" to true, "CTRL,SHIFT,ESC" to true, "ALT,TAB" to true, "WIN,D" to true, "CTRL,SHIFT,ALT,T" to true,
        "CTRL,ALT,DELETE" to false, "LCTRL,RALT,DEL" to false, "ALT,F4" to false, "ALT,F4,SHIFT" to false, "WIN,L" to false, "LWIN,l" to false,
        "WIN,R" to false, "CTRL,SHIFT,WIN,B" to false, "CTRL,WIN,F4" to false, "CTRL,CTRL,C" to false, "CTRL,SHIFT,ALT,WIN,C" to false, "" to false, "CTRL,,C" to false)
    var bad = 0
    for ((k, ok) in cases) { val r = KeyComboPolicy.check(if (k.isEmpty()) emptyList() else k.split(",")); if ((r == null) != ok) { bad++; println("MISMATCH $k: $r") } }
    println("Kotlin: ${cases.size - bad}/${cases.size} ok")
}
