package com.lagency.airmouse.ui.tips

import com.lagency.airmouse.R

data class Tip(val titleRes: Int, val textRes: Int, val gesture: GestureDiagramView.Gesture)

/** The gesture and shortcut tips shown on first connection and from the info bubble. */
object Tips {
    val all: List<Tip> = listOf(
        Tip(R.string.tip_move_title, R.string.tip_move_text, GestureDiagramView.Gesture.MOVE),
        Tip(R.string.tip_rightclick_title, R.string.tip_rightclick_text, GestureDiagramView.Gesture.TWO_TAP),
        Tip(R.string.tip_drag_title, R.string.tip_drag_text, GestureDiagramView.Gesture.DRAG),
        Tip(R.string.tip_assist_title, R.string.tip_assist_text, GestureDiagramView.Gesture.ASSIST),
        Tip(R.string.tip_scroll_title, R.string.tip_scroll_text, GestureDiagramView.Gesture.SCROLL_V),
        Tip(R.string.tip_hscroll_title, R.string.tip_hscroll_text, GestureDiagramView.Gesture.SCROLL_H),
        Tip(R.string.tip_zoom_title, R.string.tip_zoom_text, GestureDiagramView.Gesture.PINCH),
        Tip(R.string.tip_layouts_title, R.string.tip_layouts_text, GestureDiagramView.Gesture.SWIPE3),
        Tip(R.string.tip_gyro_title, R.string.tip_gyro_text, GestureDiagramView.Gesture.GYRO),
        Tip(R.string.tip_modifier_title, R.string.tip_modifier_text, GestureDiagramView.Gesture.MODIFIER)
    )
}
