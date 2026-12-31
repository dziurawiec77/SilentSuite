package com.silentpocket.app.security

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object AesGcm {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val KEY_BYTES = 32
    const val IV_BYTES = 12
    private const val VERSION: Byte = 1
    private const val TAG_BITS = 128

    fun key(bytes: ByteArray): SecretKey {
        require(bytes.size == KEY_BYTES)
        return SecretKeySpec(bytes, "AES")
    }

    fun seal(key: SecretKey, plaintext: ByteArray, aad: ByteArray, iv: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        if (iv == null) {
            cipher.init(Cipher.ENCRYPT_MODE, key)
        } else {
            require(iv.size == IV_BYTES)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        }
        return finishSeal(cipher, plaintext, aad)
    }

    fun finishSeal(cipher: Cipher, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val iv = cipher.iv
        require(iv.size == IV_BYTES)
        cipher.updateAAD(aad)
        return byteArrayOf(VERSION) + iv + cipher.doFinal(plaintext)
    }

    fun prepareOpen(key: SecretKey, packet: ByteArray): Cipher {
        if (packet.size < 1 + IV_BYTES + TAG_BITS / 8 || packet[0] != VERSION) {
            throw GeneralSecurityException("Invalid encrypted record")
        }
        val iv = packet.copyOfRange(1, 1 + IV_BYTES)
        return Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        }
    }

    fun finishOpen(cipher: Cipher, packet: ByteArray, aad: ByteArray): ByteArray {
        cipher.updateAAD(aad)
        return cipher.doFinal(packet, 1 + IV_BYTES, packet.size - 1 - IV_BYTES)
    }

    fun open(key: SecretKey, packet: ByteArray, aad: ByteArray): ByteArray =
        finishOpen(prepareOpen(key, packet), packet, aad)
}

internal enum class CredentialKind {
    PIN, PASSWORD;

    fun accepts(value: CharArray): Boolean = when (this) {
        PIN -> value.size in 6..12 && value.all { it in '0'..'9' }
        PASSWORD -> value.size in 10..128 && value.any { !it.isWhitespace() }
    }
}

internal object Credentials {
    const val SALT_BYTES = 16
    private const val ITERATIONS_V1 = 600_000
    private val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

    fun derive(secret: CharArray, salt: ByteArray): ByteArray {
        require(salt.size == SALT_BYTES)
        val spec = PBEKeySpec(secret, salt, ITERATIONS_V1, AesGcm.KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

internal object NoteNonce {
    const val EXCLUSIVE_LIMIT = 1L shl 32

    fun at(counter: Long): ByteArray {
        require(counter in 0 until EXCLUSIVE_LIMIT)
        return ByteBuffer.allocate(AesGcm.IV_BYTES).putInt(1).putLong(counter).array()
    }
}
