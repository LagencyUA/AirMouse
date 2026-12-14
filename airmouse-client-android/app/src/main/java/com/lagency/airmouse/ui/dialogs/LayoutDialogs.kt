package com.lagency.airmouse.ui.dialogs

import android.content.Context
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lagency.airmouse.R
import com.lagency.airmouse.databinding.DialogLayoutSettingsBinding
import com.lagency.airmouse.models.LayoutData

/** Dialogs for creating / renaming layouts and changing the grid size. */
object LayoutDialogs {

    /** New layout: name + grid columns/rows. */
    fun newLayout(context: Context, existingNames: Collection<String>, onCreate: (name: String, columns: Int, rows: Int) -> Unit) {
        show(context, context.getString(R.string.new_layout), context.getString(R.string.create), existingNames, null, true, LayoutData.DEFAULT_COLUMNS, LayoutData.DEFAULT_ROWS) { n, c, r ->
            onCreate(n!!, c, r)
        }
    }

    fun rename(context: Context, currentName: String, otherNames: Collection<String>, onRename: (String) -> Unit) {
        show(context, context.getString(R.string.rename_layout), context.getString(R.string.save), otherNames, currentName, false, 0, 0) { n, _, _ -> onRename(n!!) }
    }

    fun gridSize(context: Context, columns: Int, rows: Int, onApply: (columns: Int, rows: Int) -> Unit) {
        show(context, context.getString(R.string.grid_size), context.getString(R.string.apply), emptyList(), null, true, columns, rows, askName = false) { _, c, r -> onApply(c, r) }
    }

    private fun show(
        context: Context,
        title: String,
        positive: String,
        takenNames: Collection<String>,
        initialName: String?,
        askGrid: Boolean,
        columns: Int,
        rows: Int,
        askName: Boolean = true,
        onOk: (name: String?, columns: Int, rows: Int) -> Unit
    ) {
        val b = DialogLayoutSettingsBinding.inflate(LayoutInflater.from(context))
        b.tilName.visibility = if (askName) android.view.View.VISIBLE else android.view.View.GONE
        b.gridSection.visibility = if (askGrid) android.view.View.VISIBLE else android.view.View.GONE
        initialName?.let { b.editName.setText(it); b.editName.selectAll() }

        b.stepColumns.min = LayoutData.MIN_COLUMNS; b.stepColumns.max = LayoutData.MAX_COLUMNS; b.stepColumns.value = columns
        b.stepRows.min = LayoutData.MIN_ROWS; b.stepRows.max = LayoutData.MAX_ROWS; b.stepRows.value = rows

        fun updateInfo() {
            b.txtGridInfo.text = context.getString(R.string.grid_info, b.stepColumns.value, b.stepRows.value)
        }
        b.stepColumns.onChanged = { updateInfo() }
        b.stepRows.onChanged = { updateInfo() }
        updateInfo()

        val dialog: AlertDialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(b.root)
            .setPositiveButton(positive, null) // set below so validation can keep the dialog open
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                var name: String? = null
                if (askName) {
                    name = b.editName.text.toString().trim()
                    when {
                        name.isEmpty() -> { b.tilName.error = context.getString(R.string.enter_name); return@setOnClickListener }
                        takenNames.any { it == name } -> { b.tilName.error = context.getString(R.string.name_exists); return@setOnClickListener }
                    }
                }
                onOk(name, b.stepColumns.value, b.stepRows.value)
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
