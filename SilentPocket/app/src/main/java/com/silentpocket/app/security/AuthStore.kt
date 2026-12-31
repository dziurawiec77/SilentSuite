package com.silentpocket.app.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class WrappedKey(val alias: String, val packet: ByteArray)
internal data class AuthProfile(
    val kind: CredentialKind,
    val salt: ByteArray,
    val credential: WrappedKey,
    val biometric: WrappedKey?
)
internal data class AuthSummary(val kind: CredentialKind, val hasBiometric: Boolean)

internal class RetryLater(val millis: Long) : IllegalStateException()
internal class MissingProfile : IllegalStateException()
internal class WrongCredential : IllegalArgumentException()
internal class InvalidCredential : IllegalArgumentException()

internal class AuthStore(context: Context, storageName: String = "identity") {
    private val resolver = context.contentResolver
    private val store = PreferenceDataStoreFactory.create {
        File(context.noBackupFilesDir, "$storageName.preferences_pb")
    }

    val profiles = store.data.map { preferences ->
        preferences.profile()?.let { AuthSummary(it.kind, it.biometric != null) }
    }.distinctUntilChanged()

    suspend fun profile(): AuthProfile? = store.data.first().profile()

    suspend fun initialize(kind: CredentialKind, salt: ByteArray, wrapper: WrappedKey) {
        store.edit {
            check(it[version] == null)
            it[version] = 1
            it[nextNonce] = 0L
            it[credentialKind] = kind.name
            it[credentialSalt] = salt
            it[credentialAlias] = wrapper.alias
            it[credentialPacket] = wrapper.packet
        }
    }

    suspend fun replaceCredential(kind: CredentialKind, salt: ByteArray, wrapper: WrappedKey) {
        store.edit {
            check(it[version] == 1)
            it[credentialKind] = kind.name
            it[credentialSalt] = salt
            it[credentialAlias] = wrapper.alias
            it[credentialPacket] = wrapper.packet
            it.remove(tries)
            it.remove(triedAt)
            it.remove(boot)
        }
    }

    suspend fun setBiometric(wrapper: WrappedKey?) {
        store.edit {
            check(it[version] == 1)
            if (wrapper == null) {
                it.remove(biometricAlias)
                it.remove(biometricPacket)
            } else {
                it[biometricAlias] = wrapper.alias
                it[biometricPacket] = wrapper.packet
            }
        }
    }

    suspend fun beginVerification() {
        val now = SystemClock.elapsedRealtime()
        val bootCount = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1)
        var wait = 0L
        store.edit {
            check(it[version] == 1)
            val window = RetryWindow(it[tries] ?: 0, it[triedAt] ?: 0, it[boot] ?: -1)
                .onBoot(now, bootCount)
            wait = window.remaining(now)
            val updated = if (wait == 0L) window.begin(now, bootCount) else window
            it[tries] = updated.attempts
            it[triedAt] = updated.recordedAt
            it[boot] = updated.boot
        }
        if (wait > 0) throw RetryLater(wait)
    }

    // Count before verification, but impose the full delay after a failed attempt.
    // Slow key derivation must not consume the entire cooldown.
    suspend fun recordFailedVerification() {
        val now = SystemClock.elapsedRealtime()
        val bootCount = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1)
        store.edit {
            check((it[tries] ?: 0) > 0)
            it[triedAt] = now
            it[boot] = bootCount
        }
    }

    suspend fun clearVerification() {
        store.edit {
            it.remove(tries)
            it.remove(triedAt)
            it.remove(boot)
        }
    }

    suspend fun reserve(count: Long): Long {
        val updated = store.edit {
            check(it[version] == 1)
            val first = checkNotNull(it[nextNonce])
            check(first >= 0 && first <= NoteNonce.EXCLUSIVE_LIMIT - count)
            it[nextNonce] = first + count
        }
        return checkNotNull(updated[nextNonce]) - count
    }

    private fun Preferences.profile(): AuthProfile? {
        val format = this[version]
        if (format == null) {
            check(asMap().isEmpty())
            return null
        }
        check(format == 1)
        val kind = CredentialKind.valueOf(checkNotNull(this[credentialKind]))
        val salt = checkNotNull(this[credentialSalt])
        check(salt.size == Credentials.SALT_BYTES)
        val alias = checkNotNull(this[credentialAlias])
        check(alias.startsWith(DeviceKeys.CREDENTIAL_PREFIX))
        val credential = WrappedKey(alias, checkNotNull(this[credentialPacket]))
        val bioAlias = this[biometricAlias]
        val bioPacket = this[biometricPacket]
        val biometric = if (bioAlias != null && bioPacket != null &&
            bioAlias.startsWith(DeviceKeys.BIOMETRIC_PREFIX)
        ) WrappedKey(bioAlias, bioPacket) else null
        return AuthProfile(kind, salt, credential, biometric)
    }

    private companion object {
        val version = intPreferencesKey("version")
        val nextNonce = longPreferencesKey("next_nonce")
        val credentialKind = stringPreferencesKey("credential_kind")
        val credentialSalt = byteArrayPreferencesKey("credential_salt")
        val credentialAlias = stringPreferencesKey("credential_alias")
        val credentialPacket = byteArrayPreferencesKey("credential_packet")
        val biometricAlias = stringPreferencesKey("biometric_alias")
        val biometricPacket = byteArrayPreferencesKey("biometric_packet")
        val tries = intPreferencesKey("tries")
        val triedAt = longPreferencesKey("tried_at")
        val boot = intPreferencesKey("boot")
    }
}

internal class NonceAllocator(private val store: AuthStore) {
    private val lock = Mutex()
    private var next = 0L
    private var end = 0L

    suspend fun take(): ByteArray = lock.withLock {
        if (next == end) {
            next = store.reserve(BATCH)
            end = next + BATCH
        }
        NoteNonce.at(next++)
    }

    private companion object {
        const val BATCH = 128L
    }
}
