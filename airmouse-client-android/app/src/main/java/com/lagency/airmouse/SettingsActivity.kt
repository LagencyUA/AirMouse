package com.lagency.airmouse

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lagency.airmouse.data.LayoutManager
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.databinding.ActivitySettingsBinding
import com.lagency.airmouse.ui.Accent
import com.lagency.airmouse.ui.AppLocale
import com.lagency.airmouse.ui.ScreenTransitions
import com.lagency.airmouse.ui.dialogs.LayoutTransferDialogs
import com.lagency.airmouse.ui.ThemeManager
import com.lagency.airmouse.ui.widget.ToggleButtons
import com.lagency.airmouse.util.Links

class SettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var layoutManager: LayoutManager
    private lateinit var settings: SettingsManager

    private var pendingExportNames: List<String> = emptyList()

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            try {
                contentResolver.openOutputStream(it)?.use { stream ->
                    stream.write(layoutManager.getExportJson(pendingExportNames).toByteArray())
                }
                Toast.makeText(this, R.string.export_done, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, getString(R.string.export_failed, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            try {
                val json = contentResolver.openInputStream(it)?.use { stream -> stream.bufferedReader().readText() }
                val imported = json?.let { text -> layoutManager.parseImport(text) }
                if (imported == null) {
                    Toast.makeText(this, R.string.import_invalid, Toast.LENGTH_SHORT).show()
                } else {
                    val current = layoutManager.getAllLayoutNames().mapNotNull { name -> layoutManager.loadLayout(name) }
                    LayoutTransferDialogs.importPlan(this, imported, current) { plan, replaceAll ->
                        val (added, overwritten) = layoutManager.applyImport(plan, replaceAll)
                        val message = if (replaceAll) getString(R.string.import_done_replace, added)
                        else getString(R.string.import_done, added, overwritten)
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(this, getString(R.string.import_failed, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.apply(this)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.edgeToEdge(this, binding.root)

        layoutManager = LayoutManager.getInstance(this)
        settings = SettingsManager(this)

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        setupAppearance()
        setupLanguage()
        setupBehaviour()
        setupLayouts()

        binding.txtVersion.text = getString(R.string.about_version, Links.versionName(this))
        binding.btnGithub.setOnClickListener { Links.open(this, Links.GITHUB_URL) }
    }

    // ---------------------------------------------------------------- appearance

    private fun setupAppearance() {
        val checked = when (settings.themeMode) {
            1 -> R.id.btnThemeLight
            2 -> R.id.btnThemeDark
            else -> R.id.btnThemeSystem
        }
        ToggleButtons.relax(binding.toggleTheme)
        ToggleButtons.relax(binding.toggleLanguage)
        binding.toggleTheme.check(checked)
        binding.toggleTheme.addOnButtonCheckedListener { _, id, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val mode = when (id) {
                R.id.btnThemeLight -> 1
                R.id.btnThemeDark -> 2
                else -> 0
            }
            if (mode != settings.themeMode) {
                settings.themeMode = mode
                ThemeManager.notifyChanged(this)
                ThemeManager.applyNightMode(this) // recreates the visible activity by itself
            }
        }

        buildAccentSwatches()

        binding.switchAmoled.isChecked = settings.amoled
        binding.switchAmoled.setOnCheckedChangeListener { _, on ->
            settings.amoled = on
            ThemeManager.notifyChanged(this)
            recreate()
        }
    }

    private fun buildAccentSwatches() {
        val container = binding.accentContainer
        container.removeAllViews()
        val d = resources.displayMetrics.density
        val size = (44 * d).toInt()
        val current = Accent.fromKey(settings.accent)
        val ringColor = ThemeManager.color(this, com.google.android.material.R.attr.colorOnSurface)

        Accent.values().forEach { accent ->
            val selected = accent == current
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent.seed)
                    if (selected) setStroke((3 * d).toInt(), ringColor)
                }
            }
            val holder = FrameLayout(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(size, size).apply {
                    setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0)
                }
                setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
                contentDescription = getString(accent.titleRes)
                addView(dot, FrameLayout.LayoutParams(-1, -1))
                setOnClickListener {
                    if (accent != Accent.fromKey(settings.accent)) {
                        settings.accent = accent.key
                        ThemeManager.notifyChanged(this@SettingsActivity)
                        recreate()
                    }
                }
            }
            container.addView(holder)
        }
    }

    // ---------------------------------------------------------------- language

    private fun setupLanguage() {
        // Auto = follow the phone's language (English when the phone's language is not translated)
        binding.toggleLanguage.check(
            when (AppLocale.selected()) {
                "en" -> R.id.btnLangEn
                "uk" -> R.id.btnLangUk
                else -> R.id.btnLangAuto
            }
        )
        binding.toggleLanguage.addOnButtonCheckedListener { _, id, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val tag = when (id) {
                R.id.btnLangEn -> "en"
                R.id.btnLangUk -> "uk"
                else -> ""
            }
            if (tag != AppLocale.selected()) AppLocale.apply(tag) // the screens re-create themselves
        }
    }

    // ---------------------------------------------------------------- behaviour

    private fun setupBehaviour() {
        binding.switchHaptics.isChecked = settings.haptics
        binding.switchHaptics.setOnCheckedChangeListener { _, on -> settings.haptics = on }

        binding.switchNaturalScroll.isChecked = settings.naturalScroll
        binding.switchNaturalScroll.setOnCheckedChangeListener { _, on -> settings.naturalScroll = on }

        binding.sliderGap.value = settings.widgetGap.toFloat().coerceIn(0f, 8f)
        binding.txtGap.text = getString(R.string.widget_gap, settings.widgetGap)
        binding.sliderGap.addOnChangeListener { _, value, _ ->
            settings.widgetGap = value.toInt()
            binding.txtGap.text = getString(R.string.widget_gap, value.toInt())
        }

        binding.switchSwipe.isChecked = settings.swipeLayouts
        binding.switchSwipe.setOnCheckedChangeListener { _, on -> settings.swipeLayouts = on }

        binding.switchGyroBackground.isChecked = settings.gyroInBackground
        binding.switchGyroBackground.setOnCheckedChangeListener { _, on -> settings.gyroInBackground = on }

        binding.switchKeepAlive.isChecked = settings.keepConnectionAlive
        binding.switchKeepAlive.setOnCheckedChangeListener { _, on -> settings.keepConnectionAlive = on }
        binding.btnBattery.setOnClickListener { requestBatteryExemption() }

        binding.switchKeepOn.isChecked = settings.keepScreenOn
        binding.switchKeepOn.setOnCheckedChangeListener { _, on -> settings.keepScreenOn = on }

        binding.switchImmersive.isChecked = settings.immersive
        binding.switchImmersive.setOnCheckedChangeListener { _, on -> settings.immersive = on }

        binding.switchLatency.isChecked = settings.showLatency
        binding.switchLatency.setOnCheckedChangeListener { _, on -> settings.showLatency = on }

        val labels = listOf(R.string.accel_off, R.string.accel_low, R.string.accel_medium, R.string.accel_high).map { getString(it) }
        binding.sliderAccel.value = settings.acceleration.toFloat().coerceIn(0f, 3f)
        binding.txtAccel.text = getString(R.string.accel_label, labels[settings.acceleration.coerceIn(0, 3)])
        binding.sliderAccel.addOnChangeListener { _, value, _ ->
            val level = value.toInt().coerceIn(0, 3)
            settings.acceleration = level
            binding.txtAccel.text = getString(R.string.accel_label, labels[level])
        }
    }

    private fun requestBatteryExemption() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, R.string.battery_allowed, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    // ---------------------------------------------------------------- layouts

    private fun setupLayouts() {
        binding.btnExportLayouts.setOnClickListener {
            LayoutTransferDialogs.export(this, layoutManager.getAllLayoutNames()) { names ->
                pendingExportNames = names
                exportLauncher.launch("airmouse_layouts.json")
            }
        }
        binding.btnImportLayouts.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
        }
        binding.btnRestoreDefaults.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.restore_title)
                .setMessage(R.string.restore_message)
                .setPositiveButton(R.string.restore) { _, _ ->
                    layoutManager.restoreDefaults()
                    Toast.makeText(this, R.string.defaults_restored, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    override fun finish() {
        super.finish()
        ScreenTransitions.back(this)
    }
}
