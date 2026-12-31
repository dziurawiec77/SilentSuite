package com.silentpocket.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
internal data class NoteRow(@PrimaryKey val id: String, val header: ByteArray, val body: ByteArray)

internal data class HeaderRow(val id: String, val header: ByteArray)
internal data class BodyRow(val id: String, val body: ByteArray)

@Entity(tableName = "folders")
internal data class FolderRow(@PrimaryKey val id: String, val record: ByteArray)

@Dao
internal interface NotebookDao {
    @Query("DELETE FROM vault_state WHERE name = :name")
    suspend fun removeAlarm(name: String)

    @androidx.room.Transaction
    suspend fun applyHeaders(updates: List<HeaderRow>, trash: Boolean) {
        for (row in updates) {
            check(updateHeader(row.id, row.header) == 1)
            if (trash) removeAlarm("reminder/n/" + row.id)
        }
    }

    @Query("SELECT id, header FROM notes")
    fun headers(): Flow<List<HeaderRow>>

    @Query("SELECT id, header FROM notes")
    suspend fun allHeaders(): List<HeaderRow>

    @Query("SELECT * FROM folders")
    fun folders(): Flow<List<FolderRow>>

    @Query("SELECT id FROM notes")
    suspend fun noteIds(): List<String>

    @Query("SELECT * FROM folders")
    suspend fun allFolders(): List<FolderRow>

    @Query("DELETE FROM notes")
    suspend fun clearNotes()

    @Query("DELETE FROM folders")
    suspend fun clearFolders()

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun note(id: String): NoteRow?

    @Query("SELECT id, body FROM notes WHERE id IN (:ids)")
    suspend fun bodies(ids: List<String>): List<BodyRow>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun folder(id: String): FolderRow?

    @Insert
    suspend fun insertRestored(note: NoteRow)

    @Upsert
    suspend fun save(note: NoteRow)

    @Query("UPDATE notes SET header = :header WHERE id = :id")
    suspend fun updateHeader(id: String, header: ByteArray): Int

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun erase(id: String): Int

    @Insert
    suspend fun addFolder(folder: FolderRow)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolder(id: String): Int

    @Query("UPDATE folders SET record = :record WHERE id = :id")
    suspend fun updateFolder(id: String, record: ByteArray): Int
}

@Database(
    entities = [NoteRow::class, FolderRow::class, VaultRow::class, VaultFolderRow::class, VaultStateRow::class],
    version = 2,
    exportSchema = true
)
internal abstract class NotebookDb : RoomDatabase() {
    abstract fun notebook(): NotebookDao
    abstract fun vault(): VaultDao

    companion object {
        const val FILE_NAME = "notebook.db"
    }
}
