package com.silentpocket.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class ThemeChoice { SYSTEM, LIGHT, DARK, AMOLED }
internal enum class AutoLock(val millis: Long) {
    IMMEDIATE(0), SEC_30(30_000), MIN_1(60_000), MIN_5(300_000), MIN_15(900_000), MIN_30(1_800_000)
}

internal data class UserSettings(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val autoLock: AutoLock = AutoLock.IMMEDIATE,
    val secureWindow: Boolean = true,
    val maskLists: Boolean = false
)

internal class SettingsRepository(context: Context, directory: File = context.noBackupFilesDir) {
    private val data = PreferenceDataStoreFactory.create {
        File(directory, "settings.preferences_pb")
    }

    val settings = data.data.map { preferences ->
        UserSettings(
            ThemeChoice.entries.firstOrNull { it.name == preferences[THEME] } ?: ThemeChoice.SYSTEM,
            AutoLock.entries.firstOrNull { it.name == preferences[AUTO_LOCK] } ?: AutoLock.IMMEDIATE,
            preferences[SECURE_WINDOW] ?: true,
            preferences[MASK_LISTS] ?: false
        )
    }.distinctUntilChanged()

    suspend fun theme(value: ThemeChoice) {
        data.edit { it[THEME] = value.name }
    }

    suspend fun autoLock(value: AutoLock) {
        data.edit { it[AUTO_LOCK] = value.name }
    }

    suspend fun maskLists(value: Boolean) {
        data.edit { it[MASK_LISTS] = value }
    }

    suspend fun secureWindow(value: Boolean) {
        data.edit { it[SECURE_WINDOW] = value }
    }

    suspend fun applyBackup(value: UserSettings) {
        data.edit {
            // A portable backup must not silently weaken local protection.
            it[THEME] = value.theme.name
        }
    }

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val AUTO_LOCK = stringPreferencesKey("auto_lock")
        val MASK_LISTS = booleanPreferencesKey("mask_lists")
        val SECURE_WINDOW = booleanPreferencesKey("secure_window")
    }
}
