package com.silentpocket.app.security

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class InvalidStream(message: String = "Invalid encrypted stream", cause: Throwable? = null) :
    IOException(message, cause)

internal class StreamTagFailure(val record: Long, cause: Throwable) : IOException("Invalid record tag", cause)

/**
 * Authenticated, ordered, fixed-size records under one fresh key per stream.
 * The terminal record is authenticated even when the stream is empty.
 */
internal object ChunkedAead {
    const val BLOCK = 256 * 1024
    const val TAG = 16
    const val STRIDE = 4L + BLOCK + TAG
    const val MAX_BYTES = 1L shl 40
    private const val NONCE_DOMAIN = 0x53504331

    fun ciphertextLength(size: Int): Int {
        if (size !in 0..BLOCK) throw InvalidStream()
        return size + TAG
    }

    private fun cipher(key: SecretKey, context: ByteArray, index: Long, size: Int, mode: Int): Cipher {
        if (index !in 0..(MAX_BYTES / BLOCK) || size !in 0..BLOCK) throw InvalidStream()
        val iv = ByteBuffer.allocate(AesGcm.IV_BYTES).putInt(NONCE_DOMAIN).putLong(index).array()
        val record = ByteBuffer.allocate(12).putLong(index).putInt(size).array()
        return Cipher.getInstance(AesGcm.TRANSFORMATION).apply {
            init(mode, key, GCMParameterSpec(128, iv))
            updateAAD(context)
            updateAAD(record)
        }
    }

    fun openBlock(key: SecretKey, context: ByteArray, index: Long, size: Int, sealed: ByteArray): ByteArray =
        try {
            if (sealed.size != ciphertextLength(size)) throw InvalidStream()
            cipher(key, context, index, size, Cipher.DECRYPT_MODE).doFinal(sealed)
        } catch (failure: AEADBadTagException) {
            throw StreamTagFailure(index, failure)
        }

    class Writer(
        target: OutputStream,
        private val key: SecretKey,
        private val context: ByteArray,
        private val checkpoint: () -> Unit = {}
    ) : OutputStream() {
        private val output = DataOutputStream(target)
        private val buffer = ByteArray(BLOCK)
        private var position = 0
        private var index = 0L
        private var finalized = false
        var size = 0L
            private set

        override fun write(value: Int) {
            requireWritable(1)
            buffer[position++] = value.toByte()
            size++
            if (position == BLOCK) emit()
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            require(offset >= 0 && length >= 0 && offset <= bytes.size - length)
            requireWritable(length)
            var copied = 0
            while (copied < length) {
                val count = minOf(length - copied, BLOCK - position)
                bytes.copyInto(buffer, position, offset + copied, offset + copied + count)
                position += count
                copied += count
                size += count
                if (position == BLOCK) emit()
            }
        }

        override fun flush() {
            output.flush()
        }

        fun finish() {
            check(!finalized)
            if (position > 0) emit()
            emit()
            finalized = true
            output.flush()
        }

        override fun close() {
            // Callers finish only after the input completes successfully.
            buffer.fill(0)
            finalized = true
        }

        private fun emit() {
            checkpoint()
            val encrypted = cipher(key, context, index++, position, Cipher.ENCRYPT_MODE)
                .doFinal(buffer, 0, position)
            output.writeInt(position)
            output.write(encrypted)
            buffer.fill(0, 0, position)
            position = 0
        }

        private fun requireWritable(length: Int) {
            check(!finalized)
            if (length > MAX_BYTES - size) throw InvalidStream("Stream exceeds the format limit")
        }
    }

    class Reader(
        source: InputStream,
        private val key: SecretKey,
        private val context: ByteArray,
        private val checkpoint: () -> Unit = {}
    ) : InputStream() {
        private val input = DataInputStream(source)
        private var block = ByteArray(0)
        private var position = 0
        private var index = 0L
        private var shortBlock = false
        private var ended = false
        private var closed = false
        var size = 0L
            private set

        override fun read(): Int {
            if (!load()) return -1
            return block[position++].toInt() and 255
        }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            require(offset >= 0 && length >= 0 && offset <= bytes.size - length)
            if (length == 0) return 0
            if (!load()) return -1
            val count = minOf(length, block.size - position)
            block.copyInto(bytes, offset, position, position + count)
            position += count
            return count
        }

        fun verify(): Long {
            while (load()) position = block.size
            return size
        }

        override fun close() {
            block.fill(0)
            closed = true
        }

        private fun load(): Boolean {
            check(!closed)
            if (position < block.size) return true
            if (ended) return false
            checkpoint()
            block.fill(0)
            position = 0
            val length = input.readInt()
            if ((shortBlock && length != 0) || length < 0 || length > MAX_BYTES - size) throw InvalidStream()
            val encrypted = ByteArray(ciphertextLength(length))
            input.readFully(encrypted)
            block = openBlock(key, context, index++, length, encrypted)
            if (length == 0) {
                if (input.read() != -1) throw InvalidStream("Unexpected data after terminal record")
                ended = true
                return false
            }
            size += length
            shortBlock = length != BLOCK
            return true
        }
    }
}
