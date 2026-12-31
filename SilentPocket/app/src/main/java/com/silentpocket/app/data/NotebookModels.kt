package com.silentpocket.app.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

internal data class NoteHeader(
    val id: String,
    val title: String,
    val preview: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val folderId: String?,
    val pinned: Boolean = false,
    val favorite: Boolean = false,
    val trashedAt: Long? = null
)

internal data class Note(val header: NoteHeader, val body: String)
internal data class Folder(val id: String, val name: String, val parentId: String?)
internal data class Draft(val id: String, val title: String, val body: String, val parent: String?)

internal data class Notebook(
    val notes: List<NoteHeader> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val damaged: Int = 0
)

internal enum class BatchAction { STAR, UNSTAR, TRASH, RESTORE }
internal enum class SortOrder { UPDATED, CREATED, TITLE }

internal object NoteLimits {
    const val TITLE = 180
    const val PREVIEW = 180
    const val BODY = 65_536
    const val FOLDER = 100
}

internal fun String.takeText(limit: Int): String {
    if (length <= limit) return this
    val safeEnd = if (limit > 0 && this[limit - 1].isHighSurrogate() && this[limit].isLowSurrogate())
        limit - 1 else limit
    return substring(0, safeEnd)
}

internal fun newRecordId(): String = UUID.randomUUID().toString()

internal fun Folder.path(folders: List<Folder>): String = path(folders.associateBy(Folder::id))

internal fun Folder.path(index: Map<String, Folder>): String {
    val lineage = ArrayDeque<String>()
    val visited = mutableSetOf<String>()
    var current: Folder? = this
    while (current != null && visited.add(current.id)) {
        if (lineage.size >= 12) {
            lineage.addFirst("…")
            break
        }
        lineage.addFirst(current.name)
        current = current.parentId?.let(index::get)
    }
    return lineage.joinToString(" / ")
}

internal object NotebookCodec {
    fun header(value: NoteHeader): ByteArray = encode {
        writeUTF(value.title)
        writeUTF(value.preview)
        writeLong(value.createdAt)
        writeLong(value.modifiedAt)
        writeUTF(value.folderId.orEmpty())
        writeBoolean(value.pinned)
        writeBoolean(value.favorite)
        writeLong(value.trashedAt ?: -1)
    }

    fun header(id: String, bytes: ByteArray): NoteHeader = decode(bytes) {
        NoteHeader(
            id, readUTF(), readUTF(), readLong(), readLong(), readUTF().ifEmpty { null },
            readBoolean(), readBoolean(), readLong().takeIf { it >= 0 }
        ).also {
            require(it.title.length <= NoteLimits.TITLE && it.preview.length <= NoteLimits.PREVIEW)
        }
    }

    fun folder(value: Folder): ByteArray = encode {
        writeUTF(value.name)
        writeUTF(value.parentId.orEmpty())
    }

    fun folder(id: String, bytes: ByteArray): Folder = decode(bytes) {
        Folder(id, readUTF(), readUTF().ifEmpty { null }).also {
            require(it.name.isNotBlank() && it.name.length <= NoteLimits.FOLDER)
        }
    }

    fun body(bytes: ByteArray): String = bytes.decodeToString(throwOnInvalidSequence = true).also {
        require(it.length <= NoteLimits.BODY)
    }

    private fun encode(write: DataOutputStream.() -> Unit): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use {
            it.writeByte(1)
            write.invoke(it)
        }
        return buffer.toByteArray()
    }

    private fun <T> decode(bytes: ByteArray, read: DataInputStream.() -> T): T =
        DataInputStream(ByteArrayInputStream(bytes)).use {
            if (it.readUnsignedByte() != 1) throw IOException("Unknown record version")
            val result = read.invoke(it)
            if (it.available() != 0) throw IOException("Unexpected record bytes")
            result
        }
}
