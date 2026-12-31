package com.silentpocket.app.backup

import com.silentpocket.app.data.Folder
import com.silentpocket.app.security.InvalidStream
import com.silentpocket.app.security.StreamTagFailure
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupEnvelopeTest {
    @Test
    fun portableKeyUsesPasswordAndFreshSalt() {
        val password = "test backup passphrase".toCharArray()
        val data = "portability sample 49d5f86c".encodeToByteArray()
        val first = archive(password, data)
        val second = archive(password, data)
        assertFalse(first.contentEquals(second))
        val opened = first.inputStream().use { BackupEnvelope.open(it, password) }
        assertArrayEquals(data, opened.reader(first.inputStream()) {}.use { it.readBytes() })
        val wrong = first.inputStream().use { BackupEnvelope.open(it, "wrong backup password".toCharArray()) }
        assertThrows(StreamTagFailure::class.java) { wrong.reader(first.inputStream()) {}.use { it.verify() } }
    }

    @Test
    fun unsupportedVersionRejectedBeforeDecryption() {
        val password = "test backup passphrase".toCharArray()
        val wrong = archive(password, ByteArray(0))
        wrong[4] = 77
        assertThrows(BackupVersion::class.java) { BackupEnvelope.open(wrong.inputStream(), password) }
    }

    @Test
    fun rejectsMissingParentsCyclesAndDuplicates() {
        BackupWire.verifyTree(listOf(Folder("a", "Root", null), Folder("b", "Child", "a")))
        assertThrows(InvalidStream::class.java) { BackupWire.verifyTree(listOf(Folder("a", "Only", "missing"))) }
        assertThrows(InvalidStream::class.java) {
            BackupWire.verifyTree(listOf(Folder("a", "First", "b"), Folder("b", "Second", "a")))
        }
        assertThrows(InvalidStream::class.java) {
            BackupWire.verifyTree(listOf(Folder("a", "First", null), Folder("a", "Second", null)))
        }
    }

    private fun archive(password: CharArray, data: ByteArray): ByteArray = ByteArrayOutputStream().let { sink ->
        BackupEnvelope.create(password).startWriting(sink) {}.use {
            it.write(data)
            it.finish()
        }
        sink.toByteArray()
    }
}
