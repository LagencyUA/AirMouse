package com.lagency.airmouse.ui

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.lagency.airmouse.R

/** Small shared animation helpers. Everything is short and subtle on purpose. */
object Animations {

    /** Views fade in and rise a little, one after another. */
    fun staggerIn(views: List<View>, startDelayMs: Long = 40, stepMs: Long = 45) {
        val d = views.firstOrNull()?.resources?.displayMetrics?.density ?: return
        views.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = 18 * d
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(startDelayMs + i * stepMs).setDuration(280)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** Slide the content out in the swipe direction, swap it, slide the new content in from the other side. */
    fun swapContent(view: View, direction: Int, swap: () -> Unit) {
        val d = view.resources.displayMetrics.density * 36
        view.animate().cancel()
        view.animate().alpha(0f).translationX(-direction * d).setStartDelay(0).setDuration(100)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                swap()
                view.translationX = direction * d
                view.animate().alpha(1f).translationX(0f).setDuration(180)
                    .setInterpolator(DecelerateInterpolator()).start()
            }.start()
    }
}

/** Slide transition between screens (forward into a screen, back out of it). */
object ScreenTransitions {
    @Suppress("DEPRECATION")
    fun start(activity: Activity, intent: Intent) {
        activity.startActivity(intent)
        activity.overridePendingTransition(R.anim.screen_enter, R.anim.screen_exit)
    }

    @Suppress("DEPRECATION")
    fun back(activity: Activity) {
        activity.overridePendingTransition(R.anim.screen_enter_back, R.anim.screen_exit_back)
    }
}
