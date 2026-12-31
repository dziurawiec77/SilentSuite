package com.silentpocket.app.security

import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class VaultAccess(
    private val store: AuthStore,
    private val keys: DeviceKeyStore,
    private val session: VaultSession,
    private val notebookExists: () -> Boolean
) {
    private val mutex = Mutex()
    val profiles = store.profiles

    suspend fun initialize() = operation {
        val profile = store.profile()
        if (profile == null && notebookExists()) throw MissingProfile()
        keys.prune(setOfNotNull(profile?.credential?.alias, profile?.biometric?.alias))
    }

    suspend fun setup(kind: CredentialKind, secret: CharArray, ticket: Long) = operation {
        if (!kind.accepts(secret)) throw InvalidCredential()
        if (store.profile() != null || notebookExists()) throw MissingProfile()
        val dataKey = Credentials.randomBytes(AesGcm.KEY_BYTES)
        try {
            val (salt, wrapper) = wrapCredential(kind, secret, dataKey)
            store.initialize(kind, salt, wrapper)
            session.open(ticket, dataKey)
        } finally {
            dataKey.fill(0)
        }
    }

    suspend fun unlock(secret: CharArray, ticket: Long) = operation {
        val profile = requiredProfile()
        val dataKey = verify(profile, secret)
        try {
            store.clearVerification()
            session.open(ticket, dataKey)
        } finally {
            dataKey.fill(0)
        }
    }

    suspend fun change(old: CharArray, kind: CredentialKind, secret: CharArray, token: Long) = operation {
        if (!kind.accepts(secret)) throw InvalidCredential()
        val profile = requiredProfile()
        val unlockedKey = session.copyKey(token)
        try {
            val verifiedKey = verify(profile, old)
            try {
                check(MessageDigest.isEqual(unlockedKey, verifiedKey))
                store.clearVerification()
                val (salt, wrapper) = wrapCredential(kind, secret, verifiedKey)
                if (session.opened.value != token) {
                    keys.delete(wrapper.alias)
                    throw SessionClosed()
                }
                store.replaceCredential(kind, salt, wrapper)
                keys.delete(profile.credential.alias)
            } finally {
                verifiedKey.fill(0)
            }
        } finally {
            unlockedKey.fill(0)
        }
    }

    suspend fun prepareBiometricUnlock(ticket: Long): BiometricOperation = operation {
        val wrapped = requiredProfile().biometric ?: throw MissingProfile()
        val cipher = AesGcm.prepareOpen(keys.get(wrapped.alias), wrapped.packet)
        BiometricOperation.Open(cipher, ticket, wrapped)
    }

    suspend fun prepareBiometricEnrollment(token: Long, secret: CharArray): BiometricOperation = operation {
        confirmSessionCredential(token, secret)
        val alias = keys.create(biometric = true)
        try {
            val cipher = Cipher.getInstance(AesGcm.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(alias))
            BiometricOperation.Enroll(cipher, token, alias)
        } catch (failure: Exception) {
            keys.delete(alias)
            throw failure
        }
    }

    suspend fun finishBiometric(prompt: BiometricOperation, cipher: Cipher) = operation {
        check(cipher === prompt.cipher)
        val profile = requiredProfile()
        when (prompt) {
            is BiometricOperation.Open -> {
                check(profile.biometric?.alias == prompt.wrapped.alias)
                val dataKey = AesGcm.finishOpen(cipher, prompt.wrapped.packet, BIOMETRIC_AAD)
                try {
                    session.open(prompt.ticket, dataKey)
                } finally {
                    dataKey.fill(0)
                }
            }

            is BiometricOperation.Enroll -> {
                val dataKey = session.copyKey(prompt.token)
                try {
                    val packet = AesGcm.finishSeal(cipher, dataKey, BIOMETRIC_AAD)
                    if (session.opened.value != prompt.token) throw SessionClosed()
                    store.setBiometric(WrappedKey(prompt.alias, packet))
                    profile.biometric?.alias?.let(keys::delete)
                } finally {
                    dataKey.fill(0)
                }
            }
        }
    }

    suspend fun cancelBiometric(prompt: BiometricOperation) = operation {
        if (prompt is BiometricOperation.Enroll && store.profile()?.biometric?.alias != prompt.alias) {
            keys.delete(prompt.alias)
        }
    }

    suspend fun disableBiometric(token: Long, secret: CharArray) = operation {
        confirmSessionCredential(token, secret)
        val profile = requiredProfile()
        store.setBiometric(null)
        profile.biometric?.alias?.let(keys::delete)
    }

    private suspend fun confirmSessionCredential(token: Long, secret: CharArray) {
        val current = session.copyKey(token)
        try {
            val verified = verify(requiredProfile(), secret)
            try {
                check(MessageDigest.isEqual(current, verified))
                store.clearVerification()
                if (session.opened.value != token) throw SessionClosed()
            } finally { verified.fill(0) }
        } finally { current.fill(0) }
    }

    private suspend fun requiredProfile(): AuthProfile = store.profile() ?: throw MissingProfile()

    private suspend fun verify(profile: AuthProfile, secret: CharArray): ByteArray {
        store.beginVerification()
        if (!profile.kind.accepts(secret)) {
            store.recordFailedVerification()
            throw WrongCredential()
        }
        val aad = credentialAad(profile.kind, profile.salt)
        val inside = AesGcm.open(keys.get(profile.credential.alias), profile.credential.packet, aad)
        val derived = Credentials.derive(secret, profile.salt)
        return try {
            AesGcm.open(AesGcm.key(derived), inside, aad)
        } catch (_: AEADBadTagException) {
            store.recordFailedVerification()
            throw WrongCredential()
        } finally {
            derived.fill(0)
            inside.fill(0)
        }
    }

    private fun wrapCredential(kind: CredentialKind, secret: CharArray, dataKey: ByteArray):
        Pair<ByteArray, WrappedKey> {
        val salt = Credentials.randomBytes(Credentials.SALT_BYTES)
        val aad = credentialAad(kind, salt)
        val derived = Credentials.derive(secret, salt)
        val inside = try {
            AesGcm.seal(AesGcm.key(derived), dataKey, aad)
        } finally {
            derived.fill(0)
        }
        try {
            val alias = keys.create(biometric = false)
            return try {
                salt to WrappedKey(alias, AesGcm.seal(keys.get(alias), inside, aad))
            } catch (failure: Exception) {
                keys.delete(alias)
                throw failure
            }
        } finally {
            inside.fill(0)
        }
    }

    private suspend fun <T> operation(block: suspend () -> T): T =
        withContext(Dispatchers.IO + NonCancellable) {
            mutex.withLock { block() }
        }

    private fun credentialAad(kind: CredentialKind, salt: ByteArray) =
        "SilentPocket/credential/v1/${kind.name}/".encodeToByteArray() + salt

    private companion object {
        val BIOMETRIC_AAD = "SilentPocket/biometric/v1".encodeToByteArray()
    }
}

internal sealed class BiometricOperation(val cipher: Cipher) {
    class Open(cipher: Cipher, val ticket: Long, val wrapped: WrappedKey) : BiometricOperation(cipher)
    class Enroll(cipher: Cipher, val token: Long, val alias: String) : BiometricOperation(cipher)
}
