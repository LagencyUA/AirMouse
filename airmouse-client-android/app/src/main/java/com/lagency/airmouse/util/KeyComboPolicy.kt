package com.lagency.airmouse.util

/**
 * Which key combinations a button may send. The host enforces the same rules (KeyComboPolicy.cs); the editor uses
 * them to warn before saving. Keep both files in sync.
 *
 *  - at most [MAX_KEYS] keys, no key twice
 *  - a combination that CONTAINS a blocked one is blocked too (Ctrl+Alt+Shift+Del is still Ctrl+Alt+Del)
 */
object KeyComboPolicy {
    const val MAX_KEYS = 4

    /** Modifiers a combination widget offers (at most [MAX_KEYS] - 1 of them, one key is the main key). */
    val MODIFIERS = listOf("CTRL", "SHIFT", "ALT", "WIN")

    /** Combinations that close, lock, restart or otherwise take the PC away from its user. */
    private val blocked = listOf(
        listOf("CTRL", "ALT", "DELETE"),        // security screen / sign out / shutdown menu
        listOf("ALT", "F4"),                    // closes the window, on the desktop opens the shutdown dialog
        listOf("WIN", "L"),                     // locks the PC; nobody is there to unlock it
        listOf("WIN", "R"),                     // Run dialog: starts any program
        listOf("CTRL", "SHIFT", "WIN", "B"),    // restarts the graphics driver (black screen)
        listOf("CTRL", "WIN", "F4")             // closes the virtual desktop with all its windows
    )

    /** null = allowed, otherwise the reason (for the log; the editor shows its own text). */
    fun check(keys: List<String>?): String? {
        if (keys.isNullOrEmpty()) return "empty"
        if (keys.size > MAX_KEYS) return "too many keys"
        val set = HashSet<String>()
        for (k in keys) {
            val c = canonical(k)
            if (c.isEmpty()) return "empty key"
            if (!set.add(c)) return "key used twice"
        }
        for (combo in blocked) if (set.containsAll(combo)) return "blocked: " + combo.joinToString("+")
        return null
    }

    fun isAllowed(keys: List<String>?) = check(keys) == null

    private fun canonical(key: String?): String = when (val k = (key ?: "").trim().uppercase()) {
        "CONTROL", "LCTRL", "RCTRL" -> "CTRL"
        "LSHIFT", "RSHIFT" -> "SHIFT"
        "LALT", "RALT" -> "ALT"
        "LWIN", "RWIN" -> "WIN"
        "DEL" -> "DELETE"
        "ESCAPE" -> "ESC"
        else -> k
    }
}
