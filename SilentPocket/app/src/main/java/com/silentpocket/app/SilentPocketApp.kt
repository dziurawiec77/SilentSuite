package com.silentpocket.app

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import com.silentpocket.app.backup.BackupRepository
import com.silentpocket.app.data.NOTEBOOK_MIGRATION_1_2
import com.silentpocket.app.data.DraftJournal
import com.silentpocket.app.data.NotebookDb
import com.silentpocket.app.data.NotebookRepository
import com.silentpocket.app.data.SettingsRepository
import com.silentpocket.app.security.AuthStore
import com.silentpocket.app.security.DeviceKeys
import com.silentpocket.app.security.DeviceKeyStore
import com.silentpocket.app.security.NonceAllocator
import com.silentpocket.app.security.VaultAccess
import com.silentpocket.app.security.VaultSession
import com.silentpocket.app.scan.ScanRepository
import com.silentpocket.app.vault.VaultPreviewLoader
import com.silentpocket.app.vault.VaultRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex

class SilentPocketApp : Application() {
    internal val services by lazy { AppServices(this) }
}

internal class AppServices(app: Application, keys: DeviceKeyStore = DeviceKeys()) : AutoCloseable {
    val session = VaultSession()
    val clipboard by lazy { com.silentpocket.app.security.PrivateClipboard(app) }
    val reminders by lazy { com.silentpocket.app.reminders.ReminderCenter(app, { database.vault() }, session, writers) }
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val closingDraft = MutableStateFlow(false)
    val settings = SettingsRepository(app)
    private val authStore = AuthStore(app)
    private val nonces = NonceAllocator(authStore)
    private val writers = Mutex()
    val access = VaultAccess(authStore, keys, session) {
        app.getDatabasePath(NotebookDb.FILE_NAME).exists()
    }
    private val databaseOwner = lazy {
        Room.databaseBuilder(app, NotebookDb::class.java, NotebookDb.FILE_NAME)
            .addMigrations(NOTEBOOK_MIGRATION_1_2)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }
    private val database by databaseOwner
    private val drafts = DraftJournal(java.io.File(app.noBackupFilesDir, "pending-draft.spd"), nonces)
    val notebook = NotebookRepository({ database.notebook() }, nonces, session, writers, drafts)
    val vault = VaultRepository(app, { database }, session, nonces, writers)
    val backups = BackupRepository(app, { database }, vault, nonces, settings, hasPendingDraft = drafts::exists)
    val preview = VaultPreviewLoader(app, vault)
    val scanner = ScanRepository(vault)

    // Owned by the application process, never by an individual Activity.
    override fun close() {
        session.close()
        applicationScope.cancel()
        if (databaseOwner.isInitialized()) database.close()
    }
}
