package com.silentpocket.app.vault

import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.NotebookCodec
import com.silentpocket.app.data.takeText
import com.silentpocket.app.security.ChunkedAead
import com.silentpocket.app.security.InvalidStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Locale

internal data class VaultItem(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val created: Long,
    val modified: Long,
    val folderId: String?,
    val favorite: Boolean = false,
    val trashed: Long? = null
) {
    val previewable: Boolean
        get() = mime in PREVIEW_TYPES

    private companion object {
        val PREVIEW_TYPES = setOf("application/pdf", "image/jpeg", "image/png", "image/webp")
    }
}

internal data class VaultContents(
    val files: List<VaultItem> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val damaged: Int = 0
)

internal data class StorageInfo(
    val notes: Int,
    val files: Int,
    val folders: Int,
    val stored: Long,
    val free: Long,
    val lastBackup: Long?,
    val lastVerifiedBackup: Long? = null
)

internal enum class VaultScope { FILES, FOLDERS, FAVORITES, TRASH }
internal enum class VaultSort { MODIFIED, NAME, SIZE, CREATED }

internal class VaultAction : IllegalStateException()
internal class VaultNoSpace : java.io.IOException()
internal class VaultUnreadable(cause: Throwable? = null) : java.io.IOException("Unreadable vault file", cause)

internal const val VAULT_NAME_LIMIT = 200
internal val RECORD_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

internal fun normalizeName(value: String, fallback: String): String =
    value.filterNot { it.isISOControl() || it == '/' || it == '\\' }
        .trim().takeText(VAULT_NAME_LIMIT).trim().ifBlank { fallback }

internal fun regularMime(suggested: String?, name: String): String {
    val mime = suggested.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
    if (mime != "application/octet-stream" && MIME.matches(mime)) return mime
    return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "txt" -> "text/plain"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}

private val MIME = Regex("[a-z0-9][a-z0-9._+&^-]{0,126}/[a-z0-9][a-z0-9._+&^-]{0,126}")

internal object VaultCodec {
    fun item(value: VaultItem): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeByte(1)
            it.writeUTF(value.name)
            it.writeUTF(value.mime)
            it.writeLong(value.size)
            it.writeLong(value.created)
            it.writeLong(value.modified)
            it.writeUTF(value.folderId.orEmpty())
            it.writeBoolean(value.favorite)
            it.writeLong(value.trashed ?: -1)
        }
        return bytes.toByteArray()
    }

    fun item(id: String, bytes: ByteArray): VaultItem = DataInputStream(ByteArrayInputStream(bytes)).use {
        if (it.readUnsignedByte() != 1) throw InvalidStream()
        val entry = VaultItem(id, it.readUTF(), it.readUTF(), it.readLong(), it.readLong(), it.readLong(),
            it.readUTF().ifEmpty { null }, it.readBoolean(), it.readLong().takeIf { value -> value >= 0 })
        if (entry.name.isBlank() || entry.name != normalizeName(entry.name, "") || !MIME.matches(entry.mime) ||
            entry.size !in 0..ChunkedAead.MAX_BYTES || it.available() != 0) throw InvalidStream()
        entry
    }

    fun folder(value: Folder): ByteArray = NotebookCodec.folder(value)
    fun folder(id: String, bytes: ByteArray): Folder = NotebookCodec.folder(id, bytes)
}
