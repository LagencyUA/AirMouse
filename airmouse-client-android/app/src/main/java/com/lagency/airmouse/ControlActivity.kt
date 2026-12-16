package com.lagency.airmouse

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.lagency.airmouse.data.LayoutManager
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.databinding.ActivityControlBinding
import com.lagency.airmouse.models.ControlElement
import com.lagency.airmouse.models.LayoutData
import com.lagency.airmouse.network.ConnectionHolder
import com.lagency.airmouse.ui.ControlEditorPanel
import com.lagency.airmouse.ui.Animations
import com.lagency.airmouse.ui.ControlHeader
import com.lagency.airmouse.ui.ScreenTransitions
import com.lagency.airmouse.ui.ThemeManager
import com.lagency.airmouse.ui.dialogs.ActionSheet
import com.lagency.airmouse.ui.dialogs.LayoutDialogs
import com.lagency.airmouse.ui.dialogs.LayoutPickerSheet
import com.lagency.airmouse.ui.dialogs.SheetAction
import com.lagency.airmouse.ui.tips.TipsDialog
import com.lagency.airmouse.util.Json
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The control screen. Works connected (input is sent to the host) and offline (layouts can be browsed and
 * edited without a connection, nothing is sent).
 */
class ControlActivity : AppCompatActivity(), ControlHeader.Callbacks {

    companion object {
        private const val EXTRA_OFFLINE = "offline"

        fun intent(context: Context, offline: Boolean) =
            Intent(context, ControlActivity::class.java).putExtra(EXTRA_OFFLINE, offline)
    }

    private lateinit var binding: ActivityControlBinding
    private lateinit var header: ControlHeader
    private lateinit var editor: ControlEditorPanel
    private lateinit var layoutManager: LayoutManager
    private lateinit var settings: SettingsManager
    private val networkService = ConnectionHolder.networkService
    private val gson = Json.gson

    private var offline = false
    private var currentLayoutName: String? = null
    private var isEditMode = false
    private var editSnapshot: String? = null
    private var editOriginalName: String? = null
    private var activeDialog: AlertDialog? = null
    private var tipsDialog: android.app.Dialog? = null
    private var appliedThemeVersion = 0
    private var lastBackPress = 0L

    // ================================================================== lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedThemeVersion = ThemeManager.apply(this)
        settings = SettingsManager(this)
        binding = ActivityControlBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.edgeToEdge(this, binding.root)

        offline = intent.getBooleanExtra(EXTRA_OFFLINE, false) || !networkService.isConnected()
        layoutManager = LayoutManager.getInstance(this)

        header = ControlHeader(binding, this)
        editor = ControlEditorPanel(
            ui = binding.editorPanel,
            onApply = { rerenderEditedLayout() },
            onDelete = { control ->
                binding.layoutWorkingArea.getLayoutData()?.let {
                    binding.layoutWorkingArea.clearSelection()
                    it.controls.remove(control)
                    rerenderEditedLayout()
                }
            }
        )

        with(binding.layoutWorkingArea) {
            inputSink = if (offline) null else networkService
            onSelectionChanged = { control ->
                header.setWidgetSelected(control != null)
                if (control == null) editor.hide()
            }
            onLayoutSwipe = { direction -> cycleLayout(direction) }
        }

        if (!offline) observeConnection()

        if (layoutManager.getAllLayoutNames().isEmpty()) layoutManager.createDefaultLayouts()
        currentLayoutName = settings.selectedLayout?.takeIf { layoutManager.hasLayout(it) }
            ?: layoutManager.getAllLayoutNames().firstOrNull()
        currentLayoutName?.let { switchLayout(it, hint = false) }
        renderStatus(networkService.usingUdp.value, networkService.rtt.value)
        header.playEntrance()

