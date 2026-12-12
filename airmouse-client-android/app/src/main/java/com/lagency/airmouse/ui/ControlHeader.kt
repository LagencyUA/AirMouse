package com.lagency.airmouse.ui

import android.view.View
import android.widget.PopupMenu
import com.lagency.airmouse.R
import com.lagency.airmouse.databinding.ActivityControlBinding

/**
 * The slim top bar of the control screen. Two rows share the same space:
 *  - normal: layout switcher button | connection status | edit | more
 *  - edit:   cancel | title | add widget | widget properties | layout options | save
 * All state changes go through this class; the activity only supplies callbacks.
 */
class ControlHeader(
    private val ui: ActivityControlBinding,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onLayoutPickerClicked()
        fun onEditClicked()
        fun onSettingsClicked()
        fun onDisconnectClicked()
        fun onCancelEdit()
        fun onSaveEdit()
        fun onAddWidget()
        fun onWidgetProperties()
        fun onRenameLayout()
        fun onGridSize()
        fun onDeleteLayout()
    }

    init {
        ui.btnLayoutPicker.setOnClickListener { callbacks.onLayoutPickerClicked() }
        ui.btnEditLayout.setOnClickListener { callbacks.onEditClicked() }
        ui.btnMore.setOnClickListener { showMoreMenu(it) }

        ui.btnCancelEdit.setOnClickListener { callbacks.onCancelEdit() }
        ui.btnSaveEdit.setOnClickListener { callbacks.onSaveEdit() }
        ui.btnAddElement.setOnClickListener { callbacks.onAddWidget() }
        ui.btnEditElement.setOnClickListener { callbacks.onWidgetProperties() }
        ui.btnMoreEdit.setOnClickListener { showEditMenu(it) }
    }

    private var offline = false

    fun setOffline(value: Boolean) {
        offline = value
    }

    fun setLayoutName(name: String?) {
        ui.btnLayoutPicker.text = name ?: "Layouts"
    }

    fun setEditTitle(name: String?) {
        ui.txtEditTitle.text = "Editing · ${name ?: ""}"
    }

    fun setStatus(text: String?, visible: Boolean) {
        ui.txtStatus.text = text
        ui.txtStatus.visibility = if (visible && !text.isNullOrEmpty()) View.VISIBLE else View.GONE
    }

    fun setEditMode(edit: Boolean) {
        ui.headerNormal.visibility = if (edit) View.GONE else View.VISIBLE
        ui.headerEdit.visibility = if (edit) View.VISIBLE else View.GONE
    }

    fun setWidgetSelected(selected: Boolean) {
        ui.btnEditElement.isEnabled = selected
        ui.btnEditElement.alpha = if (selected) 1f else 0.4f
    }

    private fun showMoreMenu(anchor: View) {
        PopupMenu(ui.root.context, anchor).apply {
            menuInflater.inflate(R.menu.menu_control_more, menu)
            menu.findItem(R.id.menuDisconnect).isVisible = !offline
            setOnMenuItemClickListener {
                when (it.itemId) {
                    R.id.menuSettings -> callbacks.onSettingsClicked()
                    R.id.menuDisconnect -> callbacks.onDisconnectClicked()
                }
                true
            }
            show()
        }
    }

    private fun showEditMenu(anchor: View) {
        PopupMenu(ui.root.context, anchor).apply {
            menuInflater.inflate(R.menu.menu_edit_more, menu)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    R.id.menuRenameLayout -> callbacks.onRenameLayout()
                    R.id.menuGridSize -> callbacks.onGridSize()
                    R.id.menuDeleteLayout -> callbacks.onDeleteLayout()
                }
                true
            }
            show()
        }
    }
}
