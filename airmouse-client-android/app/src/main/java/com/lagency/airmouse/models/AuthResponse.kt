package com.lagency.airmouse.models

data class AuthResponse(
    val Type: String = "auth_response",
    val Success: Boolean,
    val Message: String? = null,
    /** Session secret for the UDP motion channel (unsigned 32 bit, 0 = UDP unavailable). */
    val Token: Long = 0,
    val UdpPort: Int = 0,
    val HostName: String? = null,
    /** Host version like "1.2.0"; null for hosts older than 1.2.0 */
    val HostVersion: String? = null
)