        // First time in the working area: the gesture tips must be seen (swiped through) once.
        if (!offline && !settings.tipsSeen) {
            binding.root.post { showTips(firstRun = true) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
    }

    override fun onResume() {
        super.onResume()
        if (!offline && !networkService.isConnected()) {
            finish()
            return
        }
        if (settings.themeVersion != appliedThemeVersion) {
            recreate()
            return
        }
        applyWindowBehaviour()
        binding.layoutWorkingArea.reloadPreferences()
        renderStatus(networkService.usingUdp.value, networkService.rtt.value)
        if (!isEditMode && !layoutManager.hasLayout(currentLayoutName ?: "")) {
            currentLayoutName = layoutManager.getAllLayoutNames().firstOrNull()
        }
        if (!isEditMode) currentLayoutName?.let { switchLayout(it, hint = false) }
        // the gyro pointer may have kept running in the background (optional): show its real state again
        binding.layoutWorkingArea.syncGyroState()
        if (!offline) networkService.keepMotionWarm(true)
    }

    override fun onPause() {
        networkService.keepMotionWarm(false)
        // leaving the app (home, lock, another app): the gyro pointer stops unless the user allowed it to run on
        if (!settings.gyroInBackground) binding.layoutWorkingArea.stopGyro()
        super.onPause()
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        tipsDialog?.dismiss()
        super.onDestroy()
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

    // ================================================================== connection

    private fun observeConnection() {
        lifecycleScope.launch {
            combine(networkService.usingUdp, networkService.rtt) { udp, rtt -> udp to rtt }
                .collect { (udp, rtt) -> renderStatus(udp, rtt) }
        }
        lifecycleScope.launch {
            networkService.messages.collect { line ->
                try {
                    val packet = gson.fromJson(line, Map::class.java)
                    if (packet["Type"] == "system" && packet["Action"] == "disconnect") {
                        Toast.makeText(this@ControlActivity, systemMessage(packet["Message"] as? String), Toast.LENGTH_SHORT).show()
                        finish()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Hosts and the network layer report in English; known messages are shown in the app language. */
    private fun systemMessage(message: String?): String = when {
        message == null -> ""
        message == "Connection lost" -> getString(R.string.msg_connection_lost)
        message.startsWith("Server closed") || message.startsWith("Server is shutting") -> getString(R.string.msg_host_closed)
        message.startsWith("Forcefully disconnected") -> getString(R.string.msg_kicked)
        else -> message
    }

    private fun renderStatus(udp: Boolean, rtt: Int) {
        val text = when {
            offline -> getString(R.string.offline)
            udp && rtt >= 0 -> "UDP · $rtt ms"
            udp -> "UDP"
            else -> "TCP"
        }
        header.setStatus(text, visible = !isEditMode && (offline || settings.showLatency))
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

    private fun handleBack() {
        when {
            editor.isVisible -> editor.hide()
            isEditMode -> requestLeaveEdit()
            offline -> finish()
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPress < 2000) disconnectAndExit()
                else {
                    lastBackPress = now
                    Toast.makeText(this, R.string.press_back_again, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ================================================================== layouts

    /** @param direction +1 / -1 slides the layout in from the right / left, 0 swaps without animation */
    private fun switchLayout(name: String, hint: Boolean = true, direction: Int = 0) {
        val layout = layoutManager.loadLayout(name) ?: return
        // another layout: its gyro widget (if any) starts off, the pointer of the old one must not keep moving
        if (name != currentLayoutName) binding.layoutWorkingArea.stopGyro()
        currentLayoutName = name
        settings.selectedLayout = name
        header.setLayoutName(name, direction)
        if (hint) showLayoutHint(name)

        val grid = binding.layoutWorkingArea
        if (direction != 0 && !isEditMode && grid.isLaidOut) {
            Animations.swapContent(grid, direction) { grid.setLayout(layout, resetState = true) }
        } else {
            grid.setLayout(layout, resetState = true)
        }
    }

    /** Swipe gesture: +1 next, -1 previous (wraps around). */
    private fun cycleLayout(direction: Int) {
        val names = layoutManager.getAllLayoutNames()
        if (names.size < 2) return
        val index = names.indexOf(currentLayoutName).coerceAtLeast(0)
        val target = names[(index + direction + names.size) % names.size]
        if (settings.haptics) binding.root.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        switchLayout(target, direction = direction)
    }

    private fun showLayoutHint(name: String, counter: Boolean = true) {
        val names = layoutManager.getAllLayoutNames()
        val position = names.indexOf(name) + 1
        binding.txtLayoutHint.text = if (counter && names.size > 1) "$name  ($position/${names.size})" else name
        binding.txtLayoutHint.animate().cancel()
        binding.txtLayoutHint.alpha = 1f
        binding.txtLayoutHint.animate().alpha(0f).setStartDelay(900).setDuration(350).start()
    }

    private fun rerenderEditedLayout() {
        binding.layoutWorkingArea.getLayoutData()?.let { layout ->
            layout.controls.sortBy { it.zIndex }
            binding.layoutWorkingArea.setLayout(layout, resetState = false)
        }
    }

    // ================================================================== header callbacks

    override fun onBackClicked() = handleBack()

    override fun onLayoutNameClicked() {
        LayoutPickerSheet.show(
            context = this,
            names = layoutManager.getAllLayoutNames(),
            current = currentLayoutName,
            swipeHint = settings.swipeLayouts,
            onPick = { picked ->
                if (picked != currentLayoutName) {
                    val names = layoutManager.getAllLayoutNames()
                    switchLayout(picked, direction = if (names.indexOf(picked) > names.indexOf(currentLayoutName)) 1 else -1)
                }
            },
            onNew = { showNewLayoutDialog() },
            onEdit = { editLayout(it) },
            onDelete = { confirmDeleteLayout(it) }
        )
    }

    override fun onTipsClicked() = showTips(firstRun = false)
    override fun onEditClicked() = setEditMode(true)
    override fun onSettingsClicked() {
        binding.layoutWorkingArea.stopGyro()
        ScreenTransitions.start(this, Intent(this, SettingsActivity::class.java))
    }
    override fun onLayoutSwiped(direction: Int) = cycleLayout(direction)
    override fun onCancelEdit() = requestLeaveEdit()
    override fun onSaveEdit() = saveEdit()

    override fun onWidgetProperties() {
        val layout = binding.layoutWorkingArea.getLayoutData() ?: return
        binding.layoutWorkingArea.getSelectedControl()?.let { editor.show(it, layout.gridWidth, layout.gridHeight) }
    }

    override fun onAddWidget() {
        val layout = binding.layoutWorkingArea.getLayoutData() ?: return
        val control = ControlElement(
            id = "btn_${System.currentTimeMillis()}",
            name = "",
            x = 0, y = 0,
            width = minOf(2, layout.gridWidth), height = minOf(2, layout.gridHeight),
            action = "key_press",
            payload = gson.toJson(mapOf("Key" to "A"))
        )
        layout.controls.add(control)
        rerenderEditedLayout()
        binding.layoutWorkingArea.reselectById(control.id)
        header.setWidgetSelected(true)
    }

    /** Edit mode, middle bubble "layout settings": rename, grid size, delete as large rows in a sheet. */
    override fun onLayoutSettings() {
        val layout = binding.layoutWorkingArea.getLayoutData() ?: return
        ActionSheet.show(
            context = this,
            title = layout.name,
            actions = listOf(
                SheetAction(getString(R.string.rename_layout), icon = R.drawable.ic_rename) { renameLayout() },
                SheetAction(getString(R.string.grid_size), getString(R.string.grid_cells, layout.gridWidth, layout.gridHeight), R.drawable.ic_grid_size) { changeGridSize() },
                SheetAction(getString(R.string.delete_layout), icon = R.drawable.ic_delete, destructive = true) {
                    confirmDeleteLayout(editOriginalName ?: layout.name)
                }
            )
        )
    }

    private fun renameLayout() {
        val layout = binding.layoutWorkingArea.getLayoutData() ?: return
        val others = layoutManager.getAllLayoutNames().filter { it != editOriginalName }
        LayoutDialogs.rename(this, layout.name, others) { newName ->
            layout.name = newName // applied for real on Save
            showLayoutHint(getString(R.string.editing_layout, newName), counter = false)
        }
    }

    private fun changeGridSize() {
        val layout = binding.layoutWorkingArea.getLayoutData() ?: return
        editor.hide()
        LayoutDialogs.gridSize(this, layout.gridWidth, layout.gridHeight) { columns, rows ->
            binding.layoutWorkingArea.clearSelection()
            layout.resizeGrid(columns, rows)
            rerenderEditedLayout()
        }
    }

    /** Quick action from the layout sheet: switch to the layout and start editing it. */
    private fun editLayout(name: String) {
        if (name != currentLayoutName) switchLayout(name, hint = false)
        setEditMode(true)
    }

    private fun confirmDeleteLayout(name: String) {
        activeDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_layout)
            .setMessage(getString(R.string.delete_layout_message, name))
            .setPositiveButton(R.string.delete) { _, _ ->
                layoutManager.deleteLayout(name)
                if (isEditMode && name == editOriginalName) setEditMode(false, reload = false)
                if (name == currentLayoutName) {
                    val next = layoutManager.getAllLayoutNames().firstOrNull()
                        ?: run { layoutManager.createDefaultLayouts(); layoutManager.getAllLayoutNames().first() }
                    switchLayout(next)
                }
                Toast.makeText(this, R.string.layout_deleted, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showTips(firstRun: Boolean) {
        if (tipsDialog?.isShowing == true) return
        binding.layoutWorkingArea.stopGyro()
        tipsDialog = TipsDialog.show(this, firstRun) { if (firstRun) settings.tipsSeen = true }
    }

    private fun showNewLayoutDialog() {
        LayoutDialogs.newLayout(this, layoutManager.getAllLayoutNames()) { name, columns, rows ->
            val layout = LayoutData(name = name, gridWidth = columns, gridHeight = rows)
            layoutManager.saveLayout(layout)
            switchLayout(name, hint = false)
            setEditMode(true) // an empty layout is only useful in edit mode
        }
    }

    // ================================================================== edit mode

    private fun setEditMode(enabled: Boolean, reload: Boolean = true) {
        isEditMode = enabled
        binding.layoutWorkingArea.isEditMode = enabled
        editor.hide()

        // entering: work on a fresh copy; leaving: reload the saved version (drops unsaved visual changes)
        if (reload) currentLayoutName?.let { name ->
            layoutManager.loadLayout(name)?.let { binding.layoutWorkingArea.setLayout(it, resetState = enabled) }
        }
        editOriginalName = if (enabled) currentLayoutName else null
        editSnapshot = if (enabled) gson.toJson(binding.layoutWorkingArea.getLayoutData()) else null

        header.setEditMode(enabled)
        header.setWidgetSelected(false)
        if (enabled) showLayoutHint(getString(R.string.editing_layout, currentLayoutName ?: ""), counter = false)
        renderStatus(networkService.usingUdp.value, networkService.rtt.value)
    }

    private fun hasUnsavedChanges() = gson.toJson(binding.layoutWorkingArea.getLayoutData()) != editSnapshot

    /** Leaving edit mode: only ask when there is something to lose. */
    private fun requestLeaveEdit() {
        if (!hasUnsavedChanges()) {
            setEditMode(false)
            return
        }
        activeDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.discard_changes)
            .setMessage(R.string.discard_message)
            .setPositiveButton(R.string.discard) { _, _ -> setEditMode(false) }
            .setNegativeButton(R.string.keep_editing, null)
            .show()
    }

    private fun saveEdit() {
        val layout = binding.layoutWorkingArea.getLayoutData() ?: return
        val original = editOriginalName
        if (original != null && original != layout.name) {
            // rename first (also keeps the layout's position in the list), then store the content
            val newName = layout.name
            layout.name = original
            if (layoutManager.renameLayout(original, newName)) {
                layout.name = newName
                currentLayoutName = newName
                settings.selectedLayout = newName
            } else {
                Toast.makeText(this, R.string.rename_failed, Toast.LENGTH_LONG).show()
            }
        }
        layoutManager.saveLayout(layout)
        header.setLayoutName(layout.name)
        setEditMode(false, reload = false)
        Snackbar.make(binding.root, R.string.layout_saved, Snackbar.LENGTH_SHORT).show()
    }

    override fun finish() {
        super.finish()
        ScreenTransitions.back(this)
    }
}
