package com.lagency.airmouse

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.gson.Gson
import com.lagency.airmouse.data.LayoutManager
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.databinding.ActivityControlBinding
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.network.ConnectionHolder
import com.lagency.airmouse.ui.ControlEditManager
import com.lagency.airmouse.ui.ThemeManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ControlActivity : AppCompatActivity() {
    private lateinit var binding: ActivityControlBinding
    private lateinit var layoutManager: LayoutManager
    private lateinit var editManager: ControlEditManager
    private lateinit var settings: SettingsManager
    private val networkService = ConnectionHolder.networkService
    private val gson = Gson()
    private var listenJob: Job? = null

    private var currentLayoutName: String? = null
    private var isEditMode = false
    private var editSnapshot: String? = null
    private var activeDialog: AlertDialog? = null
    private var appliedThemeVersion = 0
    private var lastBackPress = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedThemeVersion = ThemeManager.apply(this)
        settings = SettingsManager(this)
        binding = ActivityControlBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.edgeToEdge(this, binding.root)

        layoutManager = LayoutManager.getInstance(this)
        editManager = ControlEditManager(
            binding = binding,
            onDelete = { control ->
                binding.layoutWorkingArea.getLayoutData()?.let { layout ->
                    binding.layoutWorkingArea.clearSelection()
                    layout.controls.remove(control)
                    binding.layoutWorkingArea.setLayout(layout) { handleControlClick(it) }
                }
            },
            onSave = {
                binding.layoutWorkingArea.getLayoutData()?.let { layout ->
                    layout.controls.sortBy { it.zIndex }
                    binding.layoutWorkingArea.setLayout(layout) { handleControlClick(it) }
                }
            }
        )

        if (!networkService.isConnected()) {
            Toast.makeText(this, "Not connected", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.layoutWorkingArea.inputSink = networkService

        setupHeader()
        setupLayoutWorkingArea()
        setupEditPanel()
        startListening()
        observeLatency()

        if (layoutManager.getAllLayoutNames().isEmpty()) {
            layoutManager.createDefaultLayouts()
        }
        currentLayoutName = settings.selectedLayout?.takeIf { layoutManager.getAllLayoutNames().contains(it) }
            ?: layoutManager.getAllLayoutNames().firstOrNull()
        refreshLayoutTabs()
        currentLayoutName?.let { switchLayout(it) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
    }

    override fun onResume() {
        super.onResume()
        if (!networkService.isConnected()) {
            finish()
            return
        }
        if (SettingsManager(this).themeVersion != appliedThemeVersion) {
            recreate()
            return
        }
        applyWindowBehaviour()
        updateLatencyVisibility()
        if (!isEditMode) {
            val allNames = layoutManager.getAllLayoutNames()
            if (currentLayoutName == null || !allNames.contains(currentLayoutName)) {
                currentLayoutName = allNames.firstOrNull()
            }
            refreshLayoutTabs()
            currentLayoutName?.let { switchLayout(it) }
        }
    }

    private fun applyWindowBehaviour() {
        if (settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val controller = WindowInsetsControllerCompat(window, binding.root)
        if (settings.immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    // ---------------------------------------------------------------- back / disconnect

    private fun handleBack() {
        if (isEditMode) {
            requestLeaveEdit()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPress < 2000) {
            disconnectAndExit()
        } else {
            lastBackPress = now
            Toast.makeText(this, "Press back again to disconnect", Toast.LENGTH_SHORT).show()
        }
    }

    private fun observeLatency() {
        lifecycleScope.launch {
            combine(networkService.usingUdp, networkService.rtt) { udp, rtt -> udp to rtt }.collect { (udp, rtt) ->
                binding.txtLatency.text = when {
                    udp && rtt >= 0 -> "UDP · $rtt ms"
                    udp -> "UDP"
                    else -> "TCP"
                }
            }
        }
    }

    private fun updateLatencyVisibility() {
        binding.txtLatency.visibility = if (settings.showLatency && !isEditMode) View.VISIBLE else View.GONE
    }

    // ---------------------------------------------------------------- setup

    private fun setupLayoutWorkingArea() {
        binding.layoutWorkingArea.onSelectionChanged = { control ->
            val hasSelection = control != null
            binding.btnEditElement.isEnabled = hasSelection
            binding.btnEditElement.alpha = if (hasSelection) 1.0f else 0.5f
            if (!hasSelection) editManager.hidePanel()
        }
    }

    private fun setupHeader() {
        binding.btnBack.setOnClickListener { handleBack() }
        binding.btnSettings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.btnEditLayout.setOnClickListener { setEditMode(!isEditMode) }
        binding.btnAddLayout.setOnClickListener { showAddLayoutDialog() }

        binding.btnRenameLayout.setOnClickListener { showRenameLayoutDialog() }
        binding.btnAddElement.setOnClickListener {
            binding.layoutWorkingArea.getLayoutData()?.let { layout ->
                val newControl = ControlElement(
                    id = "btn_${System.currentTimeMillis()}",
                    name = "",
                    x = 0, y = 0, width = 2, height = 2,
                    action = "key_press",
                    payload = gson.toJson(mapOf("Key" to "A"))
                )
                layout.controls.add(newControl)
                binding.layoutWorkingArea.setLayout(layout) { handleControlClick(it) }
                binding.layoutWorkingArea.reselectById(newControl.id)
            }
        }

        binding.btnEditElement.setOnClickListener {
            binding.layoutWorkingArea.getSelectedControl()?.let { editManager.showPanel(it) }
        }

        binding.btnDeleteLayout.setOnClickListener { showDeleteLayoutDialog() }
        binding.btnCancelEdit.setOnClickListener { requestLeaveEdit() }
        binding.btnSaveEdit.setOnClickListener { saveEdit() }
    }

    private fun setupEditPanel() {
        binding.btnCloseEditPanel.setOnClickListener { editManager.hidePanel() }
    }

    // ---------------------------------------------------------------- edit mode

    private fun setEditMode(enabled: Boolean) {
        isEditMode = enabled
        binding.layoutWorkingArea.isEditMode = enabled

        // Work on a fresh deep copy when entering, discard unsaved visual changes when leaving.
        currentLayoutName?.let { switchLayout(it) }
        editSnapshot = if (enabled) gson.toJson(binding.layoutWorkingArea.getLayoutData()) else null

        if (!enabled) editManager.hidePanel()

        binding.btnBack.visibility = if (enabled) View.GONE else View.VISIBLE
        binding.layoutsScrollView.visibility = if (enabled) View.GONE else View.VISIBLE
        binding.btnAddLayout.visibility = if (enabled) View.GONE else View.VISIBLE
        binding.btnSettings.visibility = if (enabled) View.GONE else View.VISIBLE
        binding.editToolsContainer.visibility = if (enabled) View.VISIBLE else View.GONE
        updateLatencyVisibility()

        binding.btnEditLayout.isEnabled = !enabled
        binding.btnEditLayout.visibility = if (enabled) View.GONE else View.VISIBLE
    }

    private fun hasUnsavedChanges(): Boolean {
        val now = gson.toJson(binding.layoutWorkingArea.getLayoutData())
        return now != editSnapshot
    }

    /** Leaving edit mode: only ask when there really is something to lose. */
    private fun requestLeaveEdit() {
        if (!hasUnsavedChanges()) {
            setEditMode(false)
            return
        }
        activeDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Discard changes?")
            .setMessage("Your edits to this layout have not been saved.")
            .setPositiveButton("Discard") { _, _ -> setEditMode(false) }
            .setNegativeButton("Keep editing", null)
            .show()
    }

    private fun saveEdit() {
        binding.layoutWorkingArea.getLayoutData()?.let { layoutManager.saveLayout(it) }
        setEditMode(false)
        Snackbar.make(binding.root, "Layout saved", Snackbar.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- layouts

    private fun refreshLayoutTabs() {
        binding.layoutsContainer.removeAllViews()
        val d = resources.displayMetrics.density
        layoutManager.getAllLayoutNames().forEach { name ->
            val selected = name == currentLayoutName
            val attr = if (selected) com.google.android.material.R.attr.materialButtonStyle
            else com.google.android.material.R.attr.materialButtonOutlinedStyle
            val btn = MaterialButton(this, null, attr).apply {
                text = name
                isAllCaps = false
                textSize = 13f
                minWidth = 0
                minimumWidth = 0
                insetTop = (6 * d).toInt()
                insetBottom = (6 * d).toInt()
                cornerRadius = (18 * d).toInt()
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins((3 * d).toInt(), 0, (3 * d).toInt(), 0) }
                setOnClickListener { if (name != currentLayoutName) switchLayout(name) }
            }
            binding.layoutsContainer.addView(btn)
        }
    }

    private fun switchLayout(name: String) {
        currentLayoutName = name
        settings.selectedLayout = name
        layoutManager.loadLayout(name)?.let { layout ->
            binding.layoutWorkingArea.resetModifiers()
            binding.layoutWorkingArea.setLayout(layout) { control -> handleControlClick(control) }
        }
        refreshLayoutTabs()
    }

    private fun handleControlClick(control: ControlElement) {
        // Ordered, non-blocking: goes through the single writer thread.
        networkService.post(control.action, control.payload)
    }

    private fun startListening() {
        listenJob = lifecycleScope.launch {
            networkService.messages.collect { line ->
                try {
                    val basePacket = gson.fromJson(line, Map::class.java)
                    if (basePacket["Type"] == "system" && basePacket["Action"] == "disconnect") {
                        val message = basePacket["Message"] as? String
                        Toast.makeText(this@ControlActivity, message, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                } catch (e: Exception) { }
            }
        }
    }

    // ---------------------------------------------------------------- dialogs

    private fun showRenameLayoutDialog() {
        val oldName = currentLayoutName ?: return
        val input = EditText(this).apply { setText(oldName); selectAll() }
        activeDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Rename layout")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && layoutManager.renameLayout(oldName, newName)) {
                    currentLayoutName = newName
                    settings.selectedLayout = newName
                    refreshLayoutTabs()
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showDeleteLayoutDialog() {
        val name = currentLayoutName ?: return
        activeDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Delete layout")
            .setMessage("Delete '$name'?")
            .setPositiveButton("Delete") { _, _ ->
                layoutManager.deleteLayout(name)
                val first = layoutManager.getAllLayoutNames().firstOrNull()
                if (first != null) switchLayout(first) else {
                    layoutManager.createDefaultLayouts()
                    switchLayout("Mouse")
                }
                setEditMode(false)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showAddLayoutDialog() {
        val input = EditText(this).apply { hint = "New layout name" }
        activeDialog = MaterialAlertDialogBuilder(this)
            .setTitle("New layout")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    layoutManager.saveLayout(LayoutData(name = name))
                    switchLayout(name)
                    setEditMode(true) // an empty layout is only useful in edit mode
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun disconnectAndExit() {
        lifecycleScope.launch {
            withContext(NonCancellable) {
                networkService.sendSystemAction("disconnect")
                networkService.disconnect()
                finish()
            }
        }
    }

    override fun onDestroy() {
        listenJob?.cancel()
        activeDialog?.dismiss()
        super.onDestroy()
    }
}
