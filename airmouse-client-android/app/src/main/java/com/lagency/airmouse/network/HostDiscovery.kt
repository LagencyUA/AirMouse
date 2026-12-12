package com.lagency.airmouse.network

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DiscoveredHost(val name: String, val ip: String, val port: Int, val busy: Boolean)

/** Finds AirMouse hosts on the local network with a UDP broadcast (answered by the host's UDP socket). */
object HostDiscovery {

    suspend fun scan(context: Context, port: Int, timeoutMs: Int = 1200): List<DiscoveredHost> =
        withContext(Dispatchers.IO) {
            val found = LinkedHashMap<String, DiscoveredHost>()
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true; soTimeout = 250 }

                val request = Wire.buffer(4, Wire.TYPE_DISCOVER).array()
                for (target in broadcastTargets(context)) {
                    try { socket.send(DatagramPacket(request, request.size, target, port)) } catch (_: Exception) {}
                }

                val data = ByteArray(128)
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(data, data.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    if (!Wire.isValid(data, packet.length) || data[2] != Wire.TYPE_ANNOUNCE || packet.length < 8) continue
                    val bb = ByteBuffer.wrap(data, 4, 2).order(ByteOrder.LITTLE_ENDIAN)
                    val hostPort = bb.short.toInt() and 0xFFFF
                    val busy = data[6].toInt() != 0
                    val len = (data[7].toInt() and 0xFF).coerceAtMost(packet.length - 8)
                    val name = String(data, 8, len, Charsets.UTF_8)
                    val ip = packet.address.hostAddress ?: continue
                    found[ip] = DiscoveredHost(name, ip, hostPort, busy)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try { socket?.close() } catch (_: Exception) {}
            }
            found.values.toList()
        }

    @Suppress("DEPRECATION")
    private fun broadcastTargets(context: Context): List<InetAddress> {
        val targets = ArrayList<InetAddress>()
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val dhcp = wifi.dhcpInfo
            if (dhcp != null && dhcp.ipAddress != 0 && dhcp.netmask != 0) {
                val bcast = (dhcp.ipAddress and dhcp.netmask) or dhcp.netmask.inv()
                val bytes = ByteArray(4) { i -> (bcast shr (8 * i) and 0xFF).toByte() }
                targets.add(InetAddress.getByAddress(bytes))
            }
        } catch (_: Exception) {}
        try { targets.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        return targets
    }
}
