package com.lagency.airmouse

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.databinding.ActivityConnectBinding
import com.lagency.airmouse.network.ConnectionHolder
import com.lagency.airmouse.network.DiscoveredHost
import com.lagency.airmouse.network.HostDiscovery
import com.lagency.airmouse.ui.Animations
import com.lagency.airmouse.ui.ScreenTransitions
import com.lagency.airmouse.util.Links
import com.lagency.airmouse.util.Versions
import com.lagency.airmouse.ui.ThemeManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ConnectActivity : AppCompatActivity() {
    private lateinit var binding: ActivityConnectBinding
    private lateinit var settingsManager: SettingsManager
    private val networkService = ConnectionHolder.networkService
    private var scanJob: Job? = null
    private var appliedThemeVersion = 0
    private var pendingConnect: (() -> Unit)? = null

    // Android 13+: the notification that keeps the connection alive needs a runtime permission.
    // The user may refuse; the connection works either way, we just continue.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingConnect?.invoke()
        pendingConnect = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedThemeVersion = ThemeManager.apply(this)
        binding = ActivityConnectBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.edgeToEdge(this, binding.root)

        settingsManager = SettingsManager(this)

        if (savedInstanceState == null) {
            val content = binding.connectContent
            Animations.staggerIn((0 until content.childCount).map { content.getChildAt(it) })
        }

        binding.txtConnectVersion.text = getString(R.string.about_version, Links.versionName(this))
        binding.btnConnectGithub.setOnClickListener { Links.open(this, Links.GITHUB_URL) }

        binding.ipInput.setText(settingsManager.serverIp ?: "")
        binding.portInput.setText(settingsManager.serverPort.toString())

        binding.connectButton.setOnClickListener { attemptConnect() }
        binding.pinInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                attemptConnect()
                true
            } else false
        }
        binding.btnScan.setOnClickListener { scan(userInitiated = true) }
        binding.btnOfflineLayouts.setOnClickListener {
            ScreenTransitions.start(this, ControlActivity.intent(this, offline = true))
        }
        binding.btnConnectSettings.setOnClickListener { ScreenTransitions.start(this, Intent(this, SettingsActivity::class.java)) }

        // Most of the time the IP is already known: go straight to the PIN.
        if (!settingsManager.serverIp.isNullOrEmpty()) binding.pinInput.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (SettingsManager(this).themeVersion != appliedThemeVersion) {
            recreate()
            return
        }
        if (!networkService.isConnected()) scan()
    }

    override fun onPause() {
        scanJob?.cancel()
        super.onPause()
    }

    private fun attemptConnect() {
        val ip = binding.ipInput.text.toString().trim()
        val pin = binding.pinInput.text.toString().trim()

        if (ip.isEmpty() || pin.isEmpty()) {
            toast(getString(if (ip.isEmpty()) R.string.enter_ip else R.string.enter_pin))
            if (ip.isEmpty()) binding.ipInput.requestFocus() else binding.pinInput.requestFocus()
            return
        }

        val port = binding.portInput.text.toString().trim().toIntOrNull() ?: 5000
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(binding.root.windowToken, 0)
        ensureNotificationPermission { connectToServer(ip, port, pin) }
    }

    private fun ensureNotificationPermission(then: () -> Unit) {
        val needed = Build.VERSION.SDK_INT >= 33 && settingsManager.keepConnectionAlive &&
            !settingsManager.notificationPermissionAsked &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needed) {
            settingsManager.notificationPermissionAsked = true
            pendingConnect = then
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            then()
        }
    }

    private fun scan(userInitiated: Boolean = false) {
        scanJob?.cancel()
        val port = binding.portInput.text.toString().trim().toIntOrNull() ?: settingsManager.serverPort
        binding.btnScan.isEnabled = false
        binding.btnScan.setText(R.string.scanning)

        scanJob = lifecycleScope.launch {
            val hosts = HostDiscovery.scan(this@ConnectActivity, port)
            binding.btnScan.isEnabled = true
            binding.btnScan.setText(R.string.scan)
            showHosts(hosts)
            if (hosts.isEmpty() && userInitiated) {
                toast(getString(R.string.no_hosts))
            }
        }
    }

    private fun showHosts(hosts: List<DiscoveredHost>) {
        binding.chipHosts.removeAllViews()
        if (hosts.isEmpty()) return

        hosts.forEach { host ->
            val chip = Chip(this).apply {
                text = if (host.busy) "${host.name} · in use" else host.name
                isCheckable = false
                setOnClickListener { selectHost(host) }
            }
            binding.chipHosts.addView(chip)
        }

        // Exactly one computer and nothing typed yet (or the same one): fill it in automatically.
        val current = binding.ipInput.text.toString().trim()
        if (hosts.size == 1 && (current.isEmpty() || current == hosts[0].ip)) selectHost(hosts[0], focusPin = current.isEmpty())
    }

    private fun selectHost(host: DiscoveredHost, focusPin: Boolean = true) {
        binding.ipInput.setText(host.ip)
        binding.portInput.setText(host.port.toString())
        if (focusPin) binding.pinInput.requestFocus()
    }

    /** The host answers in English; known messages are shown in the app language. */
    private fun hostMessage(message: String?): String = when {
        message == null -> ""
        message.equals("invalid pin", true) -> getString(R.string.err_invalid_pin)
        message.startsWith("another device") -> getString(R.string.err_busy)
        message.startsWith("too many attempts") -> getString(R.string.err_locked)
        message.startsWith("encryption required") -> getString(R.string.err_update_app)
        else -> message
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun setBusy(busy: Boolean) {
        binding.connectButton.isEnabled = !busy
        binding.progress.visibility = if (busy) View.VISIBLE else View.INVISIBLE
    }

    private fun connectToServer(ip: String, port: Int, pin: String) {
        lifecycleScope.launch {
            setBusy(true)

            val connected = networkService.connect(applicationContext, ip, port)
            if (connected) {
                val response = networkService.authenticate(pin, Build.MODEL)
                if (response != null) {
                    if (response.Success) {
                        settingsManager.serverIp = ip
                        settingsManager.serverPort = port
                        if (settingsManager.keepConnectionAlive) ConnectionService.start(applicationContext)
                        binding.pinInput.setText("")
                        if (Versions.isHostOutdated(response.HostVersion)) {
                            toast(getString(R.string.host_outdated, Versions.MIN_HOST_VERSION))
                        }
                        ScreenTransitions.start(this@ConnectActivity, ControlActivity.intent(this@ConnectActivity, offline = false))
                    } else {
                        toast(getString(R.string.connect_failed_msg, hostMessage(response.Message)))
                        networkService.disconnect()
                    }
                } else {
                    toast(getString(R.string.no_response))
                    networkService.disconnect()
                }
            } else {
                toast(getString(R.string.connection_failed))
            }
            setBusy(false)
        }
    }
}
