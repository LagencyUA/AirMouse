package com.lagency.airmouse.ui.dialogs

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.lagency.airmouse.R
import com.lagency.airmouse.ui.ThemeManager

/** Bottom sheet listing the layouts. Replaces the always-visible row of layout buttons in the top bar. */
object LayoutPickerSheet {

    fun show(
        context: Context,
        names: List<String>,
        current: String?,
        swipeHint: Boolean,
        onPick: (String) -> Unit,
        onNew: () -> Unit
    ) {
        val d = context.resources.displayMetrics.density
        val sheet = BottomSheetDialog(context)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (8 * d).toInt(), 0, (16 * d).toInt())
        }

        column.addView(TextView(context).apply {
            text = "Layouts"
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
            setPadding((24 * d).toInt(), (8 * d).toInt(), (24 * d).toInt(), (8 * d).toInt())
        })

        names.forEach { name -> column.addView(row(context, name, name == current, R.drawable.ic_layouts) { sheet.dismiss(); onPick(name) }) }
        column.addView(row(context, "New layout", false, R.drawable.ic_plus) { sheet.dismiss(); onNew() })

        if (swipeHint && names.size > 1) {
            column.addView(TextView(context).apply {
                text = "Tip: swipe sideways with three fingers (or two fingers outside the touchpad) to switch layouts."
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(ThemeManager.color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding((24 * d).toInt(), (12 * d).toInt(), (24 * d).toInt(), 0)
            })
        }

        sheet.setContentView(ScrollView(context).apply { addView(column) })
        sheet.show()
    }

    private fun row(context: Context, label: String, selected: Boolean, icon: Int, onClick: () -> Unit): View {
        val d = context.resources.displayMetrics.density
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        val onSurface = ThemeManager.color(context, com.google.android.material.R.attr.colorOnSurface)
        val primary = ThemeManager.color(context, androidx.appcompat.R.attr.colorPrimary)

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((24 * d).toInt(), 0, (24 * d).toInt(), 0)
            minimumHeight = (56 * d).toInt()
            setBackgroundResource(ripple.resourceId)
            setOnClickListener { onClick() }

            addView(ImageView(context).apply {
                setImageResource(icon)
                layoutParams = LinearLayout.LayoutParams((24 * d).toInt(), (24 * d).toInt())
            })
            addView(TextView(context).apply {
                text = label
                textSize = 16f
                setTextColor(if (selected) primary else onSurface)
                if (selected) setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (20 * d).toInt() }
            })
            if (selected) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                imageTintList = android.content.res.ColorStateList.valueOf(primary)
                layoutParams = LinearLayout.LayoutParams((24 * d).toInt(), (24 * d).toInt())
            })
        }
    }
}
