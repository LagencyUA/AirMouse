package com.lagency.airmouse.models

/** Phone -> host: first message of the encrypted login. The PIN is never sent (see network/SecureChannel.kt). */
data class AuthHelloPacket(
    val Type: String = "auth_hello",
    val Proto: Int = 2,
    val DeviceName: String,
    /** base64 of the ephemeral P-256 public key (SubjectPublicKeyInfo) */
    val ClientPub: String,
    /** base64 of 16 random bytes */
    val ClientNonce: String
)

/** Host -> phone */
data class AuthChallenge(
    val Type: String? = null,
    val ServerPub: String? = null,
    val ServerNonce: String? = null
)

/** Phone -> host: proves that the phone knows the PIN without sending it. */
data class AuthProofPacket(
    val Type: String = "auth_proof",
    val Proof: String
)
