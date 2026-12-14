package com.lagency.airmouse.ui.dialogs

import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.lagency.airmouse.R

/**
 * Opened by the layout name bubble: switch layout, create one, and per layout the quick actions
 * "edit" (switch + enter edit mode) and "delete".
 */
object LayoutPickerSheet {

    fun show(
        context: Context,
        names: List<String>,
        current: String?,
        swipeHint: Boolean,
        onPick: (String) -> Unit,
        onNew: () -> Unit,
        onEdit: (String) -> Unit,
        onDelete: (String) -> Unit
    ) {
        val sheet = BottomSheetDialog(context)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, SheetUi.dp(context, 8), 0, SheetUi.dp(context, 16))
        }

        column.addView(SheetUi.title(context, context.getString(R.string.layouts)))

        names.forEach { name ->
            val trailing = listOf(
                SheetUi.trailingButton(context, R.drawable.ic_edit_layout, context.getString(R.string.layout_edit_named, name), false) { sheet.dismiss(); onEdit(name) },
                SheetUi.trailingButton(context, R.drawable.ic_delete, context.getString(R.string.layout_delete_named, name), true) { sheet.dismiss(); onDelete(name) }
            )
            column.addView(
                SheetUi.row(context, name, null, R.drawable.ic_layouts, selected = name == current, trailing = trailing) {
                    sheet.dismiss(); onPick(name)
                }
            )
        }
        column.addView(SheetUi.row(context, context.getString(R.string.new_layout), null, R.drawable.ic_plus) { sheet.dismiss(); onNew() })

        if (swipeHint && names.size > 1) {
            column.addView(SheetUi.hint(context, context.getString(R.string.picker_tip)))
        }

        sheet.setContentView(ScrollView(context).apply { addView(column) })
        sheet.show()
    }
}
