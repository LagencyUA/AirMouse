import com.lagency.airmouse.util.KeyComboPolicy as K
fun main() {
    var bad = 0
    fun check(name: String, ok: Boolean) { if (!ok) { bad++; println("FAIL $name") } }
    check("short RCTRL", K.short("RCTRL") == "RCtrl"); check("short LWIN", K.short("LWIN") == "LWin"); check("short ESC", K.short("ESC") == "Esc")
    check("short A", K.short("a") == "A"); check("short F5", K.short("F5") == "F5"); check("short RALT", K.short("RALT") == "RAlt"); check("short LEFT", K.short("LEFT") == "Left")
    val keys = listOf("RCTRL", "RSHIFT")
    check("states", K.MODIFIERS.map { K.modifierState(keys, it) } == listOf(3, 3, 0, 0))
    check("names", K.modifierName("CTRL", 3) == "RCTRL" && K.modifierName("WIN", 2) == "LWIN" && K.modifierName("ALT", 1) == "ALT" && K.modifierName("ALT", 0) == null)
    check("modifier-only allowed", K.isAllowed(keys))
    check("3 modifiers + key allowed", K.isAllowed(listOf("LCTRL", "RSHIFT", "LALT", "T")))
    check("altgr+del blocked", !K.isAllowed(listOf("RCTRL", "RALT", "DELETE")))
    check("isModifier", K.isModifier("RWIN") && K.isModifier("lctrl") && !K.isModifier("A"))
    check("CONTROL alias", K.modifierState(listOf("CONTROL", "C"), "CTRL") == 1)
    println(if (bad == 0) "Kotlin helpers: all ok" else "$bad failures")
}
