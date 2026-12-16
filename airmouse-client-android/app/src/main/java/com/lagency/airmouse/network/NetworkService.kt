package com.lagency.airmouse.network

import android.content.Context
import android.net.wifi.WifiManager
import com.google.gson.Gson
import com.lagency.airmouse.models.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

class NetworkService : InputSink {
    private val client = TcpClientManager()
    private val gson = Gson()
    private var isIntentionalDisconnect = false
    private var wifiLock: WifiManager.WifiLock? = null

    private val motion = MotionChannel(
        tcpPost = { action, payload -> post(action, payload) },
        tcpPing = { client.post("{\"Type\":\"system\",\"Action\":\"ping\"}") },
        onRtt = { _rtt.value = it },
        onTransport = { udp -> _usingUdp.value = udp; if (!udp) _rtt.value = -1 }
    )

    // The reader lives here, not in an Activity: rotating / re-theming the control screen must not restart it.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    private val _rtt = MutableStateFlow(-1)
    /** Round-trip time of the UDP channel in ms, -1 while unknown / TCP fallback. */
    val rtt: StateFlow<Int> = _rtt

    private val _usingUdp = MutableStateFlow(false)
    val usingUdp: StateFlow<Boolean> = _usingUdp

    private val _connected = MutableStateFlow(false)
    /** True from a successful login until the connection ends (for any reason). */
    val connected: StateFlow<Boolean> = _connected

    var hostName: String? = null
        private set

    suspend fun connect(context: Context, ip: String, port: Int): Boolean {
        isIntentionalDisconnect = false
        val ok = client.connect(ip, port)
        if (ok) acquireWifiLock(context)
        return ok
    }

    /**
     * Encrypted login, see SecureChannel.kt: the PIN is never sent, it only decides whether the keys of the phone
     * and the host match. Returns null when the host did not answer or did not speak this protocol
     * (an AirMouse Host older than 1.3.0 just closes the connection).
     */
    suspend fun authenticate(pin: String, deviceName: String): AuthResponse? {
        val key = AuthCrypto.newKey()
        val clientNonce = AuthCrypto.newNonce()
        client.post(
            gson.toJson(
                AuthHelloPacket(DeviceName = deviceName, ClientPub = key.publicKey.b64(), ClientNonce = clientNonce.b64())
            )
        )

        val challengeLine = client.readRaw() ?: return null
        val challenge = parse(challengeLine, AuthChallenge::class.java) ?: return null
        if (challenge.Type != "auth_challenge") {
            // the host refused before the key exchange (busy, locked out, encryption required)
            return parse(challengeLine, AuthResponse::class.java)
        }
        val serverPub = challenge.ServerPub?.let { decodeB64(it) } ?: return null
        val serverNonce = challenge.ServerNonce?.let { decodeB64(it) } ?: return null

        val keys = withContext(Dispatchers.Default) {
            try {
                val transcript = AuthCrypto.transcript(key.publicKey, serverPub, clientNonce, serverNonce, deviceName)
                AuthCrypto.derive(AuthCrypto.sharedSecret(key.privateKey, serverPub), pin, transcript)
            } catch (e: Exception) {
                null
            }
        } ?: return null
        client.post(gson.toJson(AuthProofPacket(Proof = keys.clientProof.b64())))

        // a refusal is plain text, a success is encrypted with the key only the right host can derive
        val line = client.readRaw() ?: return null
        val secure = SecureChannel(keys.clientToHost, keys.hostToClient)
        val json = if (line.startsWith("{")) line else (secure.decrypt(line) ?: return null)
        val parsed = parse(json, AuthResponse::class.java) ?: return null

        if (parsed.Success) {
            client.enableEncryption(secure)
            _connected.value = true
            hostName = parsed.HostName
            val address = client.remoteAddress
            if (address != null) {
                motion.start(address, parsed.UdpPort, parsed.Token.toInt())
            }
            ensureListening()
        }
        return parsed
    }

    private fun <T> parse(json: String, type: Class<T>): T? = try {
        gson.fromJson(json, type)
    } catch (e: Exception) {
        null
    }

    private fun decodeB64(text: String): ByteArray? = try {
        text.fromB64()
    } catch (e: IllegalArgumentException) {
        null
    }

    // ---- InputSink ----------------------------------------------------------------------

    /** The control screen is visible (true) or not (false): see [MotionChannel.keepWarm]. */
    fun keepMotionWarm(on: Boolean) {
        motion.keepWarm = on
    }

    override fun sendMotion(timeMs: Int, dx: Float, dy: Float, scroll: Float, hscroll: Float) {
        motion.addSample(timeMs, dx, dy, scroll, hscroll)
    }

    override fun post(action: String, payload: String) {
        client.post(gson.toJson(InputPacket(Action = action, Payload = payload)))
    }

    // -------------------------------------------------------------------------------------

    /** Kept for callers that already run inside a coroutine. */
    suspend fun sendInput(action: String, payloadJson: String): Boolean {
        post(action, payloadJson)
        return client.isConnected()
    }

    suspend fun sendSystemAction(action: String, message: String? = null): Boolean {
        if (action == "disconnect") isIntentionalDisconnect = true
        client.post(gson.toJson(SystemPacket(Action = action, Message = message)))
        return client.isConnected()
    }

    suspend fun disconnect() {
        isIntentionalDisconnect = true
        _connected.value = false
        motion.stop()
        _rtt.value = -1
        _usingUdp.value = false
        releaseWifiLock()
        client.disconnect()
    }

    fun isConnected(): Boolean = client.isConnected()

    private fun ensureListening() {
        if (listenJob?.isActive == true) return
        listenJob = scope.launch { listenLoop() }
    }

    private suspend fun listenLoop() {
        try {
            while (client.isConnected()) {
                val line = client.read()
                if (line != null) {
                    _messages.emit(line)
                    try {
                        val map = gson.fromJson(line, Map::class.java)
                        if (map["Type"] == "system" && map["Action"] == "disconnect") {
                            isIntentionalDisconnect = true
                        }
                    } catch (e: Exception) {}
                } else {
                    if (!isIntentionalDisconnect) emitLost()
                    break
                }
            }
        } catch (e: Exception) {
            if (!isIntentionalDisconnect) emitLost()
        } finally {
            _connected.value = false
            motion.stop()
            releaseWifiLock()
        }
    }

    /** Tells the open screens (control screen) that the connection was ended locally, e.g. from the notification. */
    suspend fun announceDisconnected(message: String) {
        _messages.emit(gson.toJson(mapOf("Type" to "system", "Action" to "disconnect", "Message" to message)))
    }

    private suspend fun emitLost() {
        _messages.emit(gson.toJson(mapOf("Type" to "system", "Action" to "disconnect", "Message" to "Connection lost")))
    }

    // Wi-Fi power saving adds 10-100 ms of random latency; a low-latency lock turns it off while connected.
    @Suppress("DEPRECATION")
    private fun acquireWifiLock(context: Context) {
        try {
            releaseWifiLock()
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (android.os.Build.VERSION.SDK_INT >= 29)
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = wifi.createWifiLock(mode, "airmouse:motion").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseWifiLock() {
        try { wifiLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wifiLock = null
    }
}
