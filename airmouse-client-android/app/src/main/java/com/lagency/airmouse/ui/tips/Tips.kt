package com.lagency.airmouse.ui.tips

data class Tip(val title: String, val text: String, val gesture: GestureDiagramView.Gesture)

/** The gesture and shortcut tips shown on first connection and from the info bubble. */
object Tips {
    val all: List<Tip> = listOf(
        Tip(
            "Move and click",
            "Slide one finger on the touchpad to move the cursor. A quick tap is a left click.",
            GestureDiagramView.Gesture.MOVE
        ),
        Tip(
            "Right click",
            "Tap the touchpad with two fingers at the same time.",
            GestureDiagramView.Gesture.TWO_TAP
        ),
        Tip(
            "Drag and select",
            "Touch and hold for a moment, then slide. Lift your finger to drop or finish selecting.",
            GestureDiagramView.Gesture.DRAG
        ),
        Tip(
            "Click while moving",
            "While your first finger is moving, tap a second finger to left-click without lifting the first one.",
            GestureDiagramView.Gesture.ASSIST
        ),
        Tip(
            "Scroll",
            "Slide two fingers up or down. The page follows your fingers; the direction can be inverted in Settings.",
            GestureDiagramView.Gesture.SCROLL_V
        ),
        Tip(
            "Scroll sideways",
            "Slide two fingers left or right to scroll horizontally.",
            GestureDiagramView.Gesture.SCROLL_H
        ),
        Tip(
            "Zoom",
            "Pinch two fingers together or apart, like on a laptop touchpad. Needs AirMouse Host 1.2.0 or newer.",
            GestureDiagramView.Gesture.PINCH
        ),
        Tip(
            "Switch layouts",
            "Swipe sideways with two fingers on empty space or outside the touchpad, or with three fingers (if your phone does not use that for screenshots). You can also swipe the layout name at the top. Layouts loop around.",
            GestureDiagramView.Gesture.SWIPE3
        ),
        Tip(
            "Gyro pointer",
            "Tap the Gyro button to point by tilting the phone. Press and hold it to re-centre the pointer.",
            GestureDiagramView.Gesture.GYRO
        ),
        Tip(
            "Shortcuts",
            "Tap Shift, Ctrl, Alt or Win once to hold it, then tap a key. Tap the modifier again to release it.",
            GestureDiagramView.Gesture.MODIFIER
        )
    )
}
