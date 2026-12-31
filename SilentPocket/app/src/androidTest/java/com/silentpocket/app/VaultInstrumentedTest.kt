package com.silentpocket.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.silentpocket.app.backup.BackupDamaged
import com.silentpocket.app.backup.BackupPassword
import com.silentpocket.app.backup.BackupPhase
import com.silentpocket.app.backup.BackupRepository
import com.silentpocket.app.backup.RestoreMode
import com.silentpocket.app.data.BatchAction
import com.silentpocket.app.data.VaultStateRow
import com.silentpocket.app.reminders.noteKey
import com.silentpocket.app.reminders.fileKey
import com.silentpocket.app.data.Draft
import com.silentpocket.app.data.NOTEBOOK_MIGRATION_1_2
import com.silentpocket.app.data.NotebookDb
import com.silentpocket.app.data.NotebookRepository
import com.silentpocket.app.data.SettingsRepository
import com.silentpocket.app.data.ThemeChoice
import com.silentpocket.app.data.newRecordId
import com.silentpocket.app.scan.ScanCrop
import com.silentpocket.app.scan.ScanRepository
import com.silentpocket.app.security.AuthStore
import com.silentpocket.app.security.ChunkedAead
import com.silentpocket.app.security.CredentialKind
import com.silentpocket.app.security.DeviceKeys
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.security.VaultAccess
import com.silentpocket.app.security.VaultSession
import com.silentpocket.app.vault.VaultPreview
import com.silentpocket.app.vault.VaultPreviewLoader
import com.silentpocket.app.vault.VaultRepository
import com.silentpocket.app.vault.VaultUnreadable
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver = context.contentResolver

    @Test
    fun migratesVersionOneWithoutRewritingNotes() = runBlocking {
        val name = "fixture-v1-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { sql ->
                sql.execSQL("CREATE TABLE notes (id TEXT NOT NULL PRIMARY KEY, header BLOB NOT NULL, body BLOB NOT NULL)")
                sql.execSQL("CREATE TABLE folders (id TEXT NOT NULL PRIMARY KEY, record BLOB NOT NULL)")
                sql.execSQL("INSERT INTO notes VALUES (?, ?, ?)", arrayOf("original", byteArrayOf(1), byteArrayOf(2)))
                sql.execSQL("INSERT INTO folders VALUES (?, ?)", arrayOf("folder", byteArrayOf(3, 5)))
                sql.version = 1
            }
            val db = database(name)
            try {
                assertArrayEquals(byteArrayOf(2), checkNotNull(db.notebook().note("original")).body)
                assertArrayEquals(byteArrayOf(3, 5), checkNotNull(db.notebook().folder("folder")).record)
                assertTrue(db.vault().allFiles().isEmpty())
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun largeImportCancellationCopyExportAndDamagedBlob() = runBlocking {
        val bytes = ByteArray(ChunkedAead.BLOCK) { (it * 31 + 17).toByte() }
        val blocks = 84
        val source = tempDocument("bin")
        val exported = tempDocument("bin")
        try {
            checkNotNull(resolver.openOutputStream(source)).use { output -> repeat(blocks) { output.write(bytes) } }
            fixture().use { env ->
                rejects<CancellationException> {
                    env.vault.importFiles(env.token, listOf(source), null, "sample.bin") { _, _, done, _ ->
                        if (done > ChunkedAead.BLOCK * 6L) throw CancellationException("Test cancellation")
                    }
                }
                assertTrue(env.db.vault().allFiles().isEmpty())
                assertEquals(0, env.objectCount())

                assertEquals(1, env.vault.importFiles(env.token, listOf(source), null, "sample.bin") { _, _, _, _ -> })
                val initial = env.vault.observe(env.token).first().files.single()
                assertEquals(blocks.toLong() * bytes.size, initial.size)
                env.vault.copy(env.token, initial.id, null) { _, _ -> }
                val all = env.vault.observe(env.token).first().files
                assertEquals(2, all.size)
                val duplicate = all.first { it.id != initial.id }
                assertNotEquals(initial.id, duplicate.id)
                env.vault.export(env.token, duplicate.id, exported) { _, _ -> }
                assertArrayEquals(digest(source), digest(exported))

                env.vault.trash(env.token, initial.id)
                env.vault.restore(env.token, initial.id)
                RandomAccessFile(File(env.root, "vault-objects/${initial.id}.spv"), "rw").use { raw ->
                    raw.seek(raw.length() - 2)
                    val value = raw.read()
                    raw.seek(raw.length() - 2)
                    raw.write(value xor 8)
                }
                rejects<VaultUnreadable> { env.vault.openVerified(env.token, initial.id) {} }
                env.vault.trash(env.token, initial.id)
                env.vault.erase(env.token, initial.id)
                assertEquals(1, env.objectCount())
                assertEquals(1, env.db.vault().allFiles().size)
            }
        } finally {
            resolver.delete(source, null, null)
            resolver.delete(exported, null, null)
        }
        Unit
    }

    @Test
    fun portableRestoreWithNewKeystoreAndCancelledReplace() = runBlocking {
        val portable = tempDocument("spbackup")
        val bad = tempDocument("spbackup")
        val password = "portable fixture password".toCharArray()
        try {
            fixture().use { source ->
                source.settings.theme(ThemeChoice.AMOLED)
                source.notebook.addFolder(source.token, "portable notebook folder", null)
                val folder = source.notebook.observe(source.token).first().folders.single().id
                source.notebook.save(source.token, Draft(newRecordId(), "portable note", "Recovered body", folder))
                source.vault.addFolder(source.token, "portable private files", null)
                val vaultFolder = source.vault.observe(source.token).first().folders.single().id
                val sentinel = "plaintext sentinel 9deaf36c".encodeToByteArray()
                source.vault.createGenerated(source.token, "portable.txt", "text/plain", vaultFolder) { _, _, output ->
                    output.write(sentinel)
                    repeat(5) { output.write(ByteArray(ChunkedAead.BLOCK) { 0x29 }) }
                }
                val row = source.db.vault().allFiles().single()
                assertFalse(File(source.root, "vault-objects/${row.id}.spv").readBytes()
                    .decodeToString().contains("plaintext sentinel 9deaf36c"))
                source.backup.create(source.token, portable, password) { _, _ -> }
                assertTrue(source.vault.information(source.token).lastBackup != null)
            }
            checkNotNull(resolver.openInputStream(portable)).use { input ->
                checkNotNull(resolver.openOutputStream(bad)).use { output -> input.copyTo(output) }
            }
            checkNotNull(resolver.openFileDescriptor(bad, "rw")).use { descriptor ->
                ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(descriptor.fileDescriptor)).use { out ->
                    val channel = out.channel
                    val last = channel.size() - 1
                    val byte = ParcelFileDescriptor.AutoCloseInputStream(
                        ParcelFileDescriptor.dup(descriptor.fileDescriptor)
                    ).use { input ->
                        input.channel.position(last)
                        input.read()
                    }
                    channel.position(last)
                    out.write(byte xor 1)
                }
            }

            fixture().use { target ->
                val oldId = newRecordId()
                target.notebook.save(target.token, Draft(oldId, "existing note", "Keep this", null))
                rejects<BackupPassword> {
                    target.backup.restore(target.token, portable, "different secure password".toCharArray(),
                        RestoreMode.REPLACE) { _, _ -> }
                }
                rejects<BackupDamaged> {
                    target.backup.restore(target.token, bad, password, RestoreMode.REPLACE) { _, _ -> }
                }
                rejects<CancellationException> {
                    target.backup.restore(target.token, portable, password, RestoreMode.REPLACE) { phase, done ->
                        if (phase == BackupPhase.RESTORE && done > ChunkedAead.BLOCK * 2L) {
                            throw CancellationException("Interrupted restore")
                        }
                    }
                }
                assertEquals("Keep this", target.notebook.read(target.token, oldId).body)
                assertEquals(0, target.objectCount())

                val merged = target.backup.restore(target.token, portable, password, RestoreMode.MERGE) { _, _ -> }
                assertEquals(1, merged.notes)
                assertEquals(1, merged.files)
                val notes = target.notebook.observe(target.token).first().notes
                assertEquals(setOf("portable note", "existing note"), notes.map { it.title }.toSet())
                val imported = notes.first { it.title == "portable note" }
                assertEquals("Recovered body", target.notebook.read(target.token, imported.id).body)
                assertEquals(ThemeChoice.AMOLED, target.settings.settings.first().theme)

                val replaced = target.backup.restore(target.token, portable, password, RestoreMode.REPLACE) { _, _ -> }
                assertEquals(1, replaced.notes)
                assertEquals("portable note", target.notebook.observe(target.token).first().notes.single().title)
                val snapshot = target.vault.observe(target.token).first()
                assertEquals(snapshot.folders.single().id, snapshot.files.single().folderId)
                assertEquals(1, target.objectCount())
            }
        } finally {
            password.fill('\u0000')
            resolver.delete(portable, null, null)
            resolver.delete(bad, null, null)
        }
        Unit
    }

    @Test
    fun offlineScanProducesTwoPdfPagesAndImagePreview() = runBlocking {
        fixture().use { env ->
            val scanner = ScanRepository(env.vault)
            val color = Bitmap.createBitmap(260, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            val pages = listOf(
                scanner.stage(env.token, color, ScanCrop(left = .12f, contrast = 1.25f)),
                scanner.stage(env.token, color, ScanCrop(top = .18f))
            )
            val progress = mutableListOf<Int>()
            try {
                scanner.pdf(env.token, "test scan", pages, null) { current, count ->
                    assertEquals(2, count)
                    progress.add(current)
                }
            } finally { scanner.discard(pages.map { it.id }) }
            assertEquals(listOf(1, 2), progress)
            env.vault.createGenerated(env.token, "test.png", "image/png", null) { _, _, out ->
                assertTrue(color.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            color.recycle()

            val viewer = VaultPreviewLoader(context, env.vault)
            val files = env.vault.observe(env.token).first().files
            val document = files.single { it.mime == "application/pdf" }
            assertEquals("test scan.pdf", document.name)
            env.vault.openVerified(env.token, document.id) {}.second.use { verified ->
                val bytes = verified.stream().use { it.readBytes() }
                assertEquals("%PDF-", bytes.decodeToString(0, 5))
                assertTrue(bytes.takeLast(64).toByteArray().decodeToString().contains("%%EOF"))
            }
            viewer.show(env.token, document.id) { content ->
                val pdf = content as VaultPreview.Pdf
                assertEquals(2, pdf.pages)
                withContext(Dispatchers.IO) { repeat(2) { pdf.page(it).recycle() } }
            }
            viewer.show(env.token, files.first { it.mime == "image/png" }.id) { content ->
                assertEquals(260, (content as VaultPreview.Image).bitmap.width)
            }
        }
        Unit
    }

    @Test
    fun exifOrientationAndDamagedPdfDoNotPreventNextPreview() = runBlocking {
        fixture().use { env ->
            val viewer = VaultPreviewLoader(context, env.vault)
            val photo = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
            for (y in 0 until 80) for (x in 0 until 120)
                photo.setPixel(x, y, if (x < 60) Color.RED else Color.BLUE)
            try {
                for (orientation in listOf(null, 1, 2, 3, 5, 6, 7, 8)) {
                    val file = File.createTempFile("synthetic-exif-", ".jpg", context.cacheDir)
                    try {
                        file.outputStream().use { assertTrue(photo.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
                        if (orientation != null) {
                            androidx.exifinterface.media.ExifInterface(file).apply {
                                setAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, orientation.toString())
                                saveAttributes()
                            }
                        }
                        val name = "fixture-${orientation ?: 0}.jpg"
                        env.vault.createGenerated(env.token, name, "image/jpeg", null) { _, _, out ->
                            file.inputStream().use { it.copyTo(out) }
                        }
                        val id = env.vault.observe(env.token).first().files.single { it.name == name }.id
                        viewer.show(env.token, id) { content ->
                            val bitmap = (content as VaultPreview.Image).bitmap
                            val rotated = orientation in listOf(5, 6, 7, 8)
                            assertEquals(if (rotated) 80 else 120, bitmap.width)
                            assertEquals(if (rotated) 120 else 80, bitmap.height)
                            val sample = bitmap.getPixel(10, 10)
                            val blueCorner = orientation in listOf(2, 3, 7, 8)
                            assertTrue(if (blueCorner) Color.blue(sample) > Color.red(sample)
                                       else Color.red(sample) > Color.blue(sample))
                        }
                    } finally { file.delete() }
                }
            } finally { photo.recycle() }
            env.vault.createGenerated(env.token, "broken.pdf", "application/pdf", null) { _, _, out ->
                out.write("%PDF-1.7\ninvalid synthetic test".encodeToByteArray())
            }
            val files = env.vault.observe(env.token).first().files
            rejects<Exception> {
                viewer.show(env.token, files.single { it.name == "broken.pdf" }.id) { fail("Malformed PDF opened") }
            }
            viewer.show(env.token, files.single { it.name == "fixture-0.jpg" }.id) { content ->
                assertEquals(120, (content as VaultPreview.Image).bitmap.width)
            }
        }
        Unit
    }

    @Test
    fun multiSelectIsAtomicAndTrashClearsAssociatedReminders() = runBlocking {
        fixture().use { env ->
            val ids = linkedSetOf(newRecordId(), newRecordId())
            val dao = env.db.vault()
            for (id in ids) {
                env.notebook.save(env.token, Draft(id, "Test", "Private", null))
                dao.setState(VaultStateRow(noteKey(id), "100"))
            }
            rejects<IllegalStateException> {
                env.notebook.batch(env.token, ids + newRecordId(), BatchAction.TRASH)
            }
            assertTrue(env.notebook.observe(env.token).first().notes.all { it.trashedAt == null })
            assertEquals(2, dao.reminders().first().size)
            env.notebook.batch(env.token, ids, BatchAction.TRASH)
            assertTrue(dao.reminders().first().isEmpty())
            env.notebook.batch(env.token, ids, BatchAction.RESTORE)
            assertTrue(env.notebook.observe(env.token).first().notes.all { it.trashedAt == null })
            repeat(2) {
                env.vault.createGenerated(env.token, "test.txt", "text/plain", null) { _, _, out -> out.write(42) }
            }
            val files = dao.fileIds().toSet()
            assertEquals(2, files.size)
            files.forEach { dao.setState(VaultStateRow(fileKey(it), "101")) }
            env.vault.batch(env.token, files, BatchAction.STAR)
            assertTrue(env.vault.observe(env.token).first().files.all { it.favorite })
            env.vault.batch(env.token, files, BatchAction.TRASH)
            assertTrue(dao.reminders().first().isEmpty())
            env.vault.batch(env.token, files, BatchAction.RESTORE)
            assertTrue(env.vault.observe(env.token).first().files.all { it.trashed == null })
            env.settings.maskLists(true)
            assertTrue(env.settings.settings.first().maskLists)
        }
    }

    private suspend fun fixture(): Fixture {
        val id = UUID.randomUUID().toString()
        val root = File(context.noBackupFilesDir, "test-vault-$id").apply { mkdirs() }
        val prefs = "fixture-$id"
        val databaseName = "vault-test-$id.db"
        val db = database(databaseName)
        val session = VaultSession()
        val settings = SettingsRepository(context, root)
        val authStore = AuthStore(context, prefs)
        val keys = DeviceKeys("test-vault-$id")
        val access = VaultAccess(authStore, keys, session) { context.getDatabasePath(databaseName).exists() }
        access.setup(CredentialKind.PASSWORD, "synthetic device password".toCharArray(), session.ticket())
        val nonces = NonceAllocator(authStore)
        val mutex = Mutex()
        val vault = VaultRepository(context, { db }, session, nonces, mutex, root)
        val backup = BackupRepository(context, { db }, vault, nonces, settings, File(root, "backup-staging"))
        val notebook = NotebookRepository(db::notebook, nonces, session, mutex)
        return Fixture(root, db, session, vault, backup, notebook, settings) {
            keys.prune(emptySet())
            context.deleteDatabase(databaseName)
            File(context.noBackupFilesDir, "$prefs.preferences_pb").delete()
        }
    }

    private class Fixture(
        val root: File,
        val db: NotebookDb,
        private val session: VaultSession,
        val vault: VaultRepository,
        val backup: BackupRepository,
        val notebook: NotebookRepository,
        val settings: SettingsRepository,
        private val cleanup: () -> Unit
    ) : Closeable {
        val token get() = checkNotNull(session.opened.value)

        fun objectCount(): Int =
            File(root, "vault-objects").listFiles()?.count { it.isFile } ?: 0

        override fun close() {
            session.close()
            db.close()
            root.deleteRecursively()
            cleanup()
        }
    }

    private fun database(name: String): NotebookDb = Room.databaseBuilder(context, NotebookDb::class.java, name)
        .addMigrations(NOTEBOOK_MIGRATION_1_2).setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build()

    private fun tempDocument(extension: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "SilentPocket-test-${UUID.randomUUID()}.$extension")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SilentPocket-tests/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    }

    private fun digest(uri: Uri): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest()
    }

    private suspend inline fun <reified T : Throwable> rejects(block: () -> Unit) {
        try {
            block()
            fail("Expected ${T::class.java.simpleName}")
        } catch (failure: Throwable) {
            if (failure !is T) throw failure
        }
    }
}
