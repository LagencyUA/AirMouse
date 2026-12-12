package com.lagency.airmouse.util

import com.google.gson.Gson

/** One shared Gson instance (building a Gson is expensive and the old code created one per class). */
object Json {
    val gson: Gson = Gson()
}
