package com.lagency.airmouse.util

object Versions {
    /** Oldest host that supports everything the client offers (horizontal scroll, pinch zoom). */
    const val MIN_HOST_VERSION = "1.2.0"

    /** Compares "major.minor.patch" strings; missing or malformed parts count as 0. */
    fun compare(a: String?, b: String?): Int {
        val pa = parse(a)
        val pb = parse(b)
        for (i in 0 until 3) {
            if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        }
        return 0
    }

    fun isHostOutdated(hostVersion: String?): Boolean = compare(hostVersion, MIN_HOST_VERSION) < 0

    private fun parse(v: String?): IntArray {
        val parts = (v ?: "").split('.')
        return IntArray(3) { i -> parts.getOrNull(i)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0 }
    }
}
