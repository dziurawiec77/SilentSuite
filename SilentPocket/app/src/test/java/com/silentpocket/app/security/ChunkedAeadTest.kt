package com.silentpocket.app.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.HexFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ChunkedAeadTest {
    private val key = AesGcm.key(ByteArray(AesGcm.KEY_BYTES) { (it + 1).toByte() })
    private val aad = "SilentPocket/test-stream".encodeToByteArray()

    @Test
    fun matchesIndependentWireVector() {
        val key = AesGcm.key(ByteArray(32) { it.toByte() })
        val context = "SilentPocket/vault/stream/v1/00000000-0000-0000-0000-000000000001".encodeToByteArray()
        val plain = ByteArray(ChunkedAead.BLOCK + 23) { (it * 37 + 11).toByte() }
        val output = ByteArrayOutputStream()
        ChunkedAead.Writer(output, key, context).use {
            it.write(plain)
            it.finish()
        }
        val checksum = MessageDigest.getInstance("SHA-256").digest(output.toByteArray())
        assertEquals("2dfcf702bbdb1fca30d758c87c09cdeff297c5207061d99e43c50db59f93817d",
            HexFormat.of().formatHex(checksum))
    }

    @Test
    fun roundTripsEmptyAndAllChunkBoundaries() {
        for (size in listOf(0, 1, ChunkedAead.BLOCK - 1, ChunkedAead.BLOCK, ChunkedAead.BLOCK + 13,
            ChunkedAead.BLOCK * 3)) {
            val text = ByteArray(size) { (it * 17).toByte() }
            val sealed = write(text)
            val restored = reader(sealed).use { it.readBytes() }
            assertArrayEquals(text, restored)
            assertEquals(size.toLong(), reader(sealed).use { it.verify() })
        }
    }

    @Test
    fun checksEveryChunkAndTheTerminalRecord() {
        val plain = ByteArray(ChunkedAead.BLOCK + 93) { (it % 127).toByte() }
        val original = write(plain)
        val changedSecond = original.copyOf()
        val secondByte = ChunkedAead.STRIDE.toInt() + 8
        changedSecond[secondByte] = (changedSecond[secondByte].toInt() xor 4).toByte()

        assertThrows(StreamTagFailure::class.java) { reader(changedSecond).use { it.verify() } }
        assertThrows(IOException::class.java) { reader(original.copyOf(original.size - 1)).use { it.verify() } }
        assertThrows(IOException::class.java) { reader(original + byteArrayOf(9)).use { it.verify() } }
    }

    @Test
    fun verifiesTagBeforeReturningBytesAndBindsOrderAndContext() {
        val source = write(ByteArray(ChunkedAead.BLOCK * 2))
        val corrupt = source.copyOf().also { it[6] = (it[6].toInt() xor 1).toByte() }
        assertThrows(StreamTagFailure::class.java) { reader(corrupt).use { it.read() } }
        val stride = ChunkedAead.STRIDE.toInt()
        val swapped = source.copyOfRange(stride, stride * 2) + source.copyOfRange(0, stride) +
            source.copyOfRange(stride * 2, source.size)
        assertThrows(StreamTagFailure::class.java) { reader(swapped).use { it.verify() } }
        assertThrows(StreamTagFailure::class.java) {
            ChunkedAead.Reader(source.inputStream(), key, "wrong context".encodeToByteArray()).use { it.verify() }
        }
    }

    private fun write(plain: ByteArray): ByteArray = ByteArrayOutputStream().let { buffer ->
        ChunkedAead.Writer(buffer, key, aad).use {
            it.write(plain)
            it.finish()
        }
        buffer.toByteArray()
    }

    private fun reader(bytes: ByteArray) = ChunkedAead.Reader(ByteArrayInputStream(bytes), key, aad)
}
