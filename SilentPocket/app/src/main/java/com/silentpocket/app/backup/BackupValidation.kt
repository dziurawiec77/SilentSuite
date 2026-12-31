package com.silentpocket.app.backup

import com.silentpocket.app.backup.BackupWire.count
import com.silentpocket.app.backup.BackupWire.field
import com.silentpocket.app.backup.BackupWire.recordId
import com.silentpocket.app.backup.BackupWire.settings
import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.NoteLimits
import com.silentpocket.app.data.NotebookCodec
import com.silentpocket.app.data.UserSettings
import com.silentpocket.app.security.InvalidStream
import com.silentpocket.app.vault.RECORD_ID
import com.silentpocket.app.vault.VaultCodec
import com.silentpocket.app.vault.transfer
import java.io.DataInputStream
import java.io.OutputStream

internal const val SMALL_FIELD = 4096
internal const val BODY_FIELD = NoteLimits.BODY * 3

internal data class BackupSummary(
    val stamp: Long, val preferences: UserSettings, val rescue: Boolean,
    val omitted: Int, val relocated: Int, val notes: Int, val files: Int,
    val noteFolders: Int, val vaultFolders: Int
)
internal data class PayloadHeader(
    val stamp: Long, val preferences: UserSettings, val rescue: Boolean,
    val omitted: Int, val relocated: Int
)
internal enum class BackupCheck { VERIFIED, SAVED_UNVERIFIED, INVALID }
internal data class BackupResult(val summary: BackupSummary, val check: BackupCheck)
internal enum class BackupRecordKind { NOTE, NOTE_FOLDER, FILE, VAULT_FOLDER }
internal class BackupRecordProblem(val kind: BackupRecordKind, val id: String?, cause: Throwable? = null,
    val label: String? = null) :
    java.io.IOException("Unreadable backup record", cause)
internal class BackupRescueReplace : java.io.IOException()
internal class BackupPendingDraft : java.io.IOException()

internal fun readPayloadHeader(input: DataInputStream): PayloadHeader {
    val rescue = when (input.readInt()) {
        BackupWire.PAYLOAD -> false
        BackupWire.RESCUE_PAYLOAD -> true
        else -> throw InvalidStream("Unknown payload")
    }
    val stamp = input.readLong()
    if (stamp < 0) throw InvalidStream()
    val omitted = if (rescue) input.readInt() else 0
    val relocated = if (rescue) input.readInt() else 0
    if (omitted !in 0..400_000 || relocated !in 0..400_000) throw InvalidStream("Invalid rescue counts")
    return PayloadHeader(stamp, input.settings(), rescue, omitted, relocated)
}

internal fun readBackupFolders(input: DataInputStream): List<Folder> =
    List(input.count()) {
        val id = input.recordId()
        val field = input.field(SMALL_FIELD)
        try { NotebookCodec.folder(id, field) } finally { field.fill(0) }
    }.also(BackupWire::verifyTree)

/** Authenticate and parse the entire payload without touching Room, files, preferences or reminders. */
internal suspend fun validateBackup(input: DataInputStream, tick: () -> Unit): BackupSummary {
    val header = readPayloadHeader(input)
    val noteFolders = readBackupFolders(input)
    val nIds = noteFolders.mapTo(hashSetOf(), Folder::id)
    val notes = input.count()
    val seen = hashSetOf<String>()
    repeat(notes) {
        tick()
        val id = input.recordId()
        if (!seen.add(id)) throw InvalidStream("Duplicate note")
        val field = input.field(SMALL_FIELD)
        val note = try { NotebookCodec.header(id, field) } finally { field.fill(0) }
        if (note.folderId != null && note.folderId !in nIds) throw InvalidStream("Invalid note folder")
        val body = input.field(BODY_FIELD)
        try { NotebookCodec.body(body) } finally { body.fill(0) }
    }
    val vaultFolders = readBackupFolders(input)
    val fIds = vaultFolders.mapTo(hashSetOf(), Folder::id)
    val files = input.count()
    seen.clear()
    repeat(files) {
        tick()
        val id = input.recordId()
        if (!seen.add(id)) throw InvalidStream("Duplicate file")
        val field = input.field(SMALL_FIELD)
        val item = try { VaultCodec.item(id, field) } finally { field.fill(0) }
        if (item.folderId != null && item.folderId !in fIds) throw InvalidStream("Invalid file folder")
        transfer(input, OutputStream.nullOutputStream(), item.size, exact = true) { tick() }
    }
    tick()
    if (input.read() != -1) throw InvalidStream("Unexpected backup payload")
    return BackupSummary(header.stamp, header.preferences, header.rescue, header.omitted,
        header.relocated, notes, files, noteFolders.size, vaultFolders.size)
}

/** Preserve readable folders; detach an orphan or a cycle edge to the root.
 * The count of moves is authenticated in a rescue payload.
 */
internal fun rescueFolders(folders: List<Folder>): Pair<List<Folder>, Int> {
    val map = folders.associateBy(Folder::id).toMutableMap()
    var moved = 0
    val checked = hashSetOf<String>()
    for (id in map.keys.toList()) {
        val path = linkedSetOf<String>()
        var next: String? = id
        while (next != null && next !in checked) {
            val current = map[next] ?: break
            if (next in path) {
                val edge = path.last()
                map[edge] = map.getValue(edge).copy(parentId = null)
                moved++
                break
            }
            path.add(next)
            if (current.parentId != null && current.parentId !in map) {
                map[next] = current.copy(parentId = null)
                moved++
                break
            }
            next = current.parentId
        }
        checked.addAll(path)
    }
    val output = map.values.toList()
    BackupWire.verifyTree(output)
    return output to moved
}
