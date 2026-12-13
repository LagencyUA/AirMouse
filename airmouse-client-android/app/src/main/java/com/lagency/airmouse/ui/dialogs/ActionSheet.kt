package com.lagency.airmouse.ui.dialogs

import android.content.Context
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialog

data class SheetAction(
    val label: String,
    val subtitle: String? = null,
    val icon: Int,
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

/** A bottom sheet with a few large, clearly labelled actions (used instead of drop-down menus). */
object ActionSheet {
    fun show(context: Context, title: String, actions: List<SheetAction>) {
        val sheet = BottomSheetDialog(context)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, SheetUi.dp(context, 8), 0, SheetUi.dp(context, 16))
        }
        column.addView(SheetUi.title(context, title))
        actions.forEach { a ->
            column.addView(SheetUi.row(context, a.label, a.subtitle, a.icon, destructive = a.destructive) {
                sheet.dismiss(); a.onClick()
            })
        }
        sheet.setContentView(column)
        sheet.show()
    }
}
