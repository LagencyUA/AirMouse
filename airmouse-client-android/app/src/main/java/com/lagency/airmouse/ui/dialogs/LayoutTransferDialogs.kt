package com.lagency.airmouse.ui.dialogs

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lagency.airmouse.R
import com.lagency.airmouse.data.LayoutManager.ImportAction
import com.lagency.airmouse.databinding.DialogImportLayoutsBinding
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.ui.ThemeManager
import com.lagency.airmouse.ui.widget.LayoutPreviewView
import com.lagency.airmouse.ui.widget.ToggleButtons

/** Export: pick which layouts. Import: pick which layouts, append or replace, and resolve name conflicts. */
object LayoutTransferDialogs {

    // ------------------------------------------------------------------ export

    fun export(context: Context, names: List<String>, onChosen: (List<String>) -> Unit) {
        val checked = BooleanArray(names.size) { true } // everything selected by default
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.export_title)
            .setMultiChoiceItems(names.toTypedArray(), checked) { dialog, which, isChecked ->
                checked[which] = isChecked
                (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = checked.any { it }
            }
            .setPositiveButton(R.string.export_action) { _, _ -> onChosen(names.filterIndexed { i, _ -> checked[i] }) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ import

    /**
     * @param imported layouts found in the file
     * @param current  the layouts the user has now (for conflict detection and the "current" preview)
     * @param onConfirm plan (layout + what to do with it) and whether all current layouts are replaced
     */
    fun importPlan(
        context: Context,
        imported: List<LayoutData>,
        current: List<LayoutData>,
        onConfirm: (plan: List<Pair<LayoutData, ImportAction>>, replaceAll: Boolean) -> Unit
    ) {
        val ui = DialogImportLayoutsBinding.inflate(LayoutInflater.from(context))
        val existing = current.associateBy { it.name }
        val selected = imported.map { it.name }.toMutableSet() // all selected by default
        val useImported = HashSet<String>()                    // conflicts resolved with "Use this"
        var replaceMode = false

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.import_title)
            .setView(ui.root)
            .setPositiveButton(R.string.import_action, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        fun counts(): Triple<Int, Int, Int> {
            var add = 0; var overwrite = 0; var skip = 0
            imported.filter { it.name in selected }.forEach { l ->
                when {
                    l.name !in existing -> add++
                    l.name in useImported -> overwrite++
                    else -> skip++
                }
            }
            return Triple(add, overwrite, skip)
        }

        fun refreshSummary() {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            if (replaceMode) {
                ui.txtSummary.text = context.getString(R.string.import_summary_replace, selected.size)
                positive?.isEnabled = selected.isNotEmpty()
                positive?.text = context.getString(R.string.import_action_replace)
            } else {
                val (add, overwrite, skip) = counts()
                ui.txtSummary.text = context.getString(R.string.import_summary_add, add, overwrite, skip)
                positive?.isEnabled = add + overwrite > 0
                positive?.text = context.getString(R.string.import_action)
            }
        }

        fun buildRows() {
            ui.txtModeHint.setText(if (replaceMode) R.string.import_mode_replace_hint else R.string.import_mode_add_hint)
            ui.txtModeHint.setTextColor(
                ThemeManager.color(
                    context,
                    if (replaceMode) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            )
            ui.listLayouts.removeAllViews()
            imported.forEach { layout ->
                val conflict = !replaceMode && layout.name in existing
                ui.listLayouts.addView(row(context, layout, existing[layout.name], conflict, selected, useImported) {
                    refreshSummary()
                    if (it) buildRows() // selection of a conflicting layout shows / hides its resolution buttons
                })
            }
            // long lists scroll instead of growing the dialog beyond the screen
            ui.scrollLayouts.post {
                val max = (context.resources.displayMetrics.heightPixels * 0.42f).toInt()
                val child = ui.scrollLayouts.getChildAt(0)
                ui.scrollLayouts.layoutParams.height =
                    if (child != null && child.height > max) max else LinearLayout.LayoutParams.WRAP_CONTENT
                ui.scrollLayouts.requestLayout()
            }
            refreshSummary()
        }

        ToggleButtons.relax(ui.toggleMode)
        ui.toggleMode.addOnButtonCheckedListener { _, id, isChecked ->
            if (isChecked) {
                replaceMode = id == R.id.btnModeReplace
                buildRows()
            }
        }

        dialog.setOnShowListener {
            buildRows()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val plan = imported.filter { it.name in selected }.map { l ->
                    l to when {
                        replaceMode -> ImportAction.ADD
                        l.name !in existing -> ImportAction.ADD
                        l.name in useImported -> ImportAction.OVERWRITE
                        else -> ImportAction.SKIP
                    }
                }
                dialog.dismiss()
                onConfirm(plan, replaceMode)
            }
        }
        dialog.show()
    }

    /** One layout of the file: checkbox, preview, and (for name conflicts) "keep mine" / "use this". */
    private fun row(
        context: Context,
        layout: LayoutData,
        currentVersion: LayoutData?,
        conflict: Boolean,
        selected: MutableSet<String>,
        useImported: MutableSet<String>,
        changed: (needsRebuild: Boolean) -> Unit
    ): View {
        val d = context.resources.displayMetrics.density
        val card = MaterialCardView(context, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * d).toInt() }
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
        }
        card.addView(column)

        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        top.addView(MaterialCheckBox(context).apply {
            text = layout.name
            isChecked = layout.name in selected
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnCheckedChangeListener { _, on ->
                if (on) selected.add(layout.name) else selected.remove(layout.name)
                changed(conflict)
            }
        })
        top.addView(ImageButton(context).apply {
            setImageResource(R.drawable.ic_eye)
            contentDescription = context.getString(R.string.import_preview)
            tooltipText = context.getString(R.string.import_preview)
            val ripple = android.util.TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
            setBackgroundResource(ripple.resourceId)
            layoutParams = LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt())
            setOnClickListener { LayoutPreviewDialog.show(context, layout, currentVersion) }
        })
        column.addView(top)

