package com.lagency.airmouse.ui.dialogs

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.ImageViewCompat
import com.lagency.airmouse.ui.ThemeManager

/** Small building blocks shared by the bottom sheets (rows with icon, text and optional trailing buttons). */
internal object SheetUi {

    fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun color(context: Context, attr: Int) = ThemeManager.color(context, attr)

    fun title(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
        setPadding(dp(context, 24), dp(context, 8), dp(context, 24), dp(context, 8))
    }

    fun hint(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
        setTextColor(color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
        setPadding(dp(context, 24), dp(context, 12), dp(context, 24), 0)
    }

    /** One row: [icon] label (+ subtitle) [trailing views...]. */
    fun row(
        context: Context,
        label: String,
        subtitle: String?,
        icon: Int,
        selected: Boolean = false,
        destructive: Boolean = false,
        trailing: List<View> = emptyList(),
        onClick: () -> Unit
    ): View {
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        val onSurface = color(context, com.google.android.material.R.attr.colorOnSurface)
        val primary = color(context, androidx.appcompat.R.attr.colorPrimary)
        val error = color(context, androidx.appcompat.R.attr.colorError)
        val textColor = when {
            destructive -> error
            selected -> primary
            else -> onSurface
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 24), 0, dp(context, 12), 0)
            minimumHeight = dp(context, 60)
            setBackgroundResource(ripple.resourceId)
            setOnClickListener { onClick() }

            addView(ImageView(context).apply {
                setImageResource(icon)
                ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(textColor))
                layoutParams = LinearLayout.LayoutParams(dp(context, 24), dp(context, 24))
            })

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(context, 20)
                }
                addView(TextView(context).apply {
                    text = label
                    textSize = 16f
                    setTextColor(textColor)
                    if (selected) setTypeface(typeface, Typeface.BOLD)
                })
                if (subtitle != null) addView(TextView(context).apply {
                    text = subtitle
                    textSize = 13f
                    setTextColor(color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
                })
            })

            trailing.forEach { addView(it) }
        }
    }

    /** Round icon button for the end of a row. */
    fun trailingButton(context: Context, icon: Int, description: String, destructive: Boolean, onClick: () -> Unit): ImageButton {
        val tint = color(
            context,
            if (destructive) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
        return ImageButton(context).apply {
            setImageResource(icon)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(tint))
            setBackgroundResource(ripple.resourceId)
            contentDescription = description
            tooltipText = description
            layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
            setOnClickListener { onClick() }
        }
    }
}
