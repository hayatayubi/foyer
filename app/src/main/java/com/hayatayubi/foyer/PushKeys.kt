package com.hayatayubi.foyer

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

fun String.fromBase64Url(): ByteArray = Base64.getUrlDecoder().decode(trimEnd('='))
fun ByteArray.toBase64Url(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)

/** This TV's keys for its push messages, which arrive encrypted (Web Push, "aesgcm"). */
data class PushKeys(val privateKey: String, val publicKey: String, val authSecret: String) {

    /** [cryptoKey] and [encryption] are the message's own headers. */
    fun decrypt(data: ByteArray, cryptoKey: String, encryption: String): ByteArray {
        val theirs = (param(cryptoKey, "dh") ?: throw GeneralSecurityException("No key")).fromBase64Url()
        val salt = (param(encryption, "salt") ?: throw GeneralSecurityException("No salt")).fromBase64Url()
        if (theirs.size != 65) throw GeneralSecurityException("Bad key")
        val shared = KeyAgreement.getInstance("ECDH").run {
            val factory = KeyFactory.getInstance("EC")
            init(factory.generatePrivate(ECPrivateKeySpec(BigInteger(1, privateKey.fromBase64Url()), curve)))
            val point = ECPoint(BigInteger(1, theirs.copyOfRange(1, 33)), BigInteger(1, theirs.copyOfRange(33, 65)))
            doPhase(factory.generatePublic(ECPublicKeySpec(point, curve)), true)
            generateSecret()
        }
        val mine = publicKey.fromBase64Url()
        val context = "P-256\u0000".toByteArray() + byteArrayOf(0, 65) + mine + byteArrayOf(0, 65) + theirs
        val secret = hkdf(authSecret.fromBase64Url(), shared, "Content-Encoding: auth\u0000".toByteArray(), 32)
        val key = SecretKeySpec(hkdf(salt, secret, "Content-Encoding: aesgcm\u0000".toByteArray() + context, 16), "AES")
        val nonce = hkdf(salt, secret, "Content-Encoding: nonce\u0000".toByteArray() + context, 12)

        var out = ByteArray(0)
        data.asList().chunked(RECORD).forEachIndexed { index, record ->
            val iv = nonce.copyOf()
            for (i in 0..3) iv[11 - i] = (iv[11 - i].toInt() xor (index ushr (8 * i))).toByte()
            val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                doFinal(record.toByteArray())
            }
            if (plain.size < 2) throw GeneralSecurityException("Too short")
            val padding = ((plain[0].toInt() and 0xff) shl 8) or (plain[1].toInt() and 0xff)
            if (padding + 2 > plain.size) throw GeneralSecurityException("Bad padding")
            out += plain.copyOfRange(2 + padding, plain.size)
        }
        return out
    }

    companion object {
        private const val RECORD = 4096 + 16
        private val curve: ECParameterSpec by lazy {
            AlgorithmParameters.getInstance("EC").run { init(ECGenParameterSpec("secp256r1")); getParameterSpec(ECParameterSpec::class.java) }
        }

        fun create(): PushKeys {
            val pair = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }
            val point = (pair.public as ECPublicKey).w
            return PushKeys(
                (pair.private as ECPrivateKey).s.fixed().toBase64Url(),
                (byteArrayOf(4) + point.affineX.fixed() + point.affineY.fixed()).toBase64Url(),
                ByteArray(16).also(SecureRandom()::nextBytes).toBase64Url(),
            )
        }

        /** Exactly 32 bytes, however many Java felt like using. */
        private fun BigInteger.fixed(): ByteArray = toByteArray().let { b ->
            if (b.size >= 32) b.copyOfRange(b.size - 32, b.size) else ByteArray(32 - b.size) + b
        }

        private fun param(header: String, name: String) =
            header.split(';', ',').map { it.trim() }.find { it.startsWith("$name=") }?.substringAfter('=')

        private fun hmac(key: ByteArray, data: ByteArray) =
            Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

        private fun hkdf(salt: ByteArray, input: ByteArray, info: ByteArray, size: Int) =
            hmac(hmac(salt, input), info + 1).copyOf(size)
    }
}