        if (conflict && layout.name in selected) {
            column.addView(TextView(context).apply {
                setText(R.string.import_conflict)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(ThemeManager.color(context, androidx.appcompat.R.attr.colorError))
            })
            val keepId = View.generateViewId()
            val useId = View.generateViewId()
            column.addView(MaterialButtonToggleGroup(context).apply {
                isSingleSelection = true
                isSelectionRequired = true
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * d).toInt() }
                addView(choice(context, keepId, R.string.import_keep_current))
                addView(choice(context, useId, R.string.import_use_this))
                check(if (layout.name in useImported) useId else keepId)
                addOnButtonCheckedListener { _, id, isChecked ->
                    if (isChecked) {
                        if (id == useId) useImported.add(layout.name) else useImported.remove(layout.name)
                        changed(false)
                    }
                }
            })
        }
        return card
    }

    private fun choice(context: Context, id: Int, text: Int) =
        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.id = id
            setText(text)
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(-2, -2, 1f)
            ToggleButtons.relax(this)
        }
}

/** Preview of an imported layout; for a name conflict the user can flip to the version they have now. */
object LayoutPreviewDialog {
    fun show(context: Context, imported: LayoutData, current: LayoutData?) {
        val d = context.resources.displayMetrics.density
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (8 * d).toInt(), (24 * d).toInt(), 0)
        }
        val preview = com.lagency.airmouse.ui.widget.LayoutPreviewView(context).apply { layout = imported }
        val info = TextView(context).apply {
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(ThemeManager.color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
        }
        fun showInfo(l: LayoutData) {
            info.text = context.getString(R.string.preview_widgets, l.controls.size, l.gridWidth, l.gridHeight)
        }

        if (current != null) {
            val importedId = View.generateViewId()
            val currentId = View.generateViewId()
            column.addView(MaterialButtonToggleGroup(context).apply {
                isSingleSelection = true
                isSelectionRequired = true
                addView(choice(context, importedId, R.string.preview_imported))
                addView(choice(context, currentId, R.string.preview_current))
                check(importedId)
                addOnButtonCheckedListener { _, id, isChecked ->
                    if (isChecked) {
                        val l = if (id == importedId) imported else current
                        preview.layout = l
                        showInfo(l)
                    }
                }
            })
        }
        column.addView(preview, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).toInt() })
        column.addView(info, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * d).toInt() })
        showInfo(imported)

        MaterialAlertDialogBuilder(context)
            .setTitle(imported.name)
            .setView(column)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun choice(context: Context, id: Int, text: Int) =
        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.id = id
            setText(text)
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(-2, -2, 1f)
            ToggleButtons.relax(this)
        }
}
