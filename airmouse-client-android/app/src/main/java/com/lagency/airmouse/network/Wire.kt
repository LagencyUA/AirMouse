package com.lagency.airmouse.network

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** UDP wire format shared with the host (see UdpServer.cs). All little endian, 'A' 'M' header. */
internal object Wire {
    const val TYPE_MOTION: Byte = 1
    const val TYPE_HELLO: Byte = 2
    const val TYPE_ACK: Byte = 3
    const val TYPE_DISCOVER: Byte = 4
    const val TYPE_ANNOUNCE: Byte = 5
    const val TYPE_PING: Byte = 6
    const val TYPE_PONG: Byte = 7

    const val MOTION_SIZE = 32 // 28 bytes + horizontal wheel (older hosts read the first 28)
    const val HELLO_SIZE = 8
    const val PING_SIZE = 12

    fun buffer(size: Int, type: Byte): ByteBuffer {
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.put('A'.code.toByte()).put('M'.code.toByte()).put(type).put(0.toByte())
        return b
    }

    fun isValid(data: ByteArray, len: Int) =
        len >= 4 && data[0] == 'A'.code.toByte() && data[1] == 'M'.code.toByte()
}
