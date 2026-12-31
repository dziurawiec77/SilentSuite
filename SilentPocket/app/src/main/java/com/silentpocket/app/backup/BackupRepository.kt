package com.silentpocket.app.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.silentpocket.app.backup.BackupWire.count
import com.silentpocket.app.backup.BackupWire.field
import com.silentpocket.app.backup.BackupWire.recordId
import com.silentpocket.app.backup.BackupWire.settings
import com.silentpocket.app.data.AutoLock
import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.FolderRow
import com.silentpocket.app.data.NoteHeader
import com.silentpocket.app.data.NoteLimits
import com.silentpocket.app.data.NoteRow
import com.silentpocket.app.data.NotebookCodec
import com.silentpocket.app.data.NotebookDb
import com.silentpocket.app.data.SettingsRepository
import com.silentpocket.app.data.ThemeChoice
import com.silentpocket.app.data.UserSettings
import com.silentpocket.app.data.VaultStateRow
import com.silentpocket.app.data.newRecordId
import com.silentpocket.app.data.notebookAad
import com.silentpocket.app.security.AesGcm
import com.silentpocket.app.security.InvalidStream
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.security.StreamTagFailure
import com.silentpocket.app.vault.RECORD_ID
import com.silentpocket.app.vault.VaultItem
import com.silentpocket.app.vault.VaultCodec
import com.silentpocket.app.vault.VaultRepository
import com.silentpocket.app.vault.transfer
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import com.silentpocket.app.vault.VaultUnreadable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.UTFDataFormatException
import javax.crypto.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

internal enum class RestoreMode { MERGE, REPLACE }
internal enum class BackupPhase { COPY, VERIFY, WRITE, RESTORE }
internal data class RestoreResult(val notes: Int, val files: Int, val settingsPending: Boolean)

