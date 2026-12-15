package com.lagency.airmouse.network

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Login and encryption of the TCP channel ("protocol 2"), phone side. The PIN never travels over the network.
 * The exact format is documented in AuthCrypto.cs of the host; both files must stay in sync.
 *
 *   transcript = SHA256( lp(clientPub) | lp(serverPub) | lp(clientNonce) | lp(serverNonce) | lp(utf8 deviceName) )
 *   pinKey     = PBKDF2-HMAC-SHA256(utf8 pin, salt = transcript, 10000 iterations, 32 bytes)
 *   prk        = HMAC-SHA256(key = pinKey, data = ecdhSecret)
 *   key(label) = HMAC-SHA256(key = prk, data = utf8 label | transcript | 0x01)
 */
internal object AuthCrypto {
    const val NONCE_SIZE = 16
    const val PBKDF2_ITERATIONS = 10000

    private const val LABEL_CLIENT_TO_HOST = "AirMouse v2 client->host key"
    private const val LABEL_HOST_TO_CLIENT = "AirMouse v2 host->client key"
    private const val LABEL_CLIENT_PROOF = "AirMouse v2 client proof"

    class EphemeralKey(val publicKey: ByteArray, val privateKey: PrivateKey)

    class SessionKeys(val clientToHost: ByteArray, val hostToClient: ByteArray, val clientProof: ByteArray)

    private val random = SecureRandom()

    fun newKey(): EphemeralKey {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        return EphemeralKey(pair.public.encoded, pair.private)
    }

    fun newNonce(): ByteArray = ByteArray(NONCE_SIZE).also { random.nextBytes(it) }

    fun sharedSecret(own: PrivateKey, peerPublicKey: ByteArray): ByteArray {
        val peer = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPublicKey))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(own)
        agreement.doPhase(peer, true)
        return agreement.generateSecret()
    }

    fun transcript(
        clientPub: ByteArray, serverPub: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray, deviceName: String
    ): ByteArray {
        val out = ByteArrayOutputStream()
        for (part in listOf(clientPub, serverPub, clientNonce, serverNonce, deviceName.toByteArray(Charsets.UTF_8))) {
            out.write(part.size shr 8)
            out.write(part.size)
            out.write(part)
        }
        return MessageDigest.getInstance("SHA-256").digest(out.toByteArray())
    }

    fun derive(ecdhSecret: ByteArray, pin: String, transcript: ByteArray): SessionKeys {
        val pinKey = pbkdf2(pin.toByteArray(Charsets.UTF_8), transcript, PBKDF2_ITERATIONS)
        val prk = hmac(pinKey, ecdhSecret)
        return SessionKeys(
            expand(prk, LABEL_CLIENT_TO_HOST, transcript),
            expand(prk, LABEL_HOST_TO_CLIENT, transcript),
            expand(prk, LABEL_CLIENT_PROOF, transcript)
        )
    }

    private fun expand(prk: ByteArray, label: String, transcript: ByteArray): ByteArray =
        hmac(prk, label.toByteArray(Charsets.UTF_8) + transcript + byteArrayOf(1))

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /** PBKDF2-HMAC-SHA256, one 32 byte block (own loop: identical on every Android version, no charset surprises). */
    private fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val t = u.copyOf()
        for (i in 1 until iterations) {
            u = mac.doFinal(u)
            for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        return t
    }

    fun equalsConstantTime(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)
}

internal fun ByteArray.b64(): String = Base64.getEncoder().encodeToString(this)
internal fun String.fromB64(): ByteArray = Base64.getDecoder().decode(this)

/** AES-256-GCM, one key and one implicit counter per direction. Lines are base64 of ciphertext|tag. */
internal class SecureChannel(private val sendKey: ByteArray, private val receiveKey: ByteArray) {
    private var sendCounter = 0L
    private var receiveCounter = 0L

    /** Called by the single writer thread, in send order. */
    @Synchronized
    fun encrypt(line: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sendKey, "AES"), GCMParameterSpec(128, nonce(sendCounter++)))
        return cipher.doFinal(line.toByteArray(Charsets.UTF_8)).b64()
    }

    /** Null = not a valid message (tampered, wrong order, garbage). */
    @Synchronized
    fun decrypt(line: String): String? = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(receiveKey, "AES"), GCMParameterSpec(128, nonce(receiveCounter)))
        val plain = cipher.doFinal(line.fromB64())
        receiveCounter++
        String(plain, Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    private fun nonce(counter: Long): ByteArray = ByteBuffer.allocate(12).putInt(0).putLong(counter).array()
}
