package com.silentpocket.app.security

import java.security.GeneralSecurityException
import java.util.HexFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoTest {
    private val aad = "notebook/v1/header/row-a".encodeToByteArray()

    @Test
    fun aes256GcmKnownAnswer() {
        val key = AesGcm.key(ByteArray(32))
        val encrypted = AesGcm.seal(key, ByteArray(16), ByteArray(0), ByteArray(12))
        val expected = HexFormat.of().parseHex("cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919")
        assertArrayEquals(expected, encrypted.copyOfRange(13, encrypted.size))
        assertArrayEquals(ByteArray(16), AesGcm.open(key, encrypted, ByteArray(0)))
    }

    @Test
    fun detectsTamperingAndForeignRecord() {
        val key = AesGcm.key(Credentials.randomBytes(32))
        val text = "Prywatna treść 📝".encodeToByteArray()
        val row = AesGcm.seal(key, text, aad, NoteNonce.at(3))
        assertArrayEquals(text, AesGcm.open(key, row, aad))
        val corrupt = row.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertThrows(GeneralSecurityException::class.java) { AesGcm.open(key, corrupt, aad) }
        assertThrows(GeneralSecurityException::class.java) { AesGcm.open(key, row, "row-b".encodeToByteArray()) }
        assertThrows(GeneralSecurityException::class.java) { AesGcm.open(key, row.copyOf(12), aad) }
        assertThrows(GeneralSecurityException::class.java) {
            AesGcm.open(AesGcm.key(Credentials.randomBytes(32)), row, aad)
        }
    }

    @Test
    fun derivesConsistentKeyWithPbkdf2Sha256() {
        val salt = ByteArray(16) { it.toByte() }
        val secret = "valid passphrase".toCharArray()
        val expected = "8bb32009fd75f2e0b9a5850a896a2374ae74829f13c718918cd22e99848d765a"
        assertEquals(expected, HexFormat.of().formatHex(Credentials.derive(secret, salt)))
        val different = salt.copyOf().also { it[0] = 99 }
        assertFalse(Credentials.derive(secret, salt).contentEquals(Credentials.derive(secret, different)))
    }

    @Test
    fun nonceCounterUsesDistinctNinetySixBitValuesAndRejectsOverflow() {
        val values = (0L..2048L).map { NoteNonce.at(it).toList() }.toSet()
        assertEquals(2049, values.size)
        assertEquals(12, NoteNonce.at(NoteNonce.EXCLUSIVE_LIMIT - 1).size)
        assertThrows(IllegalArgumentException::class.java) { NoteNonce.at(NoteNonce.EXCLUSIVE_LIMIT) }
    }

    @Test
    fun sessionRejectsOldTokensAfterRelock() {
        val session = VaultSession()
        val oldTicket = session.ticket()
        val key = ByteArray(32) { 0x3A }
        assertTrue(session.open(oldTicket, key))
        val firstToken = checkNotNull(session.opened.value)
        assertArrayEquals(key, session.copyKey(firstToken))
        session.close()
        assertNull(session.opened.value)
        assertThrows(SessionClosed::class.java) { session.copyKey(firstToken) }
        assertFalse(session.open(oldTicket, key))
        assertTrue(session.open(session.ticket(), key))
        assertThrows(SessionClosed::class.java) { session.copyKey(firstToken) }
    }

    @Test
    fun retryDelaySurvivesProcessAndRearmsOnReboot() {
        val third = RetryWindow(2, 1_000L, 7).begin(2_000, 7)
        assertEquals(2_000L, third.remaining(2_000))
        assertEquals(500L, third.onBoot(3_500, 7).remaining(3_500))
        assertEquals(2_000L, third.onBoot(70_000, 8).remaining(70_000))
        assertEquals(0L, third.remaining(4_000))
        assertEquals(300_000L, RetryWindow(11, 0, 7).remaining(0))
    }
}
