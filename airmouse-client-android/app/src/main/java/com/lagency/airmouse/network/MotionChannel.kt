package com.lagency.airmouse.network

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Sends cursor motion to the host.
 *
 *  - Samples are queued by the UI thread (cheap) and sent by a dedicated thread, in order.
 *  - Each sample carries CUMULATIVE fixed-point counters (1/256 px) and its own timestamp,
 *    so the host can replay the exact trajectory and a lost datagram costs nothing.
 *  - If the UDP handshake never completes (firewall) motion falls back to TCP deltas.
 */
internal class MotionChannel(
    private val tcpPost: (action: String, payload: String) -> Unit,
    private val tcpPing: () -> Unit,
    private val onRtt: (Int) -> Unit,
    private val onTransport: (udp: Boolean) -> Unit
) {
    private class Sample(val t: Int, val x: Int, val y: Int, val s: Int, val h: Int)

    private companion object {
        const val KEEP_WARM_MS = 40L
    }

    private val queue = LinkedBlockingQueue<Sample>()
    @Volatile private var running = false
    @Volatile private var udpReady = false

    /**
     * While the control screen is open an idle phone still sends a tiny "still here" sample every 40 ms (same
     * position, new time). Without it the Wi-Fi radio of the phone and the PC go to sleep between strokes, and the
     * first moments of the next stroke are late and bunched up (choppy cursor); the host also keeps its clock
     * estimate and jitter statistics warm. ~1 KB/s, only while the screen is visible.
     */
    @Volatile var keepWarm = false
    private var socket: DatagramSocket? = null
    private var sender: Thread? = null
    private var receiver: Thread? = null

    // Cumulative position, UI thread only (addSample is called from one thread at a time).
    private var accX = 0.0
    private var accY = 0.0
    private var accS = 0.0
    private var accH = 0.0

    // Sender-thread state
    private var seq = 0
    private var token = 0
    private var fbX = 0 // what has already been delivered through the TCP fallback
    private var fbY = 0
    private var fbS = 0
    private var fbH = 0

    fun start(host: InetAddress, udpPort: Int, token: Int) {
        stop()
        this.token = token
        running = true
        udpReady = false
        seq = 0
        accX = 0.0; accY = 0.0; accS = 0.0; accH = 0.0
        fbX = 0; fbY = 0; fbS = 0; fbH = 0
        queue.clear()

        if (udpPort > 0) {
            try {
                val s = DatagramSocket()
                s.connect(host, udpPort)
                // 0x10 = IPTOS_LOWDELAY
                try { s.trafficClass = 0x10 } catch (_: Exception) {}
                s.soTimeout = 0
                socket = s
                receiver = Thread({ receiveLoop(s) }, "airmouse-udp-rx").apply { isDaemon = true; start() }
            } catch (e: Exception) {
                e.printStackTrace()
                socket = null
            }
        }
        sender = Thread({ sendLoop() }, "airmouse-motion-tx").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        udpReady = false
        sender?.interrupt()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        sender = null
        receiver = null
        queue.clear()
    }

    /** UI thread. Never blocks. */
    fun addSample(timeMs: Int, dx: Float, dy: Float, scroll: Float, hscroll: Float) {
        if (!running) return
        accX += dx; accY += dy; accS += scroll; accH += hscroll
        queue.offer(
            Sample(
                timeMs,
                (accX * 256.0).roundToInt(),
                (accY * 256.0).roundToInt(),
                (accS * 256.0).roundToInt(),
                (accH * 256.0).roundToInt()
            )
        )
    }

    // ---------------------------------------------------------------- sender

    private fun sendLoop() {
        val motion = ByteBuffer.allocate(Wire.MOTION_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        var lastPing = 0L
        var lastTcpPing = 0L
        var lastHello = 0L
        var reportedUdp: Boolean? = null

        while (running) {
            val warm = keepWarm && udpReady
            val first = try {
                queue.poll(if (warm) KEEP_WARM_MS else 250L, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            }

            val now = System.nanoTime() / 1_000_000L

            // housekeeping: handshake retries, RTT ping, TCP keep-alive
            if (!udpReady && socket != null && now - lastHello > 400) {
                lastHello = now
                sendHello()
            }
            if (udpReady && now - lastPing > 1000) {
                lastPing = now
                sendPing()
            }
            if (now - lastTcpPing > 4000) {
                lastTcpPing = now
                tcpPing()
            }
            if (reportedUdp != udpReady) {
                reportedUdp = udpReady
                onTransport(udpReady)
            }

            if (first == null) {
                if (warm) sendMotionPacket(motion, Sample(MotionClock.nowMs(), fbX, fbY, fbS, fbH))
                continue
            }

            var sample: Sample? = first
            var last: Sample = first
            var batched = 0
            while (sample != null) {
                if (udpReady) {
                    sendMotionPacket(motion, sample)
                }
                last = sample
                batched++
                sample = if (batched < 64) queue.poll() else null
            }

            if (!udpReady) {
                // TCP fallback: one coalesced delta per wake-up
                val dx = (last.x - fbX) / 256
                val dy = (last.y - fbY) / 256
                val ds = (last.s - fbS) / 256
                val dh = (last.h - fbH) / 256
                if (dx != 0 || dy != 0) {
                    fbX += dx * 256; fbY += dy * 256
                    tcpPost("mouse_move", "{\"DX\":$dx,\"DY\":$dy}")
                }
                if (ds != 0) {
                    fbS += ds * 256
                    tcpPost("mouse_scroll", "{\"Scroll\":$ds}")
                }
                if (dh != 0) {
                    fbH += dh * 256
                    tcpPost("mouse_hscroll", "{\"Scroll\":$dh}")
                }
            } else {
                // keep fallback counters aligned so a later switch back does not replay old motion
                fbX = last.x; fbY = last.y; fbS = last.s; fbH = last.h
            }
        }
    }

    private fun sendMotionPacket(buf: ByteBuffer, s: Sample) {
        val sock = socket ?: return
        buf.clear()
        buf.put('A'.code.toByte()).put('M'.code.toByte()).put(Wire.TYPE_MOTION).put(0.toByte())
        buf.putInt(token).putInt(seq++).putInt(s.t).putInt(s.x).putInt(s.y).putInt(s.s).putInt(s.h)
        try {
            sock.send(DatagramPacket(buf.array(), Wire.MOTION_SIZE))
        } catch (e: Exception) {
            if (running) udpReady = false // fall back to TCP until the next successful handshake
        }
    }

    private fun sendHello() {
        val sock = socket ?: return
        val b = Wire.buffer(Wire.HELLO_SIZE, Wire.TYPE_HELLO)
        b.putInt(token)
        try { sock.send(DatagramPacket(b.array(), Wire.HELLO_SIZE)) } catch (_: Exception) {}
    }

    private fun sendPing() {
        val sock = socket ?: return
        val b = Wire.buffer(Wire.PING_SIZE, Wire.TYPE_PING)
        b.putInt(token).putInt(MotionClock.nowMs())
        try { sock.send(DatagramPacket(b.array(), Wire.PING_SIZE)) } catch (_: Exception) {}
    }

    // -------------------------------------------------------------- receiver

    private fun receiveLoop(sock: DatagramSocket) {
        val data = ByteArray(64)
        val packet = DatagramPacket(data, data.size)
        while (running) {
            try {
                packet.length = data.size
                sock.receive(packet)
            } catch (_: Exception) {
                break
            }
            if (!Wire.isValid(data, packet.length)) continue
            when (data[2]) {
                Wire.TYPE_ACK -> udpReady = true
                Wire.TYPE_PONG -> if (packet.length >= Wire.PING_SIZE) {
                    val echo = ByteBuffer.wrap(data, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val rtt = MotionClock.nowMs() - echo
                    if (rtt in 0..5000) onRtt(rtt)
                }
            }
        }
    }
}
