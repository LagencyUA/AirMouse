package com.lagency.airmouse.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue

/**
 * TCP control channel.
 *
 * All writes go through ONE thread and one queue, so packets leave in exactly the order they were posted.
 * (The old code launched a coroutine per packet, which let a button-up overtake its button-down.)
 * TCP_NODELAY is on, queued packets are coalesced into a single write.
 *
 * After the login [enableEncryption] switches the channel to AES-GCM: lines posted from then on are encrypted
 * by the writer thread (in send order, which is what the message counter needs), lines read are decrypted.
 */
class TcpClientManager {
    private var socket: Socket? = null
    private var input: BufferedReader? = null
    private var out: OutputStream? = null
    private var writer: Thread? = null
    private class Outgoing(val line: String, val encrypt: Boolean)

    private val queue = LinkedBlockingQueue<Outgoing>()
    private val poison = Outgoing("", false)
    @Volatile private var closed = true
    @Volatile private var channel: SecureChannel? = null

    var remoteAddress: java.net.InetAddress? = null
        private set

    suspend fun connect(ip: String, port: Int = 5000): Boolean = withContext(Dispatchers.IO) {
        try {
            disconnectBlocking()
            val s = Socket()
            s.tcpNoDelay = true
            s.keepAlive = true
            try { s.trafficClass = 0x10 } catch (_: Exception) {}
            s.connect(InetSocketAddress(ip, port), 4000)
            socket = s
            remoteAddress = s.inetAddress
            out = s.getOutputStream()
            input = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            closed = false
            channel = null
            queue.clear()
            writer = Thread({ writeLoop() }, "airmouse-tcp-tx").apply { isDaemon = true; start() }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /** Queue one JSON line. Never blocks. It is encrypted when the channel is encrypted at the time of the call. */
    fun post(line: String) {
        if (closed) return
        queue.offer(Outgoing(line, channel != null))
    }

    /** From now on everything posted is encrypted and everything read is decrypted. */
    internal fun enableEncryption(secure: SecureChannel) {
        channel = secure
    }

    private fun writeLoop() {
        val buffer = ByteArrayOutputStream(512)
        try {
            while (!closed) {
                val first = queue.take()
                if (first === poison) break
                buffer.reset()
                buffer.write(encode(first))
                while (true) {
                    val more = queue.poll() ?: break
                    if (more === poison) return
                    buffer.write(encode(more))
                }
                val o = out ?: break
                o.write(buffer.toByteArray())
                o.flush()
            }
        } catch (e: Exception) {
            if (!closed) e.printStackTrace()
        }
    }

    private fun encode(item: Outgoing): ByteArray {
        val text = if (item.encrypt) channel?.encrypt(item.line) ?: item.line else item.line
        return (text + "\n").toByteArray(Charsets.UTF_8)
    }

    /** One line as it came over the wire (the login happens before the encryption starts). */
    suspend fun readRaw(): String? = withContext(Dispatchers.IO) {
        try {
            input?.readLine()
        } catch (e: Exception) {
            null
        }
    }

    /** One message; null when the connection ended or a message could not be decrypted (tampered). */
    suspend fun read(): String? {
        val line = readRaw() ?: return null
        val secure = channel ?: return line
        return secure.decrypt(line)
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) { disconnectBlocking() }

    private fun disconnectBlocking() {
        closed = true
        queue.offer(poison)
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        out = null
        input = null
        writer = null
        channel = null
    }

    fun isConnected(): Boolean {
        val s = socket
        return !closed && s != null && s.isConnected && !s.isClosed
    }
}
