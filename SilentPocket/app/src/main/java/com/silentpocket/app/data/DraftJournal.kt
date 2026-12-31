package com.silentpocket.app.data

import android.util.AtomicFile
import com.silentpocket.app.security.AesGcm
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.vault.RECORD_ID
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import javax.crypto.SecretKey

internal class DraftNotProtected(cause: Throwable) : IOException("Could not protect latest draft", cause)

/** A single encrypted recovery slot, accessed only under the shared database writer mutex.
 *  The independent file does not depend on Room being writable. Never erase before a committed save.
 */
internal class DraftJournal(private val file: File, private val nonces: NonceAllocator) {
    private val atomic = AtomicFile(file)
    fun exists(): Boolean = file.exists() || File(file.path + ".bak").exists()

    suspend fun put(key: SecretKey, draft: Draft) {
        val plain = DraftCodec.encode(draft)
        val packet = try {
            AesGcm.seal(key, plain, AAD, nonces.take())
        } finally { plain.fill(0) }
        val stream = atomic.startWrite()
        try {
            stream.write(packet)
            stream.fd.sync()
            atomic.finishWrite(stream)
        } catch (failure: Throwable) {
            atomic.failWrite(stream)
            throw failure
        }
        // AtomicFile can log a failed rename rather than propagate it.
        if (!atomic.readFully().contentEquals(packet)) throw IOException("Draft commit not confirmed")
    }

    fun read(key: SecretKey): Draft? {
        if (!exists()) return null
        val packet = atomic.openRead().use {
            it.readNBytes(NoteLimits.BODY * 3 + 4097).also { bytes ->
                if (bytes.size > NoteLimits.BODY * 3 + 4096) throw IOException("Oversized draft")
            }
        }
        val plain = AesGcm.open(key, packet, AAD)
        return try { DraftCodec.decode(plain) } finally { plain.fill(0) }
    }

    fun clear() {
        atomic.delete()
        if (exists()) throw IOException("Cannot clear recovery slot")
    }

    private companion object {
        val AAD = "SilentPocket/draft/v1".encodeToByteArray()
    }
}

internal object DraftCodec {
    fun encode(draft: Draft): ByteArray {
        check(RECORD_ID.matches(draft.id) && (draft.parent == null || RECORD_ID.matches(draft.parent)))
        require(draft.title.length <= NoteLimits.TITLE && draft.body.length <= NoteLimits.BODY)
        val buffer = ByteArrayOutputStream()
        val body = draft.body.encodeToByteArray()
        try {
            DataOutputStream(buffer).use {
                it.writeByte(1)
                it.writeUTF(draft.id)
                it.writeUTF(draft.parent.orEmpty())
                it.writeUTF(draft.title)
                it.writeInt(body.size)
                it.write(body)
            }
            return buffer.toByteArray()
        } finally { body.fill(0) }
    }

    fun decode(bytes: ByteArray): Draft = DataInputStream(ByteArrayInputStream(bytes)).use {
        require(it.readUnsignedByte() == 1)
        val id = it.readUTF()
        val parent = it.readUTF().ifEmpty { null }
        val title = it.readUTF()
        val size = it.readInt()
        require(RECORD_ID.matches(id) && (parent == null || RECORD_ID.matches(parent)) &&
            title.length <= NoteLimits.TITLE && size in 0..NoteLimits.BODY * 3)
        val body = ByteArray(size).also(it::readFully)
        try {
            val result = Draft(id, title, NotebookCodec.body(body), parent)
            require(it.read() == -1)
            result
        } finally { body.fill(0) }
    }
}
