package com.silentpocket.app.backup

import com.silentpocket.app.data.AutoLock
import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.ThemeChoice
import com.silentpocket.app.data.UserSettings
import com.silentpocket.app.security.AesGcm
import com.silentpocket.app.security.ChunkedAead
import com.silentpocket.app.security.Credentials
import com.silentpocket.app.security.InvalidStream
import com.silentpocket.app.vault.RECORD_ID
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.SecretKey

internal class BackupVersion : IOException("Unsupported backup version")
internal class BackupPassword : IOException("Backup password or authentication failure")
internal class BackupDamaged(cause: Throwable? = null) : IOException("Invalid backup", cause)

internal class BackupEnvelope private constructor(private val key: SecretKey, private val header: ByteArray) {
    fun startWriting(target: OutputStream, tick: () -> Unit): ChunkedAead.Writer {
        target.write(header)
        return ChunkedAead.Writer(target, key, header, tick)
    }

    fun reader(source: InputStream, tick: () -> Unit): ChunkedAead.Reader {
        val actual = readHeader(source)
        if (!actual.contentEquals(header)) throw BackupDamaged()
        return ChunkedAead.Reader(source, key, header, tick)
    }

    companion object {
        const val MAX_WIRE_BYTES = ChunkedAead.MAX_BYTES +
            (ChunkedAead.MAX_BYTES / ChunkedAead.BLOCK + 2) * (4 + ChunkedAead.TAG) + 32
        private val MAGIC = byteArrayOf(0x53, 0x50, 0x42, 0x4B)
        private const val VERSION: Byte = 1

        fun accepts(password: CharArray): Boolean =
            password.size in 12..128 && password.any { !it.isWhitespace() }

        fun create(password: CharArray): BackupEnvelope {
            if (!accepts(password)) throw BackupPassword()
            val salt = Credentials.randomBytes(Credentials.SALT_BYTES)
            return BackupEnvelope(derive(password, salt), MAGIC + VERSION + salt)
        }

        fun open(source: InputStream, password: CharArray): BackupEnvelope {
            if (!accepts(password)) throw BackupPassword()
            val header = readHeader(source)
            val salt = header.copyOfRange(MAGIC.size + 1, header.size)
            return BackupEnvelope(derive(password, salt), header)
        }

        private fun readHeader(source: InputStream): ByteArray {
            val header = ByteArray(MAGIC.size + 1 + Credentials.SALT_BYTES)
            DataInputStream(source).readFully(header)
            if (!header.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw BackupDamaged()
            if (header[MAGIC.size] != VERSION) throw BackupVersion()
            return header
        }

        private fun derive(password: CharArray, salt: ByteArray): SecretKey {
            val bytes = Credentials.derive(password, salt)
            return try {
                AesGcm.key(bytes)
            } finally {
                bytes.fill(0)
            }
        }
    }
}

internal object BackupWire {
    const val PAYLOAD = 0x53504431
    const val RESCUE_PAYLOAD = 0x53504432
    private const val MAX_RECORDS = 100_000

    fun DataOutputStream.count(value: Int) {
        if (value !in 0..MAX_RECORDS) throw InvalidStream()
        writeInt(value)
    }

    fun DataInputStream.count(): Int = readInt().also {
        if (it !in 0..MAX_RECORDS) throw InvalidStream()
    }

    fun DataInputStream.recordId(): String = readUTF().also {
        if (!RECORD_ID.matches(it)) throw InvalidStream()
    }

    fun DataOutputStream.field(value: ByteArray, maximum: Int) {
        if (value.size > maximum) throw InvalidStream()
        writeInt(value.size)
        write(value)
    }

    fun DataInputStream.field(maximum: Int): ByteArray {
        val length = readInt()
        if (length !in 0..maximum) throw InvalidStream()
        return ByteArray(length).also { readFully(it) }
    }

    fun DataOutputStream.settings(value: UserSettings) {
        writeUTF(value.theme.name)
        writeUTF(value.autoLock.name)
        writeBoolean(value.secureWindow)
    }

    fun DataInputStream.settings(): UserSettings =
        UserSettings(ThemeChoice.valueOf(readUTF()), AutoLock.valueOf(readUTF()), readBoolean())

    fun verifyTree(folders: List<Folder>) {
        val parents = folders.associate { it.id to it.parentId }
        if (parents.size != folders.size) throw InvalidStream("Duplicate folder ID")
        val verified = hashSetOf<String>()
        for (root in parents.keys) {
            val active = hashSetOf<String>()
            var next: String? = root
            while (next != null && next !in verified) {
                if (!parents.containsKey(next) || !active.add(next)) throw InvalidStream("Invalid folder tree")
                next = parents[next]
            }
            verified.addAll(active)
        }
    }
}
