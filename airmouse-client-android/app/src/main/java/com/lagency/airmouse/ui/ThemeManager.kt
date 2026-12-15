package com.lagency.airmouse.ui

import android.animation.AnimatorInflater
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.content.res.ColorStateList
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.color.MaterialColors
import com.lagency.airmouse.R
import com.lagency.airmouse.data.SettingsManager

/** Accent colours. [seed] is only used for the swatch in settings; the real palettes live in the accents.xml files in res/values and res/values-night. */
enum class Accent(val key: String, val titleRes: Int, val seed: Int, val overlay: Int) {
    VIOLET("Violet", R.string.accent_violet, 0xFF6750A4.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Violet),
    INDIGO("Indigo", R.string.accent_indigo, 0xFF3F51B5.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Indigo),
    BLUE("Blue", R.string.accent_blue, 0xFF1A73E8.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Blue),
    CYAN("Cyan", R.string.accent_cyan, 0xFF00839F.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Cyan),
    TEAL("Teal", R.string.accent_teal, 0xFF00897B.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Teal),
    GREEN("Green", R.string.accent_green, 0xFF2E7D32.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Green),
    AMBER("Amber", R.string.accent_amber, 0xFFF9A825.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Amber),
    ORANGE("Orange", R.string.accent_orange, 0xFFEF6C00.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Orange),
    RED("Red", R.string.accent_red, 0xFFD32F2F.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Red),
    PINK("Pink", R.string.accent_pink, 0xFFD81B60.toInt(), R.style.ThemeOverlay_AirMouse_Accent_Pink);

    companion object {
        fun fromKey(key: String): Accent = values().firstOrNull { it.key == key } ?: VIOLET
    }
}

object ThemeManager {

    /** Call from Application.onCreate and after the user changes the theme mode. */
    fun applyNightMode(context: Context) {
        val mode = when (SettingsManager(context).themeMode) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    /** Call in every Activity after super.onCreate() and before setContentView(). Returns the theme version applied. */
    fun apply(activity: Activity): Int {
        val s = SettingsManager(activity)
        activity.theme.applyStyle(Accent.fromKey(s.accent).overlay, true)
        if (s.amoled) activity.theme.applyStyle(R.style.ThemeOverlay_AirMouse_Amoled, true)
        return s.themeVersion
    }

    fun notifyChanged(context: Context) {
        val s = SettingsManager(context)
        s.themeVersion = s.themeVersion + 1
    }

    /** Edge-to-edge window; the root gets padded by system bars / cutouts so nothing is hidden underneath. */
    fun edgeToEdge(activity: Activity, root: View, extraTop: Int = 0) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val night = (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(activity.window, root).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top + extraTop, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    fun color(context: Context, attr: Int, fallback: Int = Color.GRAY): Int =
        MaterialColors.getColor(context, attr, fallback)
}

/** Theme-aware look of the on-screen controls (replaces the hard-coded purple / holo blue). */
object ControlStyle {
    private val colorPrimary = androidx.appcompat.R.attr.colorPrimary
    private val colorOnPrimary = com.google.android.material.R.attr.colorOnPrimary
    private val colorPrimaryContainer = com.google.android.material.R.attr.colorPrimaryContainer
    private val colorOnPrimaryContainer = com.google.android.material.R.attr.colorOnPrimaryContainer
    private val colorOnSurface = com.google.android.material.R.attr.colorOnSurface
    private val colorOnSurfaceVariant = com.google.android.material.R.attr.colorOnSurfaceVariant
    private val colorSurfaceHigh = com.google.android.material.R.attr.colorSurfaceContainerHigh
    private val colorSurfaceLow = com.google.android.material.R.attr.colorSurfaceContainerLow
    private val colorOutlineVariant = com.google.android.material.R.attr.colorOutlineVariant

    private fun shape(radiusPx: Float, fill: Int, stroke: Int, strokePx: Int) = GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(fill)
        setStroke(strokePx, stroke)
    }

    fun style(button: Button, isPad: Boolean) {
        val ctx = button.context
        val d = ctx.resources.displayMetrics.density
        val primary = ThemeManager.color(ctx, colorPrimary)
        val container = ThemeManager.color(ctx, colorPrimaryContainer)
        val surface = ThemeManager.color(ctx, if (isPad) colorSurfaceLow else colorSurfaceHigh)
        val outline = ThemeManager.color(ctx, colorOutlineVariant)
        val radius = (if (isPad) 24f else 16f) * d
        val strokePx = (1 * d).toInt().coerceAtLeast(1)

        button.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_activated), shape(radius, primary, primary, strokePx))
            addState(intArrayOf(android.R.attr.state_pressed), shape(radius, container, primary, strokePx))
            addState(intArrayOf(), shape(radius, surface, outline, strokePx))
        }

        val onSurface = ThemeManager.color(ctx, if (isPad) colorOnSurfaceVariant else colorOnSurface)
        button.setTextColor(
            ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_activated),
                    intArrayOf(android.R.attr.state_pressed),
                    intArrayOf()
                ),
                intArrayOf(
                    ThemeManager.color(ctx, colorOnPrimary),
                    ThemeManager.color(ctx, colorOnPrimaryContainer),
                    onSurface
                )
            )
        )
        // pads keep still; buttons get a tiny press-in animation
        button.stateListAnimator = if (isPad) null else AnimatorInflater.loadStateListAnimator(ctx, R.animator.control_press)
        button.minHeight = 0
        button.minWidth = 0
        button.minimumHeight = 0
        button.minimumWidth = 0
        button.setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        // the label shrinks (8-14 sp) until it fits the widget; only then it ends with an ellipsis
        button.maxLines = 2
        button.ellipsize = android.text.TextUtils.TruncateAt.END
        button.setAutoSizeTextTypeUniformWithConfiguration(
            8, if (isPad) 13 else 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP
        )
        button.isAllCaps = false
        button.letterSpacing = 0f
        button.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
}
