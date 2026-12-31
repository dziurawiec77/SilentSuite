package com.silentpocket.app.security

import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.VaultStateRow
import com.silentpocket.app.data.path
import com.silentpocket.app.reminders.*
import org.junit.Assert.*
import org.junit.Test

class PrivacyToolsTest {
    private val id = "32f5bc29-1d80-463f-9022-7b6e911b522e"

    @Test
    fun generatorBoundsAndAlphabet() {
        for (size in 12..64) {
            val password = Passwords.generate(size)
            assertEquals(size, password.length)
            assertTrue(password.all { it in Passwords.ALPHABET })
        }
        assertThrows(IllegalArgumentException::class.java) { Passwords.generate(11) }
        assertThrows(IllegalArgumentException::class.java) { Passwords.generate(65) }
    }

    @Test
    fun reminderStateUsesNoPrivateNameAndParsesBothStates() {
        for (ref in listOf(noteKey(id), fileKey(id), BACKUP_KEY)) {
            assertEquals(Reminder(ref, 900L, false), parseReminder(VaultStateRow(ref, "900")))
            assertEquals(Reminder(ref, 900L, true), parseReminder(VaultStateRow(ref, "-900")))
        }
        assertNotEquals(noteKey(id), fileKey(id))
    }

    @Test
    fun malformedRemindersAreIgnored() {
        for (value in listOf("0", "?", Long.MIN_VALUE.toString(), "12345678901234567890123"))
            assertNull(parseReminder(VaultStateRow(BACKUP_KEY, value)))
        assertNull(parseReminder(VaultStateRow("last_backup", "100")))
        assertNull(parseReminder(VaultStateRow(fileKey("../file"), "100")))
    }

    @Test
    fun veryDeepFoldersHaveBoundedBreadcrumbs() {
        val folders = (0..1000).map { Folder(it.toString(), "F$it", (it - 1).toString()) }
        val display = folders.last().path(folders)
        assertTrue(display.startsWith("… / "))
        assertTrue(display.endsWith("F1000"))
        assertEquals(13, display.split(" / ").size)
    }
}