internal class BackupRepository(
    context: Context,
    private val database: () -> NotebookDb,
    private val vault: VaultRepository,
    private val nonces: NonceAllocator,
    private val settings: SettingsRepository,
    private val tempDirectory: File = File(context.noBackupFilesDir, "backup-staging"),
    private val hasPendingDraft: () -> Boolean = { false }
) {
    private var cleaned = false
    private val notebook get() = database().notebook()
    private val store get() = database().vault()

    suspend fun create(
        token: Long, destination: Uri, password: CharArray, rescue: Boolean = false,
        onWritten: () -> Unit = {}, onIncomplete: () -> Unit = {},
        progress: (BackupPhase, Long) -> Unit
    ): BackupResult = vault.write(token) { key, tick ->
        // Writer lock covers both the draft slot and Room. A full backup must
        // never certify an older note while a newer draft awaits recovery.
        val pendingDraft = hasPendingDraft()
        if (pendingDraft && !rescue) throw BackupPendingDraft()
        progress(BackupPhase.WRITE, 0)
        val envelope = BackupEnvelope.create(password)
        tick()
        val preferences = settings.settings.first().copy(maskLists = false)
        val stamp = System.currentTimeMillis().coerceAtLeast(0)
        // Complete preflight before opening (and potentially truncating) the destination.
        val plan = plan(key, tick, rescue)
        val omitted = plan.omitted + if (pendingDraft) 1 else 0
        val expected = BackupSummary(stamp, preferences, rescue, omitted, plan.relocated,
            plan.notes.size, plan.files.size, plan.noteFolders.size, plan.vaultFolders.size)
        tick()
        vault.writeNewDocument(destination, onIncomplete) { selected ->
            envelope.startWriting(selected, tick).use { encrypted ->
                val output = DataOutputStream(encrypted)
                output.writeInt(if (rescue) BackupWire.RESCUE_PAYLOAD else BackupWire.PAYLOAD)
                output.writeLong(stamp)
                if (rescue) {
                    output.writeInt(omitted)
                    output.writeInt(plan.relocated)
                }
                output.settings(preferences)
                writeNotebook(output, key, tick, plan)
                writeVault(output, key, tick, progress, plan)
                tick()
                encrypted.finish()
            }
        }
        onWritten()
        // Reopen the actual document, not a local staging buffer. Never mark a partial
        // or unreadable copy as the last successful full backup.
        progress(BackupPhase.VERIFY, 0)
        val result = try {
            val actual = vault.openInput(destination).use { input ->
                verifyEnvelope(envelope, input, tick)
            }
            if (actual == expected) BackupCheck.VERIFIED else BackupCheck.INVALID
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (closed: com.silentpocket.app.security.SessionClosed) {
            throw closed
        } catch (_: BackupDamaged) {
            BackupCheck.INVALID
        } catch (_: BackupPassword) {
            BackupCheck.INVALID
        } catch (_: BackupVersion) {
            BackupCheck.INVALID
        } catch (_: Exception) {
            BackupCheck.SAVED_UNVERIFIED
        }
        if (!rescue && result == BackupCheck.VERIFIED) {
            tick()
            withContext(NonCancellable) {
                database().withTransaction {
                    store.setState(VaultStateRow(VaultRepository.LAST_BACKUP, stamp.toString()))
                    store.setState(VaultStateRow(VaultRepository.LAST_VERIFIED_BACKUP, stamp.toString()))
                    store.clearState("reminder/backup")
                }
            }
        }
        BackupResult(expected, result)
    }

    suspend fun verify(
        token: Long, source: Uri, password: CharArray,
        progress: (BackupPhase, Long) -> Unit
    ): BackupSummary = vault.write(token) { _, tick ->
        withStagedCopy(source, tick, progress) { copy ->
            validatedEnvelope(copy, password, tick).second
        }
    }

    suspend fun restore(
        token: Long, source: Uri, password: CharArray, mode: RestoreMode,
        onCommitted: () -> Unit = {}, progress: (BackupPhase, Long) -> Unit
    ): RestoreResult = vault.write(token) { key, tick ->
        if (mode == RestoreMode.REPLACE && hasPendingDraft()) throw BackupPendingDraft()
        withStagedCopy(source, tick, progress) { copy ->
            val (envelope, summary) = validatedEnvelope(copy, password, tick)
            if (summary.rescue && mode == RestoreMode.REPLACE) throw BackupRescueReplace()
            progress(BackupPhase.RESTORE, 0)
            importVerified(copy, envelope, key, tick, mode, onCommitted, progress)
        }
    }

    private suspend fun <T> withStagedCopy(
        source: Uri, tick: () -> Unit, progress: (BackupPhase, Long) -> Unit,
        action: suspend (File) -> T
    ): T {
        val copy = stagingFile()
        try {
            progress(BackupPhase.COPY, 0)
            vault.openInput(source).use { input ->
                FileOutputStream(copy).use { output ->
                    transfer(input, output, BackupEnvelope.MAX_WIRE_BYTES) {
                        tick()
                        progress(BackupPhase.COPY, it)
                    }
                }
            }
            tick()
            progress(BackupPhase.VERIFY, 0)
            return action(copy)
        } finally {
            copy.delete()
        }
    }

    suspend fun reopen(token: Long) = vault.write(token) { _, _ ->
        cleanTemporary()
        applyPending()
    }

    private suspend fun validatedEnvelope(file: File, password: CharArray, tick: () -> Unit):
        Pair<BackupEnvelope, BackupSummary> = damagedAsBackup {
        val envelope = file.inputStream().use { BackupEnvelope.open(it, password) }
        val summary = file.inputStream().use { verifyEnvelope(envelope, it, tick) }
        envelope to summary
    }

    private suspend fun verifyEnvelope(envelope: BackupEnvelope, input: java.io.InputStream,
        tick: () -> Unit): BackupSummary = damagedAsBackup {
        envelope.reader(input, tick).use { stream -> validateBackup(DataInputStream(stream), tick) }
    }

    private suspend fun <T> damagedAsBackup(action: suspend () -> T): T = try {
        action()
    } catch (failure: StreamTagFailure) {
        if (failure.record == 0L) throw BackupPassword()
        throw BackupDamaged(failure)
    } catch (failure: EOFException) {
        throw BackupDamaged(failure)
    } catch (failure: InvalidStream) {
        throw BackupDamaged(failure)
    } catch (failure: UTFDataFormatException) {
        throw BackupDamaged(failure)
    } catch (failure: IllegalArgumentException) {
        throw BackupDamaged(failure)
    }

    private data class Plan(
        val noteFolders: List<Folder>, val notes: List<NoteHeader>,
        val vaultFolders: List<Folder>, val files: List<VaultItem>,
        val omitted: Int, val relocated: Int
    )

    private suspend fun plan(key: SecretKey, tick: () -> Unit, rescue: Boolean): Plan {
        var omitted = 0
        var relocated = 0
        suspend fun <T> record(kind: BackupRecordKind, id: String, label: String? = null,
            action: suspend () -> T): T? {
            tick()
            try {
                require(RECORD_ID.matches(id))
                return action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (closed: com.silentpocket.app.security.SessionClosed) {
                throw closed
            } catch (failure: Exception) {
                // Storage/query failures, cancellation and programming faults are not
                // evidence of an unreadable individual record; abort rather than skip them.
                if (failure !is GeneralSecurityException && failure !is IOException &&
                    failure !is IllegalArgumentException) throw failure
                if (!rescue) throw BackupRecordProblem(kind, id, failure, label)
                omitted++
                return null
            }
        }

        fun tree(kind: BackupRecordKind, folders: List<Folder>): List<Folder> {
            if (rescue) {
                val (fixed, moved) = rescueFolders(folders)
                relocated += moved
                return fixed
            }
            try { BackupWire.verifyTree(folders) }
            catch (failure: InvalidStream) { throw BackupRecordProblem(kind, null, failure) }
            return folders
        }
        fun reference(kind: BackupRecordKind, id: String, parent: String?, ids: Set<String>): String? {
            if (parent == null || parent in ids) return parent
            if (!rescue) throw BackupRecordProblem(kind, id)
            relocated++
            return null
        }

        val noteFolders = tree(BackupRecordKind.NOTE_FOLDER, notebook.allFolders().mapNotNull { row ->
            record(BackupRecordKind.NOTE_FOLDER, row.id) {
                dec(key, "folder", row.id, row.record) { NotebookCodec.folder(row.id, it) }
            }
        })
        val noteIds = noteFolders.mapTo(hashSetOf(), Folder::id)
        val notes = notebook.noteIds().mapNotNull { id ->
            val row = notebook.note(id) ?: throw InvalidStream("Missing database row")
            val header = record(BackupRecordKind.NOTE, id) {
                dec(key, "header", id, row.header) { NotebookCodec.header(id, it) }
            } ?: return@mapNotNull null
            record(BackupRecordKind.NOTE, id, header.title) {
                dec(key, "body", id, row.body, NotebookCodec::body)
                header
            }?.let { it.copy(folderId = reference(BackupRecordKind.NOTE, id, it.folderId, noteIds)) }
        }
        val vaultFolders = tree(BackupRecordKind.VAULT_FOLDER, store.allFolders().mapNotNull { row ->
            record(BackupRecordKind.VAULT_FOLDER, row.id) { vault.decodeFolder(key, row) }
        })
        val folderIds = vaultFolders.mapTo(hashSetOf(), Folder::id)
        val files = store.allFiles().mapNotNull { row ->
            val item = record(BackupRecordKind.FILE, row.id) { vault.decode(key, row) }
                ?: return@mapNotNull null
            record(BackupRecordKind.FILE, row.id, item.name) {
                vault.verified(item, key, tick).use { }
                item
            }?.let { it.copy(folderId = reference(BackupRecordKind.FILE, it.id, it.folderId, folderIds)) }
        }
        return Plan(noteFolders, notes, vaultFolders, files, omitted, relocated)
    }

    private suspend fun writeNotebook(output: DataOutputStream, key: SecretKey, tick: () -> Unit, plan: Plan) {
        writeFolders(output, plan.noteFolders)
        output.count(plan.notes.size)
        for (header in plan.notes) {
            tick()
            val id = header.id
            val row = notebook.note(id) ?: throw BackupRecordProblem(BackupRecordKind.NOTE, id)
            output.writeUTF(id)
            output.field(NotebookCodec.header(header), SMALL_FIELD)
            val plain = AesGcm.open(key, row.body, notebookAad("body", id))
            try {
                NotebookCodec.body(plain)
                output.field(plain, BODY_FIELD)
            } finally { plain.fill(0) }
        }
    }

    private suspend fun writeVault(
        output: DataOutputStream, key: SecretKey, tick: () -> Unit, progress: (BackupPhase, Long) -> Unit,
        plan: Plan
    ) {
        writeFolders(output, plan.vaultFolders)
        output.count(plan.files.size)
        var completed = 0L
        for (item in plan.files) {
            tick()
            val source = try { vault.verified(item, key, tick) }
                catch (failure: VaultUnreadable) { throw BackupRecordProblem(BackupRecordKind.FILE, item.id, failure, item.name) }
            source.use {
                output.writeUTF(item.id)
                output.field(VaultCodec.item(item), SMALL_FIELD)
                val count = transfer(it.stream(), output, item.size, exact = true) {
                    tick()
                    progress(BackupPhase.WRITE, completed + it)
                }
                completed += count
            }
        }
    }

    private fun writeFolders(target: DataOutputStream, folders: List<Folder>) {
        BackupWire.verifyTree(folders)
        target.count(folders.size)
        for (folder in folders) {
            target.writeUTF(folder.id)
            target.field(NotebookCodec.folder(folder), SMALL_FIELD)
        }
    }

    private suspend fun importVerified(
        file: File,
        envelope: BackupEnvelope,
        key: SecretKey,
        tick: () -> Unit,
        mode: RestoreMode,
        onCommitted: () -> Unit,
        progress: (BackupPhase, Long) -> Unit
    ): RestoreResult {
        val staged = mutableListOf<String>()
        val obsolete = mutableListOf<String>()
        try {
            val counts = withContext(NonCancellable) {
              val committed = file.inputStream().use { input ->
                envelope.reader(input, tick).use { decrypted ->
                    val payload = DataInputStream(decrypted)
                    database().withTransaction {
                        val preferences = readPayloadHeader(payload).preferences
                        if (mode == RestoreMode.REPLACE) {
                            obsolete.addAll(store.fileIds())
                            store.clearFiles()
                            store.clearReminders()
                            // Both timestamps belong to the data being replaced.
                            // Roll back together with the data on any failed import.
                            store.clearState(VaultRepository.LAST_BACKUP)
                            store.clearState(VaultRepository.LAST_VERIFIED_BACKUP)
                            store.clearFolders()
                            notebook.clearNotes()
                            notebook.clearFolders()
                        }
                        val notes = restoreNotebook(payload, key, tick)
                        val files = restoreVault(payload, key, tick, staged, progress)
                        if (payload.read() != -1) throw InvalidStream("Unexpected backup payload")
                        tick()
                        store.setState(VaultStateRow(VaultRepository.PENDING_SETTINGS, serialize(preferences)))
                        notes to files
                    }
                }
            }
              onCommitted()
              committed
            }
            val applied = applyPending()
            return RestoreResult(counts.first, counts.second, !applied)
        } catch (failure: InvalidStream) {
            throw BackupDamaged(failure)
        } catch (failure: EOFException) {
            throw BackupDamaged(failure)
        } catch (failure: UTFDataFormatException) {
            throw BackupDamaged(failure)
        } catch (failure: IllegalArgumentException) {
            throw BackupDamaged(failure)
        } catch (failure: StreamTagFailure) {
            throw BackupDamaged(failure)
        } finally {
            vault.discardUncommitted(staged)
            // If the transaction rolled back, old rows still exist and retain their files.
            vault.discardUncommitted(obsolete)
        }
    }

    private suspend fun restoreNotebook(input: DataInputStream, key: SecretKey, tick: () -> Unit): Int {
        val folders = readFolders(input)
        val mapped = newIds(folders)
        for (folder in folders) {
            tick()
            val value = remapFolder(folder, mapped)
            notebook.addFolder(FolderRow(value.id, enc(key, "folder", value.id, NotebookCodec.folder(value))))
        }
        val count = input.count()
        val seen = hashSetOf<String>()
        repeat(count) {
            tick()
            val original = input.recordId()
            if (!seen.add(original)) throw InvalidStream()
            val header = NotebookCodec.header(original, input.field(SMALL_FIELD))
            val id = newRecordId()
            val remapped = header.copy(id = id, folderId = reference(header.folderId, mapped))
            val body = input.field(BODY_FIELD)
            try {
                NotebookCodec.body(body)
                notebook.insertRestored(NoteRow(id,
                    enc(key, "header", id, NotebookCodec.header(remapped)), enc(key, "body", id, body)))
            } finally {
                body.fill(0)
            }
        }
        return count
    }

    private suspend fun restoreVault(
        input: DataInputStream, key: SecretKey, tick: () -> Unit, staged: MutableList<String>,
        progress: (BackupPhase, Long) -> Unit
    ): Int {
        val folders = readFolders(input)
        val mapped = newIds(folders)
        for (folder in folders) {
            tick()
            store.addFolder(vault.encodeFolder(key, remapFolder(folder, mapped)))
        }
        val count = input.count()
        val seen = hashSetOf<String>()
        var completed = 0L
        repeat(count) {
            tick()
            val old = input.recordId()
            if (!seen.add(old)) throw InvalidStream()
            val source = VaultCodec.item(old, input.field(SMALL_FIELD))
            val id = newRecordId().also(staged::add)
            val copied = source.copy(id = id, folderId = reference(source.folderId, mapped))
            vault.objects.requireSpace(copied.size)
            val size = vault.objects.write(id, key, tick) { target ->
                transfer(input, target, copied.size, exact = true) { progress(BackupPhase.RESTORE, completed + it) }
            }
            completed += size
            store.addFiles(listOf(vault.encode(key, copied)))
        }
        return count
    }

    private fun readFolders(input: DataInputStream): List<Folder> =
        readBackupFolders(input)

    private fun newIds(folders: List<Folder>): Map<String, String> = folders.associate { it.id to newRecordId() }

    private fun remapFolder(folder: Folder, ids: Map<String, String>): Folder =
        folder.copy(id = ids.getValue(folder.id), parentId = reference(folder.parentId, ids))

    private fun reference(id: String?, ids: Map<String, String>): String? {
        if (id == null) return null
        return ids[id] ?: throw InvalidStream("Missing folder")
    }

    private suspend fun enc(key: SecretKey, type: String, id: String, value: ByteArray): ByteArray =
        try {
            AesGcm.seal(key, value, notebookAad(type, id), nonces.take())
        } finally {
            value.fill(0)
        }

    private inline fun <T> dec(
        key: SecretKey, type: String, id: String, value: ByteArray, decode: (ByteArray) -> T
    ): T {
        val plain = AesGcm.open(key, value, notebookAad(type, id))
        return try {
            decode(plain)
        } finally {
            plain.fill(0)
        }
    }

    private fun stagingFile(): File {
        cleanTemporary()
        if (!tempDirectory.isDirectory && !tempDirectory.mkdirs() && !tempDirectory.isDirectory) {
            throw IOException("Cannot open private staging directory")
        }
        return File.createTempFile("verified-", ".spbackup", tempDirectory)
    }

    private fun cleanTemporary() {
        if (cleaned) return
        tempDirectory.listFiles()?.filter { it.isFile && it.name.startsWith("verified-") && it.extension == "spbackup" }
            ?.forEach(File::delete)
        cleaned = true
    }

    private suspend fun applyPending(): Boolean = try {
        val values = store.state(VaultRepository.PENDING_SETTINGS)
        if (values != null) {
            // Older pending settings are deliberately restricted to the theme too.
            settings.theme(ThemeChoice.valueOf(values.substringBefore('|')))
            store.clearState(VaultRepository.PENDING_SETTINGS)
        }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun serialize(value: UserSettings): String =
        "${value.theme.name}|${value.autoLock.name}|${value.secureWindow}"

}
