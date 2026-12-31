package com.silentpocket.app.data

import com.silentpocket.app.security.AesGcm
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.security.VaultSession
import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class InvalidNotebookAction : IllegalStateException()
internal class UnreadableRecord : IOException()
internal class FolderNotEmpty : IllegalStateException()

internal class NotebookRepository(
    private val dao: () -> NotebookDao,
    private val nonces: NonceAllocator,
    private val session: VaultSession,
    private val writers: Mutex = Mutex(),
    private val journal: DraftJournal? = null
) {

    fun observe(token: Long): Flow<Notebook> {
        val notebook = dao()
        return combine(notebook.headers(), notebook.folders()) { notes, folders ->
            withKey(token) { key ->
                var damaged = 0
                val headers = notes.mapNotNull { row ->
                    currentCoroutineContext().ensureActive()
                    readable { header(key, row.id, row.header) }.also { if (it == null) damaged++ }
                }
                val allFolders = folders.mapNotNull { row ->
                    currentCoroutineContext().ensureActive()
                    readable {
                        open(key, row.record, "folder", row.id) { NotebookCodec.folder(row.id, it) }
                    }.also { if (it == null) damaged++ }
                }
                Notebook(headers, allFolders, damaged)
            }
        }.flowOn(Dispatchers.IO)
    }

    suspend fun read(token: Long, id: String): Note = withContext(Dispatchers.IO) {
        withKey(token) { key ->
            val row = dao().note(id) ?: throw InvalidNotebookAction()
            readable {
                Note(header(key, row.id, row.header), open(key, row.body, "body", id, NotebookCodec::body))
            } ?: throw UnreadableRecord()
        }
    }

    suspend fun findBodies(token: Long, ids: List<String>, query: String): Set<String> =
        withContext(Dispatchers.IO) {
            withKey(token) { key ->
                val matching = mutableSetOf<String>()
                for (batch in ids.chunked(24)) {
                    for (row in dao().bodies(batch)) {
                        currentCoroutineContext().ensureActive()
                        val matches = readable {
                            open(key, row.body, "body", row.id) {
                                NotebookCodec.body(it).contains(query, ignoreCase = true)
                            }
                        }
                        if (matches == true) matching.add(row.id)
                    }
                }
                matching
            }
        }

    suspend fun save(token: Long, draft: Draft): Boolean = write {
        withKey(token) { key -> saveProtected(key, draft) }
    }

    /** Finishes only the captured edit that was authorized before the session closed. */
    suspend fun finishLockedSave(keyBytes: ByteArray, draft: Draft) = write {
        saveProtected(AesGcm.key(keyBytes), draft)
    }

    suspend fun recoverDraft(token: Long): Draft? = write {
        withKey(token) { key -> journal?.read(key) }
    }

    suspend fun discardDraft(token: Long) = write {
        withKey(token) { journal?.clear() }
    }

    private suspend fun saveProtected(key: SecretKey, draft: Draft): Boolean {
        try {
            journal?.put(key, draft)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw DraftNotProtected(failure)
        }
        // If Room fails (including disk full), the authenticated journal stays intact.
        val saved = saveDraft(key, draft)
        journal?.clear()
        return saved
    }

    suspend fun pin(token: Long, id: String) = changeHeader(token, id) {
        checkActive(it).copy(pinned = !it.pinned)
    }

    suspend fun favorite(token: Long, id: String) = changeHeader(token, id) {
        checkActive(it).copy(favorite = !it.favorite)
    }

    suspend fun trash(token: Long, id: String) = batch(token, setOf(id), BatchAction.TRASH)

    suspend fun batch(token: Long, ids: Set<String>, action: BatchAction) = write {
        withKey(token) { key ->
            val changes = ids.map { id ->
                currentCoroutineContext().ensureActive()
                check(session.opened.value == token)
                val row = dao().note(id) ?: throw InvalidNotebookAction()
                val old = header(key, id, row.header)
                val next = when (action) {
                    BatchAction.STAR, BatchAction.UNSTAR -> checkActive(old).copy(favorite = action == BatchAction.STAR)
                    BatchAction.TRASH -> checkActive(old).copy(trashedAt = System.currentTimeMillis())
                    BatchAction.RESTORE -> {
                        if (old.trashedAt == null) throw InvalidNotebookAction()
                        old.copy(trashedAt = null)
                    }
                }
                HeaderRow(id, seal(key, NotebookCodec.header(next), "header", id))
            }
            check(session.opened.value == token)
            dao().applyHeaders(changes, action == BatchAction.TRASH)
        }
    }

    suspend fun restore(token: Long, id: String) = changeHeader(token, id) {
        if (it.trashedAt == null) throw InvalidNotebookAction()
        it.copy(trashedAt = null)
    }

    suspend fun move(token: Long, id: String, folder: String?) = changeHeader(token, id) {
        checkFolder(folder)
        checkActive(it).copy(folderId = folder)
    }

    suspend fun erase(token: Long, id: String) = write {
        withKey(token) { key ->
            val row = dao().note(id) ?: throw InvalidNotebookAction()
            if (header(key, id, row.header).trashedAt == null) throw InvalidNotebookAction()
            check(dao().erase(id) == 1)
        }
    }

    suspend fun addFolder(token: Long, name: String, parent: String?): Unit = write {
        withKey(token) { key ->
            requireFolderName(name)
            checkFolder(parent)
            val folder = Folder(newRecordId(), name.trim(), parent)
            dao().addFolder(FolderRow(folder.id, seal(key, NotebookCodec.folder(folder), "folder", folder.id)))
        }
    }

    suspend fun renameFolder(token: Long, id: String, name: String): Unit = write {
        withKey(token) { key ->
            requireFolderName(name)
            val row = dao().folder(id) ?: throw InvalidNotebookAction()
            val folder = open(key, row.record, "folder", id) { NotebookCodec.folder(id, it) }
            val packet = seal(key, NotebookCodec.folder(folder.copy(name = name.trim())), "folder", id)
            check(dao().updateFolder(id, packet) == 1)
        }
    }

    suspend fun deleteEmptyFolder(token: Long, id: String) = write {
        withKey(token) { key ->
            checkFolder(id)
            // Fail closed on unreadable headers: they may reference this folder.
            for (row in dao().allFolders()) {
                currentCoroutineContext().ensureActive()
                val folder = open(key, row.record, "folder", row.id) { NotebookCodec.folder(row.id, it) }
                if (folder.parentId == id) throw FolderNotEmpty()
            }
            for (row in dao().allHeaders()) {
                currentCoroutineContext().ensureActive()
                if (header(key, row.id, row.header).folderId == id) throw FolderNotEmpty()
            }
            if (journal?.read(key)?.parent == id) throw FolderNotEmpty()
            if (session.opened.value != token) throw com.silentpocket.app.security.SessionClosed()
            check(dao().deleteFolder(id) == 1)
        }
    }

    private suspend fun saveDraft(key: SecretKey, draft: Draft): Boolean {
        require(draft.title.length <= NoteLimits.TITLE && draft.body.length <= NoteLimits.BODY)
        val old = dao().note(draft.id)
        if (old == null && draft.title.isBlank() && draft.body.isBlank()) return false
        val now = System.currentTimeMillis()
        val previous = old?.let { checkActive(header(key, it.id, it.header)) }
        if (previous == null) checkFolder(draft.parent)
        val initial = previous ?: NoteHeader(draft.id, "", "", now, now, draft.parent)
        val header = initial.copy(title = draft.title, preview = draft.body.takeText(NoteLimits.PREVIEW),
            modifiedAt = now.coerceAtLeast(initial.modifiedAt))
        val encodedHeader = seal(key, NotebookCodec.header(header), "header", draft.id)
        val encodedBody = seal(key, draft.body.encodeToByteArray(), "body", draft.id)
        dao().save(NoteRow(draft.id, encodedHeader, encodedBody))
        return true
    }

    private suspend fun changeHeader(
        token: Long,
        id: String,
        transform: suspend (NoteHeader) -> NoteHeader
    ) = write {
        withKey(token) { key ->
            val row = dao().note(id) ?: throw InvalidNotebookAction()
            val current = header(key, id, row.header)
            val updated = transform(current)
            val packet = seal(key, NotebookCodec.header(updated), "header", id)
            check(dao().updateHeader(id, packet) == 1)
        }
    }

    private suspend fun checkFolder(id: String?) {
        if (id != null && dao().folder(id) == null) throw InvalidNotebookAction()
    }

    private fun requireFolderName(name: String) {
        if (name.isBlank() || name.length > NoteLimits.FOLDER) throw InvalidNotebookAction()
    }

    private fun checkActive(note: NoteHeader): NoteHeader {
        if (note.trashedAt != null) throw InvalidNotebookAction()
        return note
    }

    private fun header(key: SecretKey, id: String, packet: ByteArray) =
        open(key, packet, "header", id) { NotebookCodec.header(id, it) }

    private suspend fun seal(key: SecretKey, data: ByteArray, field: String, id: String): ByteArray =
        try {
            AesGcm.seal(key, data, notebookAad(field, id), nonces.take())
        } finally {
            data.fill(0)
        }

    private inline fun <T> open(
        key: SecretKey,
        packet: ByteArray,
        field: String,
        id: String,
        decode: (ByteArray) -> T
    ): T {
        val plaintext = AesGcm.open(key, packet, notebookAad(field, id))
        return try {
            decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private inline fun <T> readable(block: () -> T): T? = try {
        block()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend inline fun <T> withKey(token: Long, block: (SecretKey) -> T): T {
        val raw = session.copyKey(token)
        return try {
            block(AesGcm.key(raw))
        } finally {
            raw.fill(0)
        }
    }

    private suspend fun <T> write(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        writers.withLock { block() }
    }
}

internal fun notebookAad(field: String, id: String): ByteArray =
    "SilentPocket/notebook/v1/$field/$id".encodeToByteArray()
