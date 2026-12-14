package com.lagency.airmouse.ui

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * App language. Nothing is stored by the app itself: AppCompat keeps the choice (Android 13+ in the system's
 * per-app language setting, older versions through its locale-storage service) and re-creates the screens
 * when it changes. With no choice made the app follows the phone's language, which is how the first start
 * picks Ukrainian on a Ukrainian phone and English everywhere else (English strings are the default resources).
 */
object AppLocale {
    /** Languages the app is translated to. Add a values-xx folder and the tag here to add a language. */
    val supported = listOf("en", "uk")

    /** "" = follow the phone, otherwise a language tag from [supported]. */
    fun selected(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        val language = if (locales.isEmpty) "" else locales[0]?.language ?: ""
        return if (language in supported) language else ""
    }

    fun apply(tag: String) {
        AppCompatDelegate.setApplicationLocales(
            if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        )
    }

    /** Context whose resources use the chosen language (for places AppCompat does not cover, like services). */
    fun context(base: Context): Context {
        val locales = AppCompatDelegate.getApplicationLocales()
        val first = if (locales.isEmpty) null else locales[0]
        if (first == null) return base
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(first)
        return base.createConfigurationContext(configuration)
    }
}
