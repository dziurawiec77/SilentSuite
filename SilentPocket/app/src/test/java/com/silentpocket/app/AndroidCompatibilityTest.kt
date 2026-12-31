package com.silentpocket.app

import android.Manifest
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import com.silentpocket.app.scan.ScanCrop
import com.silentpocket.app.scan.ScanRepository
import com.silentpocket.app.vault.VaultPreview
import com.silentpocket.app.vault.VaultPreviewLoader
import android.net.Uri
import com.silentpocket.app.backup.*
import com.silentpocket.app.vault.VaultRepository
import com.silentpocket.app.vault.VaultAction
import com.silentpocket.app.vault.VaultUnreadable
import java.io.ByteArrayOutputStream
import android.app.Notification
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import com.silentpocket.app.data.*
import com.silentpocket.app.reminders.*
import com.silentpocket.app.security.*
import com.silentpocket.app.ui.CredentialSetup
import com.silentpocket.app.ui.MainViewModel
import com.silentpocket.app.ui.VaultViewModel
import com.silentpocket.app.ui.SilentPocketRoot
import java.time.Duration
import java.util.UUID
import javax.crypto.SecretKey
import java.security.GeneralSecurityException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Framework simulation only. Test-only in-memory keys below do not verify AndroidKeyStore or biometrics. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 35])
class AndroidCompatibilityTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun packagePolicy() {
        assertTrue(Build.VERSION.SDK_INT in listOf(33, 35))
        assertEquals(33, app.applicationInfo.minSdkVersion)
        assertEquals(37, app.applicationInfo.targetSdkVersion)
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = info.requestedPermissions.orEmpty().toSet()
        assertTrue(Manifest.permission.POST_NOTIFICATIONS in permissions)
        assertTrue(Manifest.permission.CAMERA in permissions)
        assertFalse(Manifest.permission.INTERNET in permissions)
        assertFalse(Manifest.permission.ACCESS_NETWORK_STATE in permissions)
    }

    @Test fun protectedActivityStartAndPause() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        fun secure() = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        assertTrue(secure())
        assertNull((app as SilentPocketApp).services.session.opened.value)
        controller.pause()
        assertTrue(secure())
        controller.stop().destroy()
    }

    @Test fun clipboardExpiresWithoutDeletingOtherText() {
        val manager = checkNotNull(app.getSystemService(ClipboardManager::class.java))
        val tool = PrivateClipboard(app)
        assertTrue(tool.copy("synthetic"))
        assertTrue(manager.primaryClipDescription!!.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        assertFalse(manager.hasPrimaryClip())
        assertTrue(tool.copy("synthetic-2"))
        manager.setPrimaryClip(ClipData.newPlainText("other", "other"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        assertEquals("other", manager.primaryClip!!.getItemAt(0).text.toString())
    }

    private suspend fun store() = AuthStore(app, UUID.randomUUID().toString()).also {
        it.initialize(CredentialKind.PIN, ByteArray(16),
            WrappedKey(DeviceKeys.CREDENTIAL_PREFIX + "fixture", byteArrayOf(1)))
    }

    @Test fun attemptsAndCooldown() = runBlocking {
        val auth = store()
        repeat(3) { auth.beginVerification() }
        try { auth.beginVerification(); fail("Expected delay") }
        catch (blocked: RetryLater) { assertTrue(blocked.millis > 0) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        auth.beginVerification()
    }

    @Test fun slowFailureStillEnforcesFullCooldown() = runBlocking {
        val auth = store()
        repeat(3) { auth.beginVerification() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        auth.recordFailedVerification()
        try {
            auth.beginVerification()
            fail("Slow verification must not consume cooldown")
        } catch (blocked: RetryLater) { assertTrue(blocked.millis > 0) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        auth.beginVerification()
    }

    @Test fun credentialsSetupChangeLockAndRecover() = runBlocking {
        val auth = AuthStore(app, UUID.randomUUID().toString())
        val keys = FixtureKeys()
        val session = VaultSession()
        val access = VaultAccess(auth, keys, session) { false }
        val pin = "619742".toCharArray()
        val password = "test portal passphrase".toCharArray()
        access.initialize()
        access.setup(CredentialKind.PIN, pin, session.ticket())
        val token = checkNotNull(session.opened.value)
        val original = session.copyKey(token)
        try {
            access.change(pin, CredentialKind.PASSWORD, password, token)
            session.close()
            try { access.unlock(pin, session.ticket()); fail("Retired PIN") }
            catch (_: WrongCredential) {}
            assertNull(session.opened.value)
            val reopened = VaultAccess(auth, keys, session) { true }
            reopened.initialize()
            reopened.unlock(password, session.ticket())
            val current = session.copyKey(checkNotNull(session.opened.value))
            try { assertArrayEquals(original, current) } finally { current.fill(0) }
            assertEquals(1, keys.count())
        } finally {
            original.fill(0); pin.fill('0'); password.fill('0'); session.close()
        }
    }

    @Test fun encryptedRoomReopenAndLock() = runBlocking {
        val name = "fixture-${UUID.randomUUID()}.db"
        fun database() = Room.databaseBuilder(app, NotebookDb::class.java, name)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE).build()
        val auth = store()
        val session = VaultSession()
        val material = Credentials.randomBytes(AesGcm.KEY_BYTES)
        assertTrue(session.open(session.ticket(), material))
        val token = session.opened.value!!
        val id = newRecordId()
        val draft = Draft(id, "title-${UUID.randomUUID()}", "body-${UUID.randomUUID()}", null)
        var db = database()
        try {
            val repo = NotebookRepository(db::notebook, NonceAllocator(auth), session)
            assertTrue(repo.save(token, draft))
            assertEquals(draft.body, repo.read(token, id).body)
            repo.trash(token, id)
            assertNotNull(repo.read(token, id).header.trashedAt)
            repo.restore(token, id)
            session.close()
            try { repo.read(token, id); fail("Locked session") } catch (_: SessionClosed) {}
            db.close()
            val raw = app.getDatabasePath(name).readBytes().decodeToString()
            assertFalse(raw.contains(draft.title))
            assertFalse(raw.contains(draft.body))
            db = database()
            assertTrue(session.open(session.ticket(), material))
            val restored = NotebookRepository(db::notebook, NonceAllocator(auth), session)
            assertEquals(draft.body, restored.read(session.opened.value!!, id).body)
        } finally { db.close(); app.deleteDatabase(name); material.fill(0); session.close() }
    }

    @Test fun failedDatabaseWriteLeavesEncryptedRecoveryAfterLockAndReopen() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val folder = java.io.File(app.noBackupFilesDir, "draft-${UUID.randomUUID()}").apply { mkdirs() }
        val slot = java.io.File(folder, "pending.spd")
        val key = Credentials.randomBytes(AesGcm.KEY_BYTES)
        val auth = store()
        val session = VaultSession()
        session.open(session.ticket(), key)
        var token = session.opened.value!!
        val allocator = NonceAllocator(auth)
        val writers = Mutex()
        val original = NotebookRepository(db::notebook, allocator, session, writers, DraftJournal(slot, allocator))
        val failedDao = object : NotebookDao by db.notebook() {
            override suspend fun save(note: NoteRow) { throw java.io.IOException("Synthetic save failure") }
        }
        val failed = NotebookRepository({ failedDao }, allocator, session, writers, DraftJournal(slot, allocator))
        try {
            val existing = Draft(newRecordId(), "Original", "Last committed", null)
            original.save(token, existing)
            val latest = existing.copy(body = "uncommitted Zażółć ${UUID.randomUUID()}")
            try { failed.save(token, latest); fail("Expected save error") } catch (_: java.io.IOException) {}
            assertEquals(existing.body, original.read(token, existing.id).body)
            assertFalse(slot.readBytes().decodeToString().contains(latest.body))
            session.close()
            try { original.recoverDraft(token); fail("Expected closed session") } catch (_: SessionClosed) {}
            session.open(session.ticket(), key)
            token = session.opened.value!!
            val reopened = NotebookRepository(db::notebook, allocator, session, writers, DraftJournal(slot, allocator))
            assertEquals(latest, reopened.recoverDraft(token))
            assertEquals(existing.body, reopened.read(token, existing.id).body)
            reopened.save(token, latest)
            assertNull(reopened.recoverDraft(token))
            assertEquals(latest.body, reopened.read(token, existing.id).body)

            val new = Draft(newRecordId(), "New", "New draft text", null)
            val closingKey = session.copyKey(token)
            session.close()
            try { failed.finishLockedSave(closingKey, new); fail("Expected save error") }
            catch (_: java.io.IOException) {} finally { closingKey.fill(0) }
            session.open(session.ticket(), key)
            token = session.opened.value!!
            assertNull(db.notebook().note(new.id))
            assertEquals(new, reopened.recoverDraft(token))
            reopened.save(token, new)
            assertNull(reopened.recoverDraft(token))
            assertEquals(new.body, reopened.read(token, new.id).body)
        } finally { db.close(); session.close(); key.fill(0); folder.deleteRecursively() }
        Unit
    }

    @Test fun biometricChangesRejectIncorrectCredentialBeforeStateChanges() = runBlocking {
        val session = VaultSession()
        val auth = AuthStore(app, UUID.randomUUID().toString())
        val keys = FixtureKeys()
        val access = VaultAccess(auth, keys, session) { false }
        val pin = "734961".toCharArray()
        try {
            access.initialize()
            access.setup(CredentialKind.PIN, pin, session.ticket())
            val token = session.opened.value!!
            try {
                access.prepareBiometricEnrollment(token, "999999".toCharArray())
                fail("Incorrect PIN created biometric operation")
            } catch (_: WrongCredential) {}
            try {
                access.disableBiometric(token, "999999".toCharArray())
                fail("Incorrect PIN changed biometric state")
            } catch (_: WrongCredential) {}
            assertEquals(1, keys.count())
            assertFalse(auth.profile()!!.biometric != null)
            access.disableBiometric(token, pin)
            assertEquals(1, keys.count())
        } finally { session.close(); pin.fill('0') }
        Unit
    }

    @Test fun pendingDraftStopsFullBackupAndReplaceBeforeWriting() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val bytes = Credentials.randomBytes(AesGcm.KEY_BYTES)
        session.open(session.ticket(), bytes)
        val token = session.opened.value!!
        val nonces = NonceAllocator(store())
        val root = java.io.File(app.noBackupFilesDir, "pending-" + UUID.randomUUID()).apply { mkdirs() }
        val vault = VaultRepository(app, { db }, session, nonces, Mutex(), root)
        val slot = DraftJournal(java.io.File(root, "pending.spd"), nonces)
        val repository = BackupRepository(app, { db }, vault, nonces, SettingsRepository(app),
            hasPendingDraft = slot::exists)
        val doc = Uri.parse("content://fixture.provider/with-draft.spbackup")
        val stream = ByteArrayOutputStream()
        val pass = "separate backup test".toCharArray()
        try {
            val draft = Draft(newRecordId(), "Łódź", "najnowszy szkic", null)
            slot.put(AesGcm.key(bytes), draft)
            shadowOf(app.contentResolver).registerOutputStream(doc, stream)
            db.vault().setState(VaultStateRow(BACKUP_KEY, "456"))
            db.vault().setState(VaultStateRow(VaultRepository.LAST_VERIFIED_BACKUP, "123"))
            try {
                repository.create(token, doc, pass) { _, _ -> }
                fail("An older version of the note could be mistaken for the pending draft")
            } catch (_: BackupPendingDraft) {}
            assertEquals(0, stream.size())
            try {
                repository.restore(token, doc, pass, RestoreMode.REPLACE) { _, _ -> }
                fail("A pending draft must survive replacement")
            } catch (_: BackupPendingDraft) {}
            val rescued = repository.create(token, doc, pass, rescue = true) { _, _ -> }
            assertEquals(1, rescued.summary.omitted)
            assertTrue(rescued.summary.rescue)
            shadowOf(app.contentResolver).registerInputStream(doc, stream.toByteArray().inputStream())
            assertEquals(rescued.summary, repository.verify(token, doc, pass) { _, _ -> })
            assertEquals("456", db.vault().state(BACKUP_KEY))
            assertEquals("123", db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
            assertEquals(draft, slot.read(AesGcm.key(bytes)))
        } finally { session.close(); db.close(); bytes.fill(0); pass.fill('0'); root.deleteRecursively() }
        Unit
    }

    @Test
    fun migratesVersionOneWithoutRewritingNotes() = runBlocking {
        val name = "fixture-v1-${UUID.randomUUID()}.db"
        val file = app.getDatabasePath(name)
        file.parentFile?.mkdirs()
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { sql ->
                sql.execSQL("CREATE TABLE notes (id TEXT NOT NULL PRIMARY KEY, header BLOB NOT NULL, body BLOB NOT NULL)")
                sql.execSQL("CREATE TABLE folders (id TEXT NOT NULL PRIMARY KEY, record BLOB NOT NULL)")
                sql.execSQL("INSERT INTO notes VALUES (?, ?, ?)", arrayOf("original", byteArrayOf(1), byteArrayOf(2)))
                sql.execSQL("INSERT INTO folders VALUES (?, ?)", arrayOf("folder", byteArrayOf(3, 5)))
                sql.version = 1
            }
            val db = Room.databaseBuilder(app, NotebookDb::class.java, name)
                .addMigrations(NOTEBOOK_MIGRATION_1_2).build()
            try {
                assertArrayEquals(byteArrayOf(2), checkNotNull(db.notebook().note("original")).body)
                assertArrayEquals(byteArrayOf(3, 5), checkNotNull(db.notebook().folder("folder")).record)
                assertTrue(db.vault().allFiles().isEmpty())
            } finally {
                db.close()
            }
        } finally {
            app.deleteDatabase(name)
        }
        Unit
    }

    // Real, synthetic 1.0.3 backups produced with the previous release's code.
    // Use the other API as the source and a fresh vault key for each restore.
    @Test fun restorePreviousReleaseAcrossApis() = runBlocking {
        val origin = if (Build.VERSION.SDK_INT == 33) 35 else 33
        val archive = checkNotNull(AndroidCompatibilityTest::class.java.getResourceAsStream("/sample-103-$origin.bin")).use { it.readBytes() }
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val material = Credentials.randomBytes(AesGcm.KEY_BYTES)
        val pass = "backup test fixture 123".toCharArray()
        val root = java.io.File(app.noBackupFilesDir, "previous-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            session.open(session.ticket(), material)
            val token = checkNotNull(session.opened.value)
            val allocator = NonceAllocator(store())
            val writers = Mutex()
            val notebook = NotebookRepository(db::notebook, allocator, session, writers)
            val vault = VaultRepository(app, { db }, session, allocator, writers, root) {}
            val settings = SettingsRepository(app, root)
            val backup = BackupRepository(app, { db }, vault, allocator, settings)
            val document = Uri.parse("content://fixture.provider/previous.spbackup")
            val resolver = shadowOf(app.contentResolver)
            resolver.registerInputStream(document, archive.inputStream())
            val checked = backup.verify(token, document, pass) { _, _ -> }
            assertEquals(1, checked.notes)
            assertEquals(1, checked.files)
            resolver.registerInputStream(document, archive.inputStream())
            backup.restore(token, document, pass, RestoreMode.MERGE) { _, _ -> }
            val note = notebook.observe(token).first().notes.single()
            assertEquals("Próba 1.0.3", note.title)
            assertEquals("Żółty zeszyt • 13 → 15", notebook.read(token, note.id).body)
            val item = vault.observe(token).first().files.single()
            assertEquals("fixture.txt", item.name)
            vault.openVerified(token, item.id) {}.second.use { file ->
                assertArrayEquals("Dane testowe SilentPocket 1.0.3".encodeToByteArray(), file.stream().use { it.readBytes() })
            }
            assertTrue(settings.settings.first().secureWindow)
            assertNull(db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
        } finally { db.close(); session.close(); material.fill(0); pass.fill('0'); root.deleteRecursively() }
        Unit
    }

    @Test fun failedBatchIsAtomicAndTrashRemovesOnlyRelatedReminders() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val raw = Credentials.randomBytes(AesGcm.KEY_BYTES)
        try {
            session.open(session.ticket(), raw)
            val token = checkNotNull(session.opened.value)
            val notes = NotebookRepository(db::notebook, NonceAllocator(store()), session, Mutex())
            val ids = linkedSetOf(newRecordId(), newRecordId())
            val dao = db.vault()
            for (id in ids) {
                notes.save(token, Draft(id, "Note", "Contents", null))
                dao.setState(VaultStateRow(noteKey(id), "100"))
            }
            dao.setState(VaultStateRow(BACKUP_KEY, "222"))
            try {
                notes.batch(token, ids + newRecordId(), BatchAction.TRASH)
                fail("An incomplete selection was accepted")
            } catch (_: IllegalStateException) {}
            assertTrue(notes.observe(token).first().notes.all { it.trashedAt == null })
            ids.forEach { assertEquals("100", dao.state(noteKey(it))) }
            notes.batch(token, ids, BatchAction.TRASH)
            ids.forEach { assertNull(dao.state(noteKey(it))) }
            assertEquals("222", dao.state(BACKUP_KEY))
            notes.batch(token, ids, BatchAction.RESTORE)
            assertTrue(notes.observe(token).first().notes.all { it.trashedAt == null })
        } finally { db.close(); session.close(); raw.fill(0) }
    }

    @Test fun scanPagesAreReadableAfterCroppingAndPngPreviewWorks() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val raw = Credentials.randomBytes(AesGcm.KEY_BYTES)
        val root = java.io.File(app.noBackupFilesDir, "scan-" + UUID.randomUUID()).apply { mkdirs() }
        val color = Bitmap.createBitmap(260, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        try {
            session.open(session.ticket(), raw)
            val token = checkNotNull(session.opened.value)
            val vault = VaultRepository(app, { db }, session, NonceAllocator(store()), Mutex(), root) {}
            val scanner = ScanRepository(vault)
            val pages = listOf(scanner.stage(token, color, ScanCrop(left = .12f)),
                scanner.stage(token, color, ScanCrop(top = .15f)))
            // Robolectric 4.18.1 leaves PdfDocument's native handle zero on
            // both APIs. The actual PDF, renderer and its bytes are checked in
            // VaultInstrumentedTest.offlineScanProducesTwoPdfPagesAndImagePreview.
            val staging = java.io.File(root, "scan-staging")
            try {
                assertEquals(2, staging.listFiles().orEmpty().count { it.isFile })
                assertNotEquals(pages[0].id, pages[1].id)
                val dimensions = listOf(228 to 360, 260 to 306)
                vault.write(token) { key, tick ->
                    for ((index, page) in pages.withIndex()) {
                        vault.scanPages.openVerified(page.id, key, page.size, tick).use { verified ->
                            val bytes = verified.stream().use { it.readBytes() }
                            assertEquals(page.size, bytes.size.toLong())
                            val bitmap = com.silentpocket.app.scan.ScanImages.decode(bytes, 0)
                            try {
                                assertEquals(dimensions[index], bitmap.width to bitmap.height)
                                assertTrue(Color.blue(bitmap.getPixel(10, 10)) > 240)
                            } finally { bitmap.recycle() }
                        }
                    }
                }
                try {
                    scanner.pdf(token, "empty", emptyList(), null) { _, _ -> }
                    fail("An empty scan was accepted")
                } catch (_: VaultAction) {}
                assertTrue(db.vault().allFiles().isEmpty())
            } finally { scanner.discard(pages.map { it.id }) }
            assertTrue(staging.listFiles().orEmpty().none { it.isFile })
            vault.createGenerated(token, "sample.png", "image/png", null) { _, _, out ->
                assertTrue(color.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            val files = vault.observe(token).first().files
            VaultPreviewLoader(app, vault).show(token, files.single { it.mime == "image/png" }.id) { content ->
                val image = (content as VaultPreview.Image).bitmap
                assertEquals(260, image.width)
                assertEquals(360, image.height)
                assertEquals(Color.BLUE, image.getPixel(20, 20))
            }
        } finally { db.close(); session.close(); raw.fill(0); color.recycle(); root.deleteRecursively() }
        Unit
    }

    @Test fun largeImportRejectsPartialSelectionAndCleansInterruptedWrites() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val raw = Credentials.randomBytes(AesGcm.KEY_BYTES)
        val root = java.io.File(app.noBackupFilesDir, "large-" + UUID.randomUUID()).apply { mkdirs() }
        val resolver = shadowOf(app.contentResolver)
        val uri = Uri.parse("content://fixture.provider/sample.bin")
        val target = Uri.parse("content://fixture.provider/result.bin")
        val payload = ByteArray(84 * ChunkedAead.BLOCK + 17) { (it * 31 + 17).toByte() }
        val storeDir = java.io.File(root, "vault-objects")
        try {
            session.open(session.ticket(), raw)
            val token = checkNotNull(session.opened.value)
            val vault = VaultRepository(app, { db }, session, NonceAllocator(store()), Mutex(), root) {}
            resolver.registerInputStream(uri, payload.inputStream())
            try {
                vault.importFiles(token, listOf(uri, Uri.parse("file:///not-a-document")), null, "sample.bin") {
                    _, _, _, _ -> fail("Staging began before validating selection")
                }
                fail("Invalid selection partially imported")
            } catch (_: VaultAction) {}
            assertTrue(db.vault().allFiles().isEmpty())
            resolver.registerInputStream(uri, payload.inputStream())
            try {
                vault.importFiles(token, listOf(uri), null, "sample.bin") { _, _, bytes, _ ->
                    if (bytes > ChunkedAead.BLOCK * 6L) throw kotlinx.coroutines.CancellationException("Stop")
                }
                fail("Cancellation ignored")
            } catch (_: kotlinx.coroutines.CancellationException) {}
            assertTrue(db.vault().allFiles().isEmpty())
            assertTrue(storeDir.listFiles().orEmpty().none { it.isFile })
            resolver.registerInputStream(uri, payload.inputStream())
            assertEquals(1, vault.importFiles(token, listOf(uri, uri), null, "sample.bin") { _, _, _, _ -> })
            val first = vault.observe(token).first().files.single()
            assertEquals(payload.size.toLong(), first.size)
            vault.copy(token, first.id, null) { _, _ -> }
            val copy = vault.observe(token).first().files.single { it.id != first.id }
            val result = ByteArrayOutputStream(payload.size)
            resolver.registerOutputStream(target, result)
            vault.export(token, copy.id, target) { _, _ -> }
            assertArrayEquals(payload, result.toByteArray())
            java.io.RandomAccessFile(java.io.File(storeDir, first.id + ".spv"), "rw").use { file ->
                file.setLength(file.length() - 2)
            }
            try {
                vault.openVerified(token, first.id) {}.second.close()
                fail("Damaged file opened")
            } catch (_: VaultUnreadable) {}
            vault.trash(token, first.id)
            vault.erase(token, first.id)
            assertEquals(1, storeDir.listFiles().orEmpty().count { it.isFile })
            assertEquals(copy.id, db.vault().allFiles().single().id)
        } finally { db.close(); session.close(); raw.fill(0); root.deleteRecursively() }
        Unit
    }

    @Test fun partialPlainExportIsReportedAndSourceSurvives() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val raw = Credentials.randomBytes(AesGcm.KEY_BYTES)
        session.open(session.ticket(), raw)
        val token = session.opened.value!!
        val root = java.io.File(app.noBackupFilesDir, "export-" + UUID.randomUUID()).apply { mkdirs() }
        val vault = VaultRepository(app, { db }, session, NonceAllocator(store()), Mutex(), root) {}
        val target = Uri.parse("content://fixture.provider/partial.txt")
        val data = "Różne dane • 🔑".encodeToByteArray()
        var written = false
        var incomplete = false
        try {
            vault.createGenerated(token, "plik.txt", "text/plain", null) { _, _, out -> out.write(data) }
            val item = vault.observe(token).first().files.single()
            val sink = object : java.io.OutputStream() {
                var count = 0
                override fun write(b: Int) {
                    if (++count > 3) throw java.io.IOException("Synthetic storage failure")
                }
            }
            shadowOf(app.contentResolver).registerOutputStream(target, sink)
            try {
                vault.export(token, item.id, target, onIncomplete = { incomplete = true },
                    onWritten = { written = true }) { _, _ -> }
                fail("Incomplete export was reported as successful")
            } catch (_: java.io.IOException) {}
            assertTrue(sink.count > 3)
            assertTrue(incomplete)
            assertFalse(written)
            val result = ByteArrayOutputStream()
            shadowOf(app.contentResolver).registerOutputStream(target, result)
            vault.export(token, item.id, target, onIncomplete = { fail("Unexpected incomplete export") },
                onWritten = { written = true }) { _, _ -> }
            assertTrue(written)
            assertArrayEquals(data, result.toByteArray())
        } finally { session.close(); db.close(); raw.fill(0); root.deleteRecursively() }
        Unit
    }

    @Test fun backupRejectsWrongPasswordAndRestoresNoteAndFile() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val material = Credentials.randomBytes(AesGcm.KEY_BYTES)
        session.open(session.ticket(), material)
        val token = session.opened.value!!
        val allocator = NonceAllocator(store())
        val writers = Mutex()
        val notes = NotebookRepository(db::notebook, allocator, session, writers)
        val root = java.io.File(app.noBackupFilesDir, "fixture-${UUID.randomUUID()}")
        // Robolectric's libcore shadow cannot open directories. Sync the real Linux
        // directory through JVM NIO instead, without altering the Android default.
        val vault = VaultRepository(app, { db }, session, allocator, writers, root) { directory ->
            val path = directory.toPath()
            check(java.nio.file.Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
            java.nio.channels.FileChannel.open(path, java.nio.file.StandardOpenOption.READ,
                java.nio.file.LinkOption.NOFOLLOW_LINKS).use { it.force(true) }
        }
        val preferences = SettingsRepository(app)
        val backup = BackupRepository(app, { db }, vault, allocator, preferences)
        val document = Uri.parse("content://fixture.provider/saved.spbackup")
        val resolver = shadowOf(app.contentResolver)
        val stream = ByteArrayOutputStream()
        val pass = "backup test fixture 123".toCharArray()
        try {
            val note = Draft(newRecordId(), "sample", "private-${UUID.randomUUID()}", null)
            assertTrue(notes.save(token, note))
            val payload = "private file ${UUID.randomUUID()}".encodeToByteArray()
            vault.createGenerated(token, "fixture.txt", "text/plain", null) { _, _, output -> output.write(payload) }
            val file = vault.observe(token).first().files.single()
            val stored = java.io.File(root, "vault-objects").listFiles().orEmpty().filter { it.isFile }
            assertTrue(stored.isNotEmpty())
            assertFalse(stored.any { it.readBytes().decodeToString().contains(payload.decodeToString()) })
            preferences.autoLock(AutoLock.MIN_30)
            preferences.secureWindow(false)
            resolver.registerOutputStream(document, stream)
            // Expose the bytes from the actual output stream only when the newly
            // created document is reopened by create(), not from a prebuilt fixture.
            resolver.registerInputStream(document, object : java.io.InputStream() {
                private val delegate by lazy { stream.toByteArray().inputStream() }
                override fun read(): Int = delegate.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)
                override fun close() = delegate.close()
            })
            val created = backup.create(token, document, pass) { _, _ -> }
            assertEquals(BackupCheck.VERIFIED, created.check)
            assertEquals(created.summary.stamp.toString(), db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
            val bytes = stream.toByteArray()
            assertTrue(bytes.size > 64)
            assertFalse(bytes.decodeToString().contains(note.body))
            assertTrue(notes.save(token, note.copy(body = "newer")))
            preferences.autoLock(AutoLock.IMMEDIATE)
            preferences.secureWindow(true)
            db.vault().setState(VaultStateRow("reminder/backup", "123456789"))
            resolver.registerInputStream(document, bytes.inputStream())
            val checked = backup.verify(token, document, pass) { _, _ -> }
            assertEquals("123456789", db.vault().state("reminder/backup"))
            assertEquals(created.summary.stamp.toString(), db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
            assertEquals(1, checked.notes)
            assertEquals(1, checked.files)
            assertEquals("newer", notes.read(token, note.id).body)
            assertEquals(AutoLock.IMMEDIATE, preferences.settings.first().autoLock)
            assertTrue(preferences.settings.first().secureWindow)
            resolver.registerInputStream(document, bytes.copyOf(bytes.size - 5).inputStream())
            try { backup.verify(token, document, pass) { _, _ -> }; fail("Truncated backup accepted") }
            catch (_: BackupDamaged) {}
            resolver.registerInputStream(document, bytes.inputStream())
            try {
                backup.verify(token, document, "wrong fixture password".toCharArray()) { _, _ -> }
                fail("Wrong password verified")
            } catch (_: BackupPassword) {}
            assertEquals("123456789", db.vault().state("reminder/backup"))
            resolver.registerInputStream(document, bytes.inputStream())
            try {
                backup.restore(token, document, "wrong fixture password".toCharArray(), RestoreMode.REPLACE) { _, _ -> }
                fail("Expected rejection")
            } catch (_: BackupPassword) {}
            assertEquals("newer", notes.read(token, note.id).body)
            resolver.registerInputStream(document, bytes.inputStream())
            backup.restore(token, document, pass, RestoreMode.MERGE) { _, _ -> }
            assertEquals(AutoLock.IMMEDIATE, preferences.settings.first().autoLock)
            assertTrue(preferences.settings.first().secureWindow)
            resolver.registerInputStream(document, bytes.inputStream())
            assertEquals(created.summary.stamp.toString(), db.vault().state(VaultRepository.LAST_BACKUP))
            assertEquals(created.summary.stamp.toString(), db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
            try {
                backup.restore(token, document, pass, RestoreMode.REPLACE) { phase, size ->
                    if (phase == BackupPhase.RESTORE && size > 0) throw kotlinx.coroutines.CancellationException("test")
                }
                fail("Cancelled import committed")
            } catch (_: kotlinx.coroutines.CancellationException) {}
            assertEquals("123456789", db.vault().state(BACKUP_KEY))
            assertEquals(created.summary.stamp.toString(), db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
            assertEquals("newer", notes.read(token, note.id).body)
            resolver.registerInputStream(document, bytes.inputStream())
            val result = backup.restore(token, document, pass, RestoreMode.REPLACE) { _, _ -> }
            assertNull(db.vault().state(VaultRepository.LAST_BACKUP))
            assertNull(db.vault().state(VaultRepository.LAST_VERIFIED_BACKUP))
            assertNull(db.vault().state(BACKUP_KEY))
            assertEquals(1, result.notes)
            assertEquals(1, result.files)
            assertEquals(AutoLock.IMMEDIATE, preferences.settings.first().autoLock)
            assertTrue(preferences.settings.first().secureWindow)
            val restoredFile = vault.observe(token).first().files.single()
            vault.openVerified(token, restoredFile.id) {}.second.use { verified ->
                assertArrayEquals(payload, verified.stream().use { it.readBytes() })
            }
            assertEquals(file.name, restoredFile.name)
            val restored = notes.observe(token).first().notes.single()
            assertEquals(note.body, notes.read(token, restored.id).body)
        } finally { db.close(); session.close(); material.fill(0); pass.fill('0') }
    }

    @Test fun fullBackupFailsButRescueKeepsReadableFilesNotesAndOldBackupDate() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val root = java.io.File(app.noBackupFilesDir, "rescue-${UUID.randomUUID()}").apply { mkdirs() }
        val session = VaultSession()
        val raw = Credentials.randomBytes(AesGcm.KEY_BYTES)
        session.open(session.ticket(), raw)
        val token = session.opened.value!!
        val allocator = NonceAllocator(store())
        val writers = Mutex()
        val notes = NotebookRepository(db::notebook, allocator, session, writers)
        val vault = VaultRepository(app, { db }, session, allocator, writers, root) { directory ->
            java.nio.channels.FileChannel.open(directory.toPath(), java.nio.file.StandardOpenOption.READ)
                .use { it.force(true) }
        }
        val backup = BackupRepository(app, { db }, vault, allocator, SettingsRepository(app, root))
        val resolver = shadowOf(app.contentResolver)
        val pass = "backup rescue fixture 123".toCharArray()
        val full = Uri.parse("content://fixture.provider/full.spbackup")
        val rescue = Uri.parse("content://fixture.provider/RESCUE.spbackup")
        try {
            notes.addFolder(token, "folder", null)
            val folder = notes.observe(token).first().folders.single().id
            val note1 = Draft(newRecordId(), "note1", "Pierwsza treść", folder)
            val note2 = Draft(newRecordId(), "note2", "Druga treść", null)
            notes.save(token, note1); notes.save(token, note2)
            for (i in 1..3) {
                vault.createGenerated(token, "file$i.txt", "text/plain", null) { _, _, out ->
                    out.write("contents-$i-ą".encodeToByteArray())
                }
            }
            val files = vault.observe(token).first().files
            val lost = files.single { it.name == "file3.txt" }
            vault.trash(token, lost.id)
            assertTrue(java.io.File(root, "vault-objects/${lost.id}.spv").delete())
            db.vault().setState(VaultStateRow(VaultRepository.LAST_BACKUP, "123"))
            resolver.registerOutputStream(full, ByteArrayOutputStream())
            try { backup.create(token, full, pass) { _, _ -> }; fail("Full backup accepted missing trashed file") }
            catch (problem: BackupRecordProblem) { assertEquals(lost.id, problem.id) }
            db.notebook().updateFolder(folder, byteArrayOf(0, 1, 2))
            resolver.registerOutputStream(full, ByteArrayOutputStream())
            try { backup.create(token, full, pass) { _, _ -> }; fail("Full backup accepted damaged folder") }
            catch (problem: BackupRecordProblem) { assertEquals(folder, problem.id) }

            val stream = ByteArrayOutputStream()
            resolver.registerOutputStream(rescue, stream)
            val result = backup.create(token, rescue, pass, rescue = true) { _, _ -> }
            assertTrue(result.summary.rescue)
            assertEquals(2, result.summary.omitted)
            assertEquals(1, result.summary.relocated)
            assertEquals(2, result.summary.notes)
            assertEquals(2, result.summary.files)
            assertEquals("123", db.vault().state(VaultRepository.LAST_BACKUP))
            val bytes = stream.toByteArray()
            resolver.registerInputStream(rescue, bytes.inputStream())
            assertEquals(result.summary, backup.verify(token, rescue, pass) { _, _ -> })
            resolver.registerInputStream(rescue, bytes.inputStream())
            try { backup.restore(token, rescue, pass, RestoreMode.REPLACE) { _, _ -> }; fail("Destructive rescue restore") }
            catch (_: BackupRescueReplace) {}
            resolver.registerInputStream(rescue, bytes.inputStream())
            val imported = backup.restore(token, rescue, pass, RestoreMode.MERGE) { _, _ -> }
            assertEquals(2, imported.notes); assertEquals(2, imported.files)
            for (note in notes.observe(token).first().notes.filter { it.id !in setOf(note1.id, note2.id) }) {
                assertEquals(if (note.title == "note1") note1.body else note2.body, notes.read(token, note.id).body)
                assertNull(note.folderId)
            }
            val previousIds = files.map { it.id }.toSet()
            val recovered = vault.observe(token).first().files.filter { it.id !in previousIds }
            assertEquals(2, recovered.size)
            for (file in recovered) {
                val n = file.name.substringAfter("file").substringBefore(".")
                vault.openVerified(token, file.id) {}.second.use { verified ->
                    assertEquals("contents-$n-ą", verified.stream().use { it.readBytes().decodeToString() })
                }
            }
        } finally { db.close(); session.close(); raw.fill(0); pass.fill('0'); root.deleteRecursively() }
        Unit
    }

    @Test fun emptyFolderDeletionChecksTrashAndChildren() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        val session = VaultSession()
        val raw = Credentials.randomBytes(AesGcm.KEY_BYTES)
        session.open(session.ticket(), raw)
        val token = session.opened.value!!
        val allocator = NonceAllocator(store())
        val writers = Mutex()
        val notes = NotebookRepository(db::notebook, allocator, session, writers)
        try {
            notes.addFolder(token, "parent", null)
            val parent = notes.observe(token).first().folders.single().id
            notes.addFolder(token, "child", parent)
            val child = notes.observe(token).first().folders.single { it.parentId == parent }.id
            try { notes.deleteEmptyFolder(token, parent); fail("Parent deleted") } catch (_: FolderNotEmpty) {}
            val note = Draft(newRecordId(), "note", "body", child)
            notes.save(token, note); notes.trash(token, note.id)
            try { notes.deleteEmptyFolder(token, child); fail("Folder with trashed note deleted") } catch (_: FolderNotEmpty) {}
            notes.erase(token, note.id)
            notes.deleteEmptyFolder(token, child); notes.deleteEmptyFolder(token, parent)
            assertTrue(notes.observe(token).first().folders.isEmpty())
            val root = java.io.File(app.noBackupFilesDir, "empty-folder-${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val vault = VaultRepository(app, { db }, session, allocator, writers, root) { directory ->
                    java.nio.channels.FileChannel.open(directory.toPath(), java.nio.file.StandardOpenOption.READ)
                        .use { it.force(true) }
                }
                vault.addFolder(token, "parent", null)
                val vaultParent = vault.observe(token).first().folders.single().id
                vault.addFolder(token, "child", vaultParent)
                val vaultChild = vault.observe(token).first().folders.single { it.parentId == vaultParent }.id
                try { vault.deleteEmptyFolder(token, vaultParent); fail("Vault parent deleted") } catch (_: FolderNotEmpty) {}
                vault.createGenerated(token, "test.txt", "text/plain", vaultChild) { _, _, out -> out.write(42) }
                val file = vault.observe(token).first().files.single().id
                vault.trash(token, file)
                try { vault.deleteEmptyFolder(token, vaultChild); fail("Trashed vault file ignored") } catch (_: FolderNotEmpty) {}
                vault.erase(token, file)
                vault.deleteEmptyFolder(token, vaultChild)
                vault.deleteEmptyFolder(token, vaultParent)
                assertTrue(vault.observe(token).first().folders.isEmpty())
            } finally { root.deleteRecursively() }
        } finally { db.close(); session.close(); raw.fill(0) }
        Unit
    }

    @Test fun reminderPermissionAndPrivateContent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, NotebookDb::class.java).build()
        try {
            val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
            val center = ReminderCenter(app, db::vault, VaultSession(), Mutex())
            val due = (System.currentTimeMillis() - 1000).toString()
            db.vault().setState(VaultStateRow(BACKUP_KEY, due))
            shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
            center.refresh()
            assertTrue(manager.activeNotifications.isEmpty())
            assertFalse(center.observe().first().single().delivered)
            shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            center.refresh()
            val notice = manager.activeNotifications.single().notification
            assertEquals(Notification.VISIBILITY_SECRET, notice.visibility)
            assertEquals(app.getString(R.string.private_alert), notice.extras.getString(Notification.EXTRA_TEXT))
            assertTrue(center.observe().first().single().delivered)
        } finally { db.close() }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 35], qualifiers = "pl-rPL-w411dp-h891dp")
class CredentialUiCompatibilityTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun generatedPasswordIsConcealedAgainAfterPause() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val screen = controller.get()
        val epoch = androidx.compose.runtime.mutableLongStateOf(0L)
        try {
            screen.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.silentpocket.app.ui.LocalSecretEpoch provides epoch.longValue
                ) { com.silentpocket.app.ui.Generator {} }
            }
            val show = screen.getString(R.string.reveal)
            val hide = screen.getString(R.string.conceal)
            compose.onNodeWithText(show).performScrollTo().performClick()
            compose.onNodeWithText(hide).assertExists()
            compose.runOnIdle { epoch.longValue++ }
            compose.onNodeWithText(hide).assertDoesNotExist()
            compose.onNodeWithText(show).assertExists()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun pinConfirmation() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var saved = false
        try {
            controller.get().setContent {
                Column {
                    CredentialSetup(false) { kind, value ->
                        saved = kind == CredentialKind.PIN && value.concatToString() == "734961"
                        value.fill('0')
                    }
                }
            }
            compose.onNodeWithTag("kind-PIN").performClick()
            compose.onNodeWithTag("setup-secret").performTextInput("734961")
            compose.onNodeWithTag("setup-submit").assertIsNotEnabled()
            compose.onNodeWithTag("setup-confirm").performTextInput("734961")
            compose.onNodeWithTag("setup-submit").assertIsEnabled().performClick()
            assertTrue(saved)
        } finally { controller.pause().stop().destroy() }
    }
}

