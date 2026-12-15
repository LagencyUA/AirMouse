package com.lagency.airmouse.data

import android.content.Context
import android.content.SharedPreferences

class SettingsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var serverIp: String?
        get() = prefs.getString(KEY_SERVER_IP, null)
        set(value) = prefs.edit().putString(KEY_SERVER_IP, value).apply()

    var serverPort: Int
        get() = prefs.getInt(KEY_SERVER_PORT, 5000)
        set(value) = prefs.edit().putInt(KEY_SERVER_PORT, value).apply()

    var trustedToken: String?
        get() = prefs.getString(KEY_TRUSTED_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_TRUSTED_TOKEN, value).apply()

    var lastDevice: String?
        get() = prefs.getString(KEY_LAST_DEVICE, null)
        set(value) = prefs.edit().putString(KEY_LAST_DEVICE, value).apply()

    var selectedLayout: String?
        get() = prefs.getString(KEY_SELECTED_LAYOUT, "default")
        set(value) = prefs.edit().putString(KEY_SELECTED_LAYOUT, value).apply()

    // ---- appearance ----

    /** 0 = follow system, 1 = light, 2 = dark */
    var themeMode: Int
        get() = prefs.getInt(KEY_THEME_MODE, 0)
        set(value) = prefs.edit().putInt(KEY_THEME_MODE, value).apply()

    var accent: String
        get() = prefs.getString(KEY_ACCENT, "Violet") ?: "Violet"
        set(value) = prefs.edit().putString(KEY_ACCENT, value).apply()

    /** Pure black surfaces in dark mode. */
    var amoled: Boolean
        get() = prefs.getBoolean(KEY_AMOLED, false)
        set(value) = prefs.edit().putBoolean(KEY_AMOLED, value).apply()

    // ---- behaviour ----

    var haptics: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTICS, value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ON, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_ON, value).apply()

    var immersive: Boolean
        get() = prefs.getBoolean(KEY_IMMERSIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_IMMERSIVE, value).apply()

    var showLatency: Boolean
        get() = prefs.getBoolean(KEY_SHOW_LATENCY, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_LATENCY, value).apply()

    /** true: content follows the fingers (previous behaviour). */
    var naturalScroll: Boolean
        get() = prefs.getBoolean(KEY_NATURAL_SCROLL, true)
        set(value) = prefs.edit().putBoolean(KEY_NATURAL_SCROLL, value).apply()

    /** Pointer acceleration: 0 off, 1 low, 2 medium, 3 high. */
    var acceleration: Int
        get() = prefs.getInt(KEY_ACCEL, 0)
        set(value) = prefs.edit().putInt(KEY_ACCEL, value).apply()

    /** Foreground service + notification that keeps the connection alive while the screen is off. */
    var keepConnectionAlive: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ALIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_ALIVE, value).apply()

    /** The notification permission prompt is shown once, not on every connect. */
    var notificationPermissionAsked: Boolean
        get() = prefs.getBoolean(KEY_NOTIF_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIF_ASKED, value).apply()

    /** The first-connection gesture tips were completed. */
    var tipsSeen: Boolean
        get() = prefs.getBoolean(KEY_TIPS_SEEN, false)
        set(value) = prefs.edit().putBoolean(KEY_TIPS_SEEN, value).apply()

    /** Space between widgets in dp (0..8). */
    var widgetGap: Int
        get() = prefs.getInt(KEY_WIDGET_GAP, 3)
        set(value) = prefs.edit().putInt(KEY_WIDGET_GAP, value.coerceIn(0, 8)).apply()

    /** Two/three finger swipe switches layouts. */
    var swipeLayouts: Boolean
        get() = prefs.getBoolean(KEY_SWIPE_LAYOUTS, true)
        set(value) = prefs.edit().putBoolean(KEY_SWIPE_LAYOUTS, value).apply()

    /** Let the gyro pointer keep running while the app is in the background / the screen is off. Off by default. */
    var gyroInBackground: Boolean
        get() = prefs.getBoolean(KEY_GYRO_BACKGROUND, false)
        set(value) = prefs.edit().putBoolean(KEY_GYRO_BACKGROUND, value).apply()

    /** Bumped whenever the look changes so open screens know to recreate themselves. */
    var themeVersion: Int
        get() = prefs.getInt(KEY_THEME_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_THEME_VERSION, value).apply()

    companion object {
        private const val PREFS_NAME = "airmouse_settings"
        private const val KEY_SERVER_IP = "server_ip"
        private const val KEY_SERVER_PORT = "server_port"
        private const val KEY_TRUSTED_TOKEN = "trusted_token"
        private const val KEY_LAST_DEVICE = "last_device"
        private const val KEY_SELECTED_LAYOUT = "selected_layout"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT = "accent"
        private const val KEY_AMOLED = "amoled"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_KEEP_ON = "keep_screen_on"
        private const val KEY_IMMERSIVE = "immersive"
        private const val KEY_SHOW_LATENCY = "show_latency"
        private const val KEY_NATURAL_SCROLL = "natural_scroll"
        private const val KEY_ACCEL = "acceleration"
        private const val KEY_THEME_VERSION = "theme_version"
        private const val KEY_WIDGET_GAP = "widget_gap"
        private const val KEY_KEEP_ALIVE = "keep_alive"
        private const val KEY_NOTIF_ASKED = "notification_permission_asked"
        private const val KEY_TIPS_SEEN = "tips_seen"
        private const val KEY_SWIPE_LAYOUTS = "swipe_layouts"
        private const val KEY_GYRO_BACKGROUND = "gyro_background"
    }
}
