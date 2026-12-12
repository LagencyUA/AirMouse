package com.lagency.airmouse

import android.app.Application
import com.lagency.airmouse.ui.ThemeManager

class AirMouseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeManager.applyNightMode(this)
    }
}
