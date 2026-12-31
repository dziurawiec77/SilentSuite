package com.silentpocket.app.backup

import com.silentpocket.app.backup.BackupWire.count
import com.silentpocket.app.backup.BackupWire.field
import com.silentpocket.app.backup.BackupWire.settings
import com.silentpocket.app.data.*
import com.silentpocket.app.security.InvalidStream
import com.silentpocket.app.vault.VaultCodec
import com.silentpocket.app.vault.VaultItem
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BackupAuditTest {
    @Test fun v1PayloadChecksAllReferencesAndBytes() = runBlocking {
        val good = payload()
        val result = validateBackup(DataInputStream(good.inputStream())) {}
        assertEquals(1, result.notes)
        assertEquals(1, result.files)
        assertEquals(1, result.noteFolders)
        assertEquals(AutoLock.MIN_30, result.preferences.autoLock)
        assertFalse(result.preferences.secureWindow)
        assertFalse(result.rescue)
        for (invalid in listOf(good.copyOf(good.size - 1), good + byteArrayOf(0), payload(missingFolder = true))) {
            try {
                validateBackup(DataInputStream(invalid.inputStream())) {}
                fail("Malformed payload was accepted")
            } catch (_: java.io.IOException) { }
        }
        Unit
    }

    @Test fun orphanAndCycleFoldersAreSalvagedWithoutLosingReadableChildren() {
        val a = newRecordId(); val b = newRecordId(); val c = newRecordId()
        val (folders, moved) = rescueFolders(listOf(Folder(a, "A", b), Folder(b, "B", a),
            Folder(c, "C", newRecordId())))
        assertEquals(3, folders.size)
        assertEquals(2, moved)
        BackupWire.verifyTree(folders)
        assertEquals(2, folders.count { it.parentId == null })
    }

    @Test fun draftCodecRoundTripsLongPolishAndEmojiText() {
        val text = "Zażółć gęślą jaźń 🔒 ".repeat(2500).takeText(NoteLimits.BODY)
        val draft = Draft(newRecordId(), "Tytuł", text, newRecordId())
        val encoded = DraftCodec.encode(draft)
        assertEquals(draft, DraftCodec.decode(encoded))
        assertThrows(IllegalArgumentException::class.java) {
            DraftCodec.decode(encoded + byteArrayOf(99))
        }
    }

    private fun payload(missingFolder: Boolean = false): ByteArray = ByteArrayOutputStream().let { sink ->
        val folder = Folder(newRecordId(), "Zażółć", null)
        val note = NoteHeader(newRecordId(), "Notatka", "", 0, 0,
            if (missingFolder) newRecordId() else folder.id, trashedAt = 123)
        val body = "polskie znaki 🔒".encodeToByteArray()
        val item = VaultItem(newRecordId(), "plik.txt", "text/plain", body.size.toLong(), 0, 0, null,
            trashed = 123)
        DataOutputStream(sink).use {
            it.writeInt(BackupWire.PAYLOAD)
            it.writeLong(123)
            it.settings(UserSettings(ThemeChoice.DARK, AutoLock.MIN_30, false))
            it.count(1); it.writeUTF(folder.id); it.field(NotebookCodec.folder(folder), SMALL_FIELD)
            it.count(1); it.writeUTF(note.id); it.field(NotebookCodec.header(note), SMALL_FIELD)
            it.field(body, BODY_FIELD)
            it.count(0); it.count(1); it.writeUTF(item.id); it.field(VaultCodec.item(item), SMALL_FIELD)
            it.write(body)
        }
        sink.toByteArray()
    }
}
