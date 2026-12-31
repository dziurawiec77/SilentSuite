package com.silentpocket.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "vault_files")
internal data class VaultRow(@PrimaryKey val id: String, val record: ByteArray)

@Entity(tableName = "vault_folders")
internal data class VaultFolderRow(@PrimaryKey val id: String, val record: ByteArray)

@Entity(tableName = "vault_state")
internal data class VaultStateRow(@PrimaryKey val name: String, val value: String)

@Dao
internal interface VaultDao {
    @androidx.room.Transaction
    suspend fun applyFiles(updates: List<VaultRow>, trash: Boolean) {
        for (row in updates) {
            check(updateFile(row.id, row.record) == 1)
            if (trash) clearState("reminder/f/" + row.id)
        }
    }

    @Query("SELECT * FROM vault_files")
    fun files(): Flow<List<VaultRow>>

    @Query("SELECT * FROM vault_folders")
    fun folders(): Flow<List<VaultFolderRow>>

    @Query("SELECT * FROM vault_files")
    suspend fun allFiles(): List<VaultRow>

    @Query("SELECT * FROM vault_folders")
    suspend fun allFolders(): List<VaultFolderRow>

    @Query("SELECT id FROM vault_files")
    suspend fun fileIds(): List<String>

    @Query("SELECT * FROM vault_files WHERE id = :id")
    suspend fun file(id: String): VaultRow?

    @Query("SELECT * FROM vault_folders WHERE id = :id")
    suspend fun folder(id: String): VaultFolderRow?

    @Insert
    suspend fun addFiles(files: List<VaultRow>)

    @Insert
    suspend fun addFolder(folder: VaultFolderRow)

    @Query("UPDATE vault_files SET record = :record WHERE id = :id")
    suspend fun updateFile(id: String, record: ByteArray): Int

    @Query("DELETE FROM vault_folders WHERE id = :id")
    suspend fun deleteFolder(id: String): Int

    @Query("UPDATE vault_folders SET record = :record WHERE id = :id")
    suspend fun updateFolder(id: String, record: ByteArray): Int

    @Query("DELETE FROM vault_files WHERE id = :id")
    suspend fun eraseFile(id: String): Int

    @Query("DELETE FROM vault_files")
    suspend fun clearFiles()

    @Query("DELETE FROM vault_folders")
    suspend fun clearFolders()

    @Query("SELECT * FROM vault_state WHERE name GLOB 'reminder/*'")
    fun reminders(): Flow<List<VaultStateRow>>

    @Query("DELETE FROM vault_state WHERE name GLOB 'reminder/*'")
    suspend fun clearReminders()

    @Query("SELECT EXISTS(SELECT 1 FROM notes WHERE id = :id)")
    suspend fun hasNote(id: String): Boolean

    @Query("UPDATE vault_state SET value = :mark WHERE name = :ref AND value = :expected")
    suspend fun markDelivered(ref: String, expected: String, mark: String): Int

    @Query("SELECT value FROM vault_state WHERE name = :name")
    suspend fun state(name: String): String?

    @Upsert
    suspend fun setState(value: VaultStateRow)

    @Query("DELETE FROM vault_state WHERE name = :name")
    suspend fun clearState(name: String)
}

internal val NOTEBOOK_MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS vault_files (id TEXT NOT NULL PRIMARY KEY, record BLOB NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS vault_folders (id TEXT NOT NULL PRIMARY KEY, record BLOB NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS vault_state (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
    }
}
