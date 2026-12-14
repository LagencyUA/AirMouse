package com.lagency.airmouse.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.lagency.airmouse.R

object Links {
    const val GITHUB_URL = "https://github.com/LagencyUA/AirMouse"

    fun open(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(context, R.string.no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    /** "1.2.0" from the installed package. */
    fun versionName(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}
