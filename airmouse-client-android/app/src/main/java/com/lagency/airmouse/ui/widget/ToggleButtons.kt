package com.lagency.airmouse.ui.widget

import android.text.TextUtils
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup

/**
 * Segmented buttons (MaterialButtonToggleGroup) cut their text with an ellipsis ("Додати до м...") when the
 * language is longer than the English text. Every segment is as wide as its text needs (leftover width is
 * shared equally), may wrap to two lines and uses less side padding.
 */
object ToggleButtons {

    fun relax(group: MaterialButtonToggleGroup) {
        for (i in 0 until group.childCount) (group.getChildAt(i) as? MaterialButton)?.let { relax(it) }
    }

    fun relax(button: MaterialButton) {
        val side = (8 * button.resources.displayMetrics.density).toInt()
        button.maxLines = 2
        button.ellipsize = TextUtils.TruncateAt.END
        button.setPaddingRelative(side, button.paddingTop, side, button.paddingBottom)
        // wrap_content + weight: never narrower than the text, the free space is shared
        val lp = (button.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
        lp.weight = 1f
        button.layoutParams = lp
    }
}
