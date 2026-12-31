package com.silentpocket.app.vault

import androidx.room.withTransaction

import com.silentpocket.app.data.BatchAction
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.NoteLimits
import com.silentpocket.app.data.NotebookCodec
import com.silentpocket.app.data.NotebookDb
import com.silentpocket.app.data.VaultDao
import com.silentpocket.app.data.VaultFolderRow
import com.silentpocket.app.data.VaultRow
import com.silentpocket.app.data.newRecordId
import com.silentpocket.app.data.notebookAad
import com.silentpocket.app.security.AesGcm
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.security.SessionClosed
import com.silentpocket.app.security.VaultSession
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class VaultRepository(
    private val context: Context,
    private val database: () -> NotebookDb,
    private val session: VaultSession,
    private val nonces: NonceAllocator,
    private val writers: Mutex,
    private val root: File = context.noBackupFilesDir,
    syncDirectory: (File) -> Unit = ::syncVaultDirectory
) {
    internal val objects = VaultFiles(File(root, "vault-objects"), "vault", nonces, syncDirectory)
    internal val scanPages = VaultFiles(File(root, "scan-staging"), "scan", nonces, syncDirectory)
    internal val dao: VaultDao get() = database().vault()
    private val resolver: ContentResolver get() = context.contentResolver
    private var initialized = false

    suspend fun cleanupOnOpen(token: Long) = write(token) { _, _ ->
        if (!initialized) {
            objects.cleanup(dao.fileIds().toSet())
            scanPages.cleanup(emptySet())
            initialized = true
        }
    }

    fun observe(token: Long): Flow<VaultContents> = combine(dao.files(), dao.folders()) { rows, folders ->
        withKey(token) { key, tick ->
            var damaged = 0
            val files = rows.mapNotNull { row ->
                tick()
                safely { decode(key, row) }.also { if (it == null) damaged++ }
            }
            val tree = folders.mapNotNull { row ->
                tick()
                safely { decodeFolder(key, row) }.also { if (it == null) damaged++ }
            }
            VaultContents(files, tree, damaged)
        }
    }.flowOn(Dispatchers.IO)

    suspend fun importFiles(
        token: Long,
        uris: List<Uri>,
        parent: String?,
        fallback: String,
        onCommitted: () -> Unit = {},
        progress: (index: Int, count: Int, bytes: Long, total: Long?) -> Unit
    ): Int = write(token) { key, tick ->
        requireFolder(parent)
        val sources = uris.distinct()
        if (sources.isEmpty() || sources.size > 2000) throw VaultAction()
        // Validate the complete selection before reading the first document.
        sources.forEach(::requireContent)
        val prepared = mutableListOf<VaultRow>()
        val stagedIds = mutableListOf<String>()
        try {
            for ((index, uri) in sources.withIndex()) {
                tick()
                val meta = documentMetadata(uri, fallback)
                val id = newRecordId().also(stagedIds::add)
                if (meta.size != null) objects.requireSpace(meta.size)
                progress(index + 1, sources.size, 0, meta.size)
                val written = objects.write(id, key, tick) { output ->
                    openInput(uri).use { input ->
                        transfer(input, output) { progress(index + 1, sources.size, it, meta.size) }
                    }
                }
                if (meta.size != null && written != meta.size) throw VaultUnreadable()
                val time = now()
                prepared.add(encode(key, VaultItem(id, meta.name, meta.mime, written, time, time, parent)))
            }
            tick()
            withContext(NonCancellable) {
                database().withTransaction {
                    tick()
                    dao.addFiles(prepared)
                    tick()
                }
                onCommitted()
                prepared.size
            }
        } finally {
            discardUncommitted(stagedIds)
        }
    }

    suspend fun createGenerated(
        token: Long,
        name: String,
        mime: String,
        parent: String?,
        generate: suspend (key: SecretKey, tick: () -> Unit, target: OutputStream) -> Unit
    ): Unit = write(token) { key, tick ->
        requireFolder(parent)
        val id = newRecordId()
        try {
            val size = objects.write(id, key, tick) { generate(key, tick, it) }
            val date = now()
            tick()
            dao.addFiles(listOf(encode(key, VaultItem(id, name, mime, size, date, date, parent))))
        } finally {
            discardUncommitted(listOf(id))
        }
    }

    suspend fun export(
        token: Long, id: String, destination: Uri,
        onIncomplete: () -> Unit = {}, onWritten: () -> Unit = {},
        progress: (Long, Long) -> Unit
    ) {
        write(token) { key, tick ->
            val item = active(readItem(key, id))
            verified(item, key, tick).use { source ->
                progress(0, source.size)
                tick()
                writeNewDocument(destination, onIncomplete) { target ->
                    transfer(source.stream(), target, source.size, exact = true) {
                        tick()
                        progress(it, source.size)
                    }
                    tick()
                }
                onWritten()
            }
        }
    }

    suspend fun openVerified(token: Long, id: String, viewing: () -> Unit): Pair<VaultItem, VerifiedFile> {
        var opened: VerifiedFile? = null
        try {
            return withContext(Dispatchers.IO) {
                withKey(token) { key, tick ->
                    val item = active(readItem(key, id))
                    val source = verified(item, key, tick) {
                        viewing()
                        if (session.opened.value != token) throw SessionClosed()
                    }
                    opened = source
                    item to source
                }
            }
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
            throw failure
        }
    }

    suspend fun copy(token: Long, id: String, parent: String?, progress: (Long, Long) -> Unit): Unit =
        write(token) { key, tick ->
            requireFolder(parent)
            val item = active(readItem(key, id))
            objects.requireSpace(item.size)
            val destination = newRecordId()
            try {
                val size = verified(item, key, tick).use { source ->
                    objects.write(destination, key, tick) { output ->
                        transfer(source.stream(), output, source.size, exact = true) { progress(it, source.size) }
                    }
                }
                val date = now()
                tick()
                val duplicate = item.copy(id = destination, size = size, folderId = parent, created = date,
                    modified = date, favorite = false)
                dao.addFiles(listOf(encode(key, duplicate)))
            } finally {
                discardUncommitted(listOf(destination))
            }
        }

    suspend fun rename(token: Long, id: String, name: String) = change(token, id) {
        val clean = normalizeName(name, "")
        if (clean.isBlank()) throw VaultAction()
        active(it).copy(name = clean, modified = now())
    }

    suspend fun move(token: Long, id: String, parent: String?) = change(token, id) {
        requireFolder(parent)
        active(it).copy(folderId = parent, modified = now())
    }

    suspend fun favorite(token: Long, id: String) = change(token, id) {
        active(it).copy(favorite = !it.favorite)
    }

    suspend fun trash(token: Long, id: String) = batch(token, setOf(id), BatchAction.TRASH)

    suspend fun batch(token: Long, ids: Set<String>, action: BatchAction) = write(token) { key, tick ->
        val changes = ids.map { id ->
            tick()
            val old = readItem(key, id)
            val next = when (action) {
                BatchAction.STAR, BatchAction.UNSTAR -> active(old).copy(favorite = action == BatchAction.STAR)
                BatchAction.TRASH -> active(old).copy(trashed = now())
                BatchAction.RESTORE -> {
                    if (old.trashed == null) throw VaultAction()
                    old.copy(trashed = null)
                }
            }
            encode(key, next)
        }
        tick()
        dao.applyFiles(changes, action == BatchAction.TRASH)
    }

    suspend fun restore(token: Long, id: String) = change(token, id) {
        if (it.trashed == null) throw VaultAction()
        it.copy(trashed = null)
    }

    suspend fun erase(token: Long, id: String) = write(token) { key, tick ->
        if (readItem(key, id).trashed == null) throw VaultAction()
        tick()
        check(dao.eraseFile(id) == 1)
        objects.erase(id)
    }

    suspend fun addFolder(token: Long, name: String, parent: String?) = write(token) { key, tick ->
        requireFolder(parent)
        val folder = Folder(newRecordId(), folderName(name), parent)
        tick()
        dao.addFolder(encodeFolder(key, folder))
    }

    suspend fun renameFolder(token: Long, id: String, name: String) = write(token) { key, tick ->
        val old = decodeFolder(key, dao.folder(id) ?: throw VaultAction())
        val row = encodeFolder(key, old.copy(name = folderName(name)))
        tick()
        check(dao.updateFolder(id, row.record) == 1)
    }

    suspend fun deleteEmptyFolder(token: Long, id: String) = write(token) { key, tick ->
        requireFolder(id)
        for (row in dao.allFolders()) {
            tick()
            if (decodeFolder(key, row).parentId == id) throw com.silentpocket.app.data.FolderNotEmpty()
        }
        for (row in dao.allFiles()) {
            tick()
            if (decode(key, row).folderId == id) throw com.silentpocket.app.data.FolderNotEmpty()
        }
        tick()
        check(dao.deleteFolder(id) == 1)
    }

    suspend fun information(token: Long): StorageInfo = withContext(Dispatchers.IO) {
        withKey(token) { key, tick ->
            val notes = database().notebook()
            var liveNotes = 0
            for (row in notes.allHeaders()) {
                tick()
                val id = row.id
                safely {
                    val plain = AesGcm.open(key, row.header, notebookAad("header", id))
                    try {
                        if (NotebookCodec.header(id, plain).trashedAt == null) liveNotes++
                    } finally {
                        plain.fill(0)
                    }
                }
            }
            val files = dao.allFiles().mapNotNull { safely { decode(key, it) } }.count { it.trashed == null }
            val groups = notes.allFolders().size + dao.allFolders().size
            val dbFile = context.getDatabasePath(NotebookDb.FILE_NAME)
            val disk = objects.diskBytes() + dbFile.length() + File(dbFile.path + "-wal").length() +
                File(dbFile.path + "-journal").length() + File(dbFile.path + "-shm").length()
            StorageInfo(liveNotes, files, groups, disk, StatFs(root.path).availableBytes,
                dao.state(LAST_BACKUP)?.toLongOrNull(), dao.state(LAST_VERIFIED_BACKUP)?.toLongOrNull())
        }
    }

    internal suspend fun <T> write(token: Long, operation: suspend (SecretKey, () -> Unit) -> T): T =
        withContext(Dispatchers.IO) { writers.withLock { withKey(token, operation) } }

    internal suspend fun encode(key: SecretKey, value: VaultItem): VaultRow =
        VaultRow(value.id, seal(key, value.id, "file", VaultCodec.item(value)))

    internal suspend fun encodeFolder(key: SecretKey, value: Folder): VaultFolderRow =
        VaultFolderRow(value.id, seal(key, value.id, "folder", VaultCodec.folder(value)))

    internal fun decode(key: SecretKey, row: VaultRow): VaultItem =
        decodeRecord(key, row.id, "file", row.record) { VaultCodec.item(row.id, it) }

    internal fun decodeFolder(key: SecretKey, row: VaultFolderRow): Folder =
        decodeRecord(key, row.id, "folder", row.record) { VaultCodec.folder(row.id, it) }

    internal fun verified(item: VaultItem, key: SecretKey, tick: () -> Unit, reads: (() -> Unit)? = null): VerifiedFile =
        try {
            val source = objects.openVerified(item.id, key, item.size, tick)
            if (reads != null) source.guardReads(reads)
            source
        } catch (failure: GeneralSecurityException) {
            throw VaultUnreadable(failure)
        } catch (failure: IOException) {
            throw VaultUnreadable(failure)
        }

    internal suspend fun discardUncommitted(ids: Collection<String>) = withContext(NonCancellable + Dispatchers.IO) {
        try {
            for (id in ids) if (dao.file(id) == null) objects.erase(id)
        } catch (_: Exception) {
            // Recover on next process start from the database, which owns visibility.
        }
    }

    internal fun openInput(uri: Uri): InputStream {
        requireContent(uri)
        return resolver.openInputStream(uri) ?: throw IOException("Cannot open selected document")
    }

    internal suspend fun writeNewDocument(uri: Uri, onIncomplete: () -> Unit = {},
        block: suspend (OutputStream) -> Unit) {
        requireContent(uri)
        // A provider can deny opening a URI. Never request deletion unless we
        // actually obtained its output stream for this newly created document.
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write selected document")
        var complete = false
        try {
            output.use { block(it) }
            complete = true
        } finally {
            if (!complete) {
                try {
                    if (!DocumentsContract.deleteDocument(resolver, uri)) onIncomplete()
                } catch (_: Exception) {
                    // Providers may reject deletion of an incomplete, newly created document.
                    onIncomplete()
                }
            }
        }
    }

    private suspend fun <T> withKey(token: Long, block: suspend (SecretKey, () -> Unit) -> T): T {
        val ctx = currentCoroutineContext()
        val tick = {
            ctx.ensureActive()
            if (session.opened.value != token) throw SessionClosed()
        }
        tick()
        val raw = session.copyKey(token)
        return try {
            block(AesGcm.key(raw), tick)
        } finally {
            raw.fill(0)
        }
    }

    private suspend fun change(token: Long, id: String, update: suspend (VaultItem) -> VaultItem) =
        write(token) { key, tick ->
            val next = encode(key, update(readItem(key, id)))
            tick()
            check(dao.updateFile(id, next.record) == 1)
        }

    private suspend fun readItem(key: SecretKey, id: String): VaultItem =
        decode(key, dao.file(id) ?: throw VaultAction())

    private fun active(item: VaultItem): VaultItem {
        if (item.trashed != null) throw VaultAction()
        return item
    }

    private fun folderName(value: String): String {
        val name = normalizeName(value, "")
        if (name.isBlank() || name.length > NoteLimits.FOLDER) throw VaultAction()
        return name
    }

    private suspend fun requireFolder(id: String?) {
        if (id != null && dao.folder(id) == null) throw VaultAction()
    }

    private suspend fun seal(key: SecretKey, id: String, type: String, plaintext: ByteArray): ByteArray =
        try {
            AesGcm.seal(key, plaintext, recordAad(id, type), nonces.take())
        } finally {
            plaintext.fill(0)
        }

    private inline fun <T> decodeRecord(
        key: SecretKey, id: String, type: String, ciphertext: ByteArray, decode: (ByteArray) -> T
    ): T {
        val plaintext = AesGcm.open(key, ciphertext, recordAad(id, type))
        return try {
            decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun recordAad(id: String, type: String) = "SilentPocket/vault/metadata/v1/$type/$id".encodeToByteArray()

    private fun requireContent(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) throw VaultAction()
    }

    private data class DocumentMetadata(val name: String, val mime: String, val size: Long?)

    private fun documentMetadata(uri: Uri, fallback: String): DocumentMetadata {
        var title = fallback
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameColumn >= 0) title = cursor.getString(nameColumn) ?: fallback
                    val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                        size = cursor.getLong(sizeColumn).takeIf { it >= 0 }
                    }
                }
            }
        val clean = normalizeName(title, fallback)
        return DocumentMetadata(clean, regularMime(resolver.getType(uri), clean), size)
    }

    private inline fun <T> safely(decode: () -> T): T? = try {
        decode()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun now(): Long = System.currentTimeMillis().coerceAtLeast(0)

    companion object {
        const val LAST_BACKUP = "last_backup"
        const val LAST_VERIFIED_BACKUP = "last_verified_backup"
        const val PENDING_SETTINGS = "restore_settings"
    }
}
