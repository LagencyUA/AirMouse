package com.lagency.airmouse

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.lagency.airmouse.data.SettingsManager
import com.lagency.airmouse.databinding.ActivityConnectBinding
import com.lagency.airmouse.network.ConnectionHolder
import com.lagency.airmouse.network.DiscoveredHost
import com.lagency.airmouse.network.HostDiscovery
import com.lagency.airmouse.ui.ThemeManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ConnectActivity : AppCompatActivity() {
    private lateinit var binding: ActivityConnectBinding
    private lateinit var settingsManager: SettingsManager
    private val networkService = ConnectionHolder.networkService
    private var scanJob: Job? = null
    private var appliedThemeVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedThemeVersion = ThemeManager.apply(this)
        binding = ActivityConnectBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.edgeToEdge(this, binding.root)

        settingsManager = SettingsManager(this)

        binding.ipInput.setText(settingsManager.serverIp ?: "")
        binding.portInput.setText(settingsManager.serverPort.toString())

        binding.connectButton.setOnClickListener { attemptConnect() }
        binding.pinInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                attemptConnect()
                true
            } else false
        }
        binding.btnScan.setOnClickListener { scan() }
        binding.btnOfflineLayouts.setOnClickListener {
            startActivity(ControlActivity.intent(this, offline = true))
        }
        binding.btnConnectSettings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }

        // Most of the time the IP is already known: go straight to the PIN.
        if (!settingsManager.serverIp.isNullOrEmpty()) binding.pinInput.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (SettingsManager(this).themeVersion != appliedThemeVersion) {
            recreate()
            return
        }
        if (networkService.isConnected()) {
            setStatus("Connected")
        } else {
            setStatus("Disconnected")
            scan()
        }
    }

    override fun onPause() {
        scanJob?.cancel()
        super.onPause()
    }

    private fun attemptConnect() {
        val ip = binding.ipInput.text.toString().trim()
        val pin = binding.pinInput.text.toString().trim()

        if (ip.isEmpty() || pin.isEmpty()) {
            setStatus(if (ip.isEmpty()) "Enter the computer's IP (or tap a computer above)" else "Enter the PIN from the host's tray menu")
            if (ip.isEmpty()) binding.ipInput.requestFocus() else binding.pinInput.requestFocus()
            return
        }

        val port = binding.portInput.text.toString().trim().toIntOrNull() ?: 5000
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(binding.root.windowToken, 0)
        connectToServer(ip, port, pin)
    }

    private fun scan() {
        scanJob?.cancel()
        val port = binding.portInput.text.toString().trim().toIntOrNull() ?: settingsManager.serverPort
        binding.txtNoHosts.visibility = View.VISIBLE
        binding.txtNoHosts.text = "Looking for computers running AirMouse Host…"
        binding.btnScan.isEnabled = false

        scanJob = lifecycleScope.launch {
            val hosts = HostDiscovery.scan(this@ConnectActivity, port)
            binding.btnScan.isEnabled = true
            showHosts(hosts)
        }
    }

    private fun showHosts(hosts: List<DiscoveredHost>) {
        binding.chipHosts.removeAllViews()
        if (hosts.isEmpty()) {
            binding.txtNoHosts.visibility = View.VISIBLE
            binding.txtNoHosts.text = "None found. Enter the IP manually (firewall or guest Wi-Fi can hide hosts)."
            return
        }
        binding.txtNoHosts.visibility = View.GONE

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

    private fun setStatus(text: String) {
        binding.statusText.text = text
    }

    private fun setBusy(busy: Boolean) {
        binding.connectButton.isEnabled = !busy
        binding.progress.visibility = if (busy) View.VISIBLE else View.INVISIBLE
    }

    private fun connectToServer(ip: String, port: Int, pin: String) {
        lifecycleScope.launch {
            setBusy(true)
            setStatus("Connecting to $ip:$port…")

            val connected = networkService.connect(applicationContext, ip, port)
            if (connected) {
                setStatus("Authenticating…")

                val response = networkService.authenticate(pin, Build.MODEL)
                if (response != null) {
                    if (response.Success) {
                        settingsManager.serverIp = ip
                        settingsManager.serverPort = port
                        binding.pinInput.setText("")
                        setStatus("Connected")
                        startActivity(ControlActivity.intent(this@ConnectActivity, offline = false))
                    } else {
                        setStatus("Could not connect: ${response.Message}")
                        networkService.disconnect()
                    }
                } else {
                    setStatus("No response from the computer")
                    networkService.disconnect()
                }
            } else {
                setStatus("Connection failed. Is AirMouse Host running and on the same Wi-Fi?")
            }
            setBusy(false)
        }
    }
}
