package com.silentpocket.app.vault

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.silentpocket.app.security.AesGcm
import com.silentpocket.app.security.ChunkedAead
import com.silentpocket.app.security.Credentials
import com.silentpocket.app.security.InvalidStream
import com.silentpocket.app.security.NonceAllocator
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.crypto.SecretKey
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Objects are immutable after publication. Only Room decides which durable objects are visible.
 * Temporary objects contain authenticated ciphertext in the same private directory.
 */
internal class VaultFiles(
    private val directory: File,
    private val namespace: String,
    private val nonces: NonceAllocator,
    private val syncDirectory: (File) -> Unit = ::syncVaultDirectory
) {
    suspend fun write(
        id: String,
        master: SecretKey,
        tick: () -> Unit,
        generate: suspend (OutputStream) -> Unit
    ): Long {
        provision()
        val destination = file(id)
        check(!destination.exists())
        val pending = File.createTempFile("writing-", ".part", directory)
        val rawKey = Credentials.randomBytes(AesGcm.KEY_BYTES)
        try {
            val context = context(id)
            val wrapped = AesGcm.seal(master, rawKey, context, nonces.take())
            val bytes = FileOutputStream(pending).use { output ->
                output.write(MAGIC)
                output.write(wrapped)
                ChunkedAead.Writer(output, AesGcm.key(rawKey), context, tick).use { stream ->
                    generate(stream)
                    tick()
                    stream.finish()
                    output.fd.sync()
                    stream.size
                }
            }
            tick()
            Files.move(pending.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            syncDirectory(directory)
            return bytes
        } finally {
            rawKey.fill(0)
            pending.delete()
        }
    }

    fun openVerified(id: String, master: SecretKey, size: Long, tick: () -> Unit): VerifiedFile {
        tick()
        val source = RandomAccessFile(file(id), "r")
        var accepted = false
        var raw: ByteArray? = null
        try {
            val header = ByteArray(MAGIC.size).also(source::readFully)
            if (!header.contentEquals(MAGIC)) throw InvalidStream()
            val wrapped = ByteArray(WRAPPED_SIZE).also(source::readFully)
            val context = context(id)
            val keyBytes = AesGcm.open(master, wrapped, context).also { raw = it }
            val key = AesGcm.key(keyBytes)
            val payloadAt = source.filePointer
            val input = ChunkedAead.Reader(RandomInput(source), key, context, tick)
            val verifiedSize = input.use { it.verify() }
            if (verifiedSize != size) throw InvalidStream("Unexpected authenticated size")
            val verified = VerifiedFile(source, payloadAt, verifiedSize, key, context, tick)
            accepted = true
            return verified
        } finally {
            raw?.fill(0)
            if (!accepted) source.close()
        }
    }

    fun requireSpace(bytes: Long) {
        provision()
        val overhead = (bytes / ChunkedAead.BLOCK + 2) * (4 + ChunkedAead.TAG) + 128
        if (bytes < 0 || bytes > ChunkedAead.MAX_BYTES || directory.usableSpace < bytes + overhead) {
            throw VaultNoSpace()
        }
    }

    fun cleanup(visible: Set<String>) {
        if (!directory.exists()) return
        val files = directory.listFiles() ?: throw IOException("Cannot list vault")
        for (path in files) {
            if (!path.isFile) continue
            val orphan = path.extension == EXTENSION && RECORD_ID.matches(path.nameWithoutExtension) &&
                path.nameWithoutExtension !in visible
            if (orphan || path.name.startsWith("writing-") && path.extension == "part") path.delete()
        }
    }

    fun erase(id: String) {
        file(id).delete()
    }

    fun diskBytes(): Long = directory.listFiles()?.filter { it.isFile }?.sumOf(File::length) ?: 0L

    private fun file(id: String): File {
        require(RECORD_ID.matches(id))
        return File(directory, "$id.$EXTENSION")
    }

    private fun context(id: String) = "SilentPocket/$namespace/stream/v1/$id".encodeToByteArray()

    private fun provision() {
        if (directory.isDirectory) return
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Cannot open private vault directory")
        directory.parentFile?.let(syncDirectory)
    }

    private companion object {
        val MAGIC = byteArrayOf(0x53, 0x50, 0x56, 1)
        const val WRAPPED_SIZE = 1 + AesGcm.IV_BYTES + AesGcm.KEY_BYTES + ChunkedAead.TAG
        const val EXTENSION = "spv"
    }
}

internal fun syncVaultDirectory(path: File) {
    try {
        val handle = Os.open(path.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0)
        try {
            if (!OsConstants.S_ISDIR(Os.fstat(handle).st_mode)) throw IOException("Expected vault directory")
            Os.fsync(handle)
        } finally {
            Os.close(handle)
        }
    } catch (failure: ErrnoException) {
        throw IOException("Cannot commit the encrypted file", failure)
    }
}

private class RandomInput(private val source: RandomAccessFile) : InputStream() {
    override fun read(): Int = source.read()
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int = source.read(bytes, offset, length)
}

internal class VerifiedFile(
    private val file: RandomAccessFile,
    private val payloadAt: Long,
    val size: Long,
    private val key: SecretKey,
    private val context: ByteArray,
    private val tick: () -> Unit
) : Closeable {
    private var closed = false
    private var cachedIndex = -1L
    private var cached = ByteArray(0)
    private var readGuard = tick

    @Synchronized
    fun guardReads(check: () -> Unit) {
        readGuard = check
    }

    @Synchronized
    fun readAt(position: Long, bytes: ByteArray, offset: Int, length: Int): Int {
        check(!closed)
        require(position >= 0 && offset >= 0 && length >= 0 && offset <= bytes.size - length)
        readGuard()
        val available = minOf(length.toLong(), (size - position).coerceAtLeast(0)).toInt()
        var copied = 0
        while (copied < available) {
            val absolute = position + copied
            val index = absolute / ChunkedAead.BLOCK
            val inside = (absolute % ChunkedAead.BLOCK).toInt()
            val block = block(index)
            val count = minOf(available - copied, block.size - inside)
            block.copyInto(bytes, offset + copied, inside, inside + count)
            copied += count
        }
        return copied
    }

    private fun block(index: Long): ByteArray {
        if (cachedIndex != index) {
            file.seek(payloadAt + index * ChunkedAead.STRIDE)
            val count = file.readInt()
            val expected = minOf(ChunkedAead.BLOCK.toLong(), size - index * ChunkedAead.BLOCK).toInt()
            if (count != expected) throw InvalidStream()
            val encrypted = ByteArray(ChunkedAead.ciphertextLength(count)).also(file::readFully)
            val plain = ChunkedAead.openBlock(key, context, index, count, encrypted)
            cached.fill(0)
            cached = plain
            cachedIndex = index
        }
        return cached
    }

    fun stream(): InputStream = object : InputStream() {
        private var position = 0L
        private val single = ByteArray(1)

        override fun read(): Int =
            if (read(single, 0, 1) == -1) -1 else (single[0].toInt() and 255).also { single[0] = 0 }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val count = readAt(position, bytes, offset, length)
            if (count == 0) return -1
            position += count
            return count
        }

        override fun skip(count: Long): Long {
            val skipped = count.coerceIn(0, size - position)
            position += skipped
            return skipped
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        cached.fill(0)
        file.close()
    }
}

/** Copies at most [limit] bytes. With exact size, preserves the next record in the input. */
internal suspend fun transfer(
    source: InputStream,
    target: OutputStream,
    limit: Long = ChunkedAead.MAX_BYTES,
    exact: Boolean = false,
    progress: (Long) -> Unit = {}
): Long {
    require(limit >= 0)
    val context = currentCoroutineContext()
    val buffer = ByteArray(ChunkedAead.BLOCK)
    var total = 0L
    try {
        while (total < limit) {
            context.ensureActive()
            val count = source.read(buffer, 0, minOf(buffer.size.toLong(), limit - total).toInt())
            if (count < 0) break
            if (count == 0) throw IOException("Input made no progress")
            target.write(buffer, 0, count)
            total += count
            progress(total)
        }
        if (exact && total != limit) throw InvalidStream("Unexpected end of input")
        if (!exact && total == limit && source.read() != -1) throw InvalidStream("Input too large")
        return total
    } finally {
        buffer.fill(0)
    }
}
