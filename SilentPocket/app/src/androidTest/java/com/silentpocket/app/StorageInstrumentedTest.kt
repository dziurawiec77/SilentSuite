package com.silentpocket.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.silentpocket.app.data.Draft
import com.silentpocket.app.data.NotebookDb
import com.silentpocket.app.data.NotebookRepository
import com.silentpocket.app.data.UnreadableRecord
import com.silentpocket.app.data.newRecordId
import com.silentpocket.app.security.AuthStore
import com.silentpocket.app.security.CredentialKind
import com.silentpocket.app.security.DeviceKeys
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.security.RetryLater
import com.silentpocket.app.security.SessionClosed
import com.silentpocket.app.security.VaultAccess
import com.silentpocket.app.security.VaultSession
import com.silentpocket.app.security.WrongCredential
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun installedPackageDoesNotAskForNetworkOrAdvertisingPermissions() {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val forbidden = setOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
            "com.google.android.gms.permission.AD_ID", "android.permission.ACCESS_ADSERVICES_AD_ID")
        assertTrue(info.requestedPermissions.orEmpty().none(forbidden::contains))
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun protectedNotebookSurvivesNewKeysSessionAndDetectsDamage() = runBlocking {
        val suffix = UUID.randomUUID().toString()
        val fileName = "notebook-test-$suffix.db"
        val preferencesName = "identity-test-$suffix"
        val store = AuthStore(context, preferencesName)
        val keys = DeviceKeys("test-$suffix")
        var db = database(fileName)
        val firstSession = VaultSession()
        val firstAccess = VaultAccess(store, keys, firstSession) { context.getDatabasePath(fileName).exists() }
        val title = "PRIVATE_TITLE_$suffix"
        val bodySentinel = "PRIVATE_BODY_$suffix"
        val body = "$bodySentinel and text beyond the preview ${"a".repeat(220)} full search term"
        val folder = "PRIVATE_FOLDER_$suffix"
        val pin = "619742"
        val password = "test portal passphrase"
        val id = newRecordId()

        try {
            firstAccess.initialize()
            firstAccess.setup(CredentialKind.PIN, pin.toCharArray(), firstSession.ticket())
            val first = checkNotNull(firstSession.opened.value)
            val sequences = NonceAllocator(store)
            val repo = NotebookRepository(db::notebook, sequences, firstSession)
            repo.addFolder(first, folder, null)
            val target = repo.observe(first).first().folders.single().id
            assertTrue(repo.save(first, Draft(id, title, body, target)))
            assertEquals(setOf(id), repo.findBodies(first, listOf(id), "full search term"))
            val initialIv = checkNotNull(db.notebook().note(id)).body.slice(1..12)
            repo.pin(first, id)
            repo.favorite(first, id)
            assertTrue(repo.read(first, id).header.pinned)
            assertTrue(repo.read(first, id).header.favorite)
            repo.trash(first, id)
            assertNotNull(repo.read(first, id).header.trashedAt)
            repo.restore(first, id)
            assertNull(repo.read(first, id).header.trashedAt)
            firstAccess.change(pin.toCharArray(), CredentialKind.PASSWORD, password.toCharArray(), first)
            firstSession.close()
            rejects<SessionClosed> { repo.read(first, id) }
            db.close()

            val persisted = context.getDatabasePath(fileName).readBytes().decodeToString()
            assertFalse(persisted.contains(title))
            assertFalse(persisted.contains(bodySentinel))
            assertFalse(persisted.contains(folder))
            val prefs = File(context.noBackupFilesDir, "$preferencesName.preferences_pb").readBytes()
            assertFalse(prefs.decodeToString().contains(password))

            val nextSession = VaultSession()
            val nextAccess = VaultAccess(store, keys, nextSession) { true }
            nextAccess.initialize()
            rejects<WrongCredential> { nextAccess.unlock(pin.toCharArray(), nextSession.ticket()) }
            assertNull(nextSession.opened.value)
            nextAccess.unlock(password.toCharArray(), nextSession.ticket())
            val second = checkNotNull(nextSession.opened.value)
            db = database(fileName)
            val restored = NotebookRepository(db::notebook, NonceAllocator(store), nextSession)
            assertEquals(body, restored.read(second, id).body)
            restored.save(second, Draft(id, title, "$body!", target))
            val updated = checkNotNull(db.notebook().note(id)).body
            assertNotEquals(initialIv, updated.slice(1..12))
            updated[updated.lastIndex] = (updated.last().toInt() xor 1).toByte()
            withContext(Dispatchers.IO) {
                db.openHelper.writableDatabase.execSQL("UPDATE notes SET body = ? WHERE id = ?", arrayOf(updated, id))
            }
            rejects<UnreadableRecord> { restored.read(second, id) }
            restored.trash(second, id)
            restored.erase(second, id)
            assertNull(db.notebook().note(id))
            nextSession.close()
        } finally {
            firstSession.close()
            db.close()
            keys.prune(emptySet())
            context.deleteDatabase(fileName)
        }
    }

    @Test
    fun threeFailedAttemptsStartCredentialCooldown() = runBlocking {
        val suffix = UUID.randomUUID().toString()
        val store = AuthStore(context, "retry-test-$suffix")
        val keys = DeviceKeys("retry-$suffix")
        val session = VaultSession()
        val access = VaultAccess(store, keys, session) { false }
        try {
            access.setup(CredentialKind.PIN, "619742".toCharArray(), session.ticket())
            session.close()
            repeat(3) {
                rejects<WrongCredential> { access.unlock("019742".toCharArray(), session.ticket()) }
            }
            rejects<RetryLater> { access.unlock("619742".toCharArray(), session.ticket()) }
            assertNull(session.opened.value)
        } finally {
            session.close()
            keys.prune(emptySet())
        }
    }

    private fun database(name: String): NotebookDb = Room.databaseBuilder(context, NotebookDb::class.java, name)
        .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build()

    private suspend inline fun <reified T : Throwable> rejects(block: () -> Unit) {
        try {
            block()
            fail("Expected ${T::class.java.simpleName}")
        } catch (failure: Throwable) {
            if (failure !is T) throw failure
        }
    }
}
