package com.lagency.airmouse.ui.tips

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.lagency.airmouse.R
import com.lagency.airmouse.databinding.DialogTipsBinding
import com.lagency.airmouse.databinding.ItemTipBinding
import com.lagency.airmouse.ui.ThemeManager

/**
 * Swipeable popup cards with the gesture tips.
 *
 * First run ([firstRun] = true): cannot be dismissed. The user swipes through every tip; only on the last one
 * the "I understand" button slides in, and [onCompleted] is called when it is pressed.
 * Otherwise (opened from the info bubble): a close button, back button and a tap outside dismiss it at any time.
 */
class TipsDialog private constructor(
    private val context: Context,
    private val firstRun: Boolean,
    private val onCompleted: () -> Unit
) {
    companion object {
        fun show(context: Context, firstRun: Boolean = false, onCompleted: () -> Unit = {}): Dialog =
            TipsDialog(context, firstRun, onCompleted).show()
    }

    private val tips = Tips.all
    private lateinit var ui: DialogTipsBinding
    private val dots = ArrayList<View>()
    private var reachedEnd = false

    private fun show(): Dialog {
        ui = DialogTipsBinding.inflate(LayoutInflater.from(context))
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ui.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }

        dialog.setCancelable(!firstRun)
        dialog.setCanceledOnTouchOutside(!firstRun)

        ui.btnCloseTips.visibility = if (firstRun) View.GONE else View.VISIBLE
        ui.txtTipsHeader.setText(if (firstRun) R.string.tips_first_run else R.string.tips)
        ui.btnCloseTips.setOnClickListener { dialog.dismiss() }

        setupPager()
        buildDots()
        selectPage(0)

        ui.btnUnderstand.setOnClickListener {
            dialog.dismiss()
            onCompleted()
        }
        // not possible to skip the tips on first run, so no "understand" button until the last card
        if (!firstRun) {
            ui.txtSwipeHint.visibility = View.GONE
        }

        // card pops in
        ui.tipsCard.alpha = 0f
        ui.tipsCard.scaleX = 0.92f
        ui.tipsCard.scaleY = 0.92f
        ui.tipsCard.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()

        dialog.show()
        return dialog
    }

    // ------------------------------------------------------------------ pager

    private fun setupPager() {
        // On short screens (landscape, split screen) the pager is smaller than its 380 dp; the card text then
        // scrolls instead of being cut off at the bottom.
        val d = context.resources.displayMetrics.density
        val screenLimit = (context.resources.displayMetrics.heightPixels * 0.58f).toInt()
        ui.pagerTips.layoutParams = ui.pagerTips.layoutParams.apply {
            height = minOf((380 * d).toInt(), screenLimit).coerceAtLeast((200 * d).toInt())
        }

        ui.pagerTips.adapter = object : RecyclerView.Adapter<TipHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                TipHolder(ItemTipBinding.inflate(LayoutInflater.from(parent.context), parent, false))

            override fun getItemCount() = tips.size

            override fun onBindViewHolder(holder: TipHolder, position: Int) {
                val tip = tips[position]
                holder.ui.diagram.gesture = tip.gesture
                holder.ui.txtTipTitle.setText(tip.titleRes)
                holder.ui.txtTipText.setText(tip.textRes)
            }
        }
        ui.pagerTips.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = selectPage(position)
        })
    }

    private class TipHolder(val ui: ItemTipBinding) : RecyclerView.ViewHolder(ui.root)

    // ------------------------------------------------------------------ page indicator

    private fun buildDots() {
        val d = context.resources.displayMetrics.density
        for (i in tips.indices) {
            val dot = View(context)
            dot.layoutParams = LinearLayout.LayoutParams((8 * d).toInt(), (8 * d).toInt()).apply {
                marginStart = (3 * d).toInt()
                marginEnd = (3 * d).toInt()
            }
            ui.dotsTips.addView(dot)
            dots += dot
        }
    }

    private fun selectPage(position: Int) {
        val active = ThemeManager.color(context, androidx.appcompat.R.attr.colorPrimary)
        val idle = ThemeManager.color(context, com.google.android.material.R.attr.colorOutlineVariant)
        dots.forEachIndexed { i, dot ->
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (i == position) active else idle)
            }
            dot.animate().scaleX(if (i == position) 1.5f else 1f).scaleY(if (i == position) 1.5f else 1f).setDuration(160).start()
        }

        if (firstRun && position == tips.lastIndex && !reachedEnd) {
            reachedEnd = true
            revealUnderstandButton()
        }
    }

    /** Last card reached: the hint makes way for the button, which rises with a small overshoot. */
    private fun revealUnderstandButton() {
        val d = context.resources.displayMetrics.density
        ui.txtSwipeHint.animate().alpha(0f).setDuration(150).withEndAction { ui.txtSwipeHint.visibility = View.GONE }.start()
        ui.btnUnderstand.alpha = 0f
        ui.btnUnderstand.translationY = 28 * d
        ui.btnUnderstand.visibility = View.VISIBLE
        ui.btnUnderstand.animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(320)
            .setInterpolator(OvershootInterpolator(1.1f)).start()
    }
}