// Only compiled into JVM tests; production uses AndroidKeyStore unconditionally.
private class FixtureKeys : DeviceKeyStore {
    private val entries = mutableMapOf<String, SecretKey>()
    override fun create(biometric: Boolean): String {
        check(!biometric)
        val alias = DeviceKeys.CREDENTIAL_PREFIX + UUID.randomUUID()
        entries[alias] = AesGcm.key(Credentials.randomBytes(AesGcm.KEY_BYTES))
        return alias
    }
    override fun get(alias: String) = entries[alias] ?: throw GeneralSecurityException("Missing fixture")
    override fun delete(alias: String) { entries.remove(alias) }
    override fun prune(keep: Set<String>) { entries.keys.retainAll(keep) }
    fun count() = entries.size
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 35], qualifiers = "pl-rPL-w411dp-h891dp")
class RootUiCompatibilityTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun firstUseCreateNoteLockAndReopen() {
        val app = RuntimeEnvironment.getApplication()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val services = AppServices(app, FixtureKeys())
        val models = ViewModelProvider(activity, viewModelFactory {
            initializer { MainViewModel(services) }
            initializer { VaultViewModel(services) }
        })
        val model = models[MainViewModel::class.java]
        val vault = models[VaultViewModel::class.java]
        try {
            model.started()
            activity.setContent {
                val settings by model.settings.collectAsStateWithLifecycle()
                val opened by model.unlocked.collectAsStateWithLifecycle()
                SilentPocketRoot(model, vault, settings, opened) { false }
            }
            waitTag("kind-PIN")
            compose.onNodeWithTag("kind-PIN").performClick()
            compose.onNodeWithTag("setup-secret").performTextInput("123456")
            compose.onAllNodesWithText(app.getString(R.string.show_credential))[0].performClick()
            compose.runOnIdle { model.clearSecrets() }
            compose.onNodeWithTag("setup-submit").assertIsNotEnabled()
            compose.onAllNodesWithText(app.getString(R.string.hide_credential)).assertCountEquals(0)
            compose.onNodeWithTag("setup-secret").performTextInput("734961")
            compose.onNodeWithTag("setup-confirm").performTextInput("734961")
            compose.onNodeWithTag("setup-submit").performClick()
            waitEnabled("new-note")
            compose.onNodeWithTag("new-note").performClick()
            waitTag("note-title")
            compose.onNodeWithTag("note-title").performTextInput("Fixture title")
            compose.onNodeWithTag("note-body").performTextInput("Fixture body")
            compose.onNodeWithTag("close-editor").performClick()
            waitTag("new-note")
            compose.onNodeWithTag("tab-vault").performClick()
            compose.onNodeWithTag("vault-screen").assertIsDisplayed()
            compose.onNodeWithTag("tab-settings").performClick()
            compose.onNodeWithTag("manual-lock").performClick()
            waitTag("unlock-secret")
            compose.onNodeWithTag("unlock-secret").performTextInput("123456")
            compose.onNodeWithText(app.getString(R.string.show_credential)).performClick()
            compose.runOnIdle { model.clearSecrets() }
            compose.onNodeWithTag("unlock-submit").assertIsNotEnabled()
            compose.onAllNodesWithText(app.getString(R.string.hide_credential)).assertCountEquals(0)
            compose.onNodeWithTag("unlock-secret").performTextInput("734961")
            compose.onNodeWithTag("unlock-submit").performClick()
            waitEnabled("new-note")
            compose.onNodeWithTag("tab-notes").performClick()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Fixture title").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Fixture title").assertIsDisplayed()
            compose.onNodeWithTag("tab-settings").performClick()
            compose.onNodeWithTag("about-app").performScrollTo().performClick()
            compose.onNodeWithText("Made by Maxi & Dżipiti Kapela").assertExists()
            compose.runOnIdle { model.stopped(false) }
            waitTag("unlock-secret")
            assertNull(model.unlocked.value)
            compose.onNodeWithText("Fixture title").assertDoesNotExist()
        } finally {
            try {
                model.lock()
                controller.pause().stop().destroy()
            } finally {
                services.close()
            }
        }
    }

    private fun waitTag(tag: String) {
        compose.waitUntil(30_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitEnabled(tag: String) {
        compose.waitUntil(30_000) {
            compose.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
