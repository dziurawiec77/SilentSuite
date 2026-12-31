package com.silentpocket.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal interface DeviceKeyStore {
    fun create(biometric: Boolean): String
    fun get(alias: String): SecretKey
    fun delete(alias: String)
    fun prune(keep: Set<String>)
}

internal class DeviceKeys(private val namespace: String = "production") : DeviceKeyStore {
    private val store: KeyStore
        get() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    override fun create(biometric: Boolean): String {
        val prefix = if (biometric) BIOMETRIC_PREFIX else CREDENTIAL_PREFIX
        val alias = "$prefix$namespace.${UUID.randomUUID()}"
        val params = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(AesGcm.KEY_BYTES * 8)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)

        if (biometric) {
            params.setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                .setInvalidatedByBiometricEnrollment(true)
        }
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(params.build())
            generateKey()
        }
        return alias
    }

    override fun get(alias: String): SecretKey =
        store.getKey(alias, null) as? SecretKey ?: throw GeneralSecurityException("Missing device key")

    override fun delete(alias: String) {
        // A follow-up cleanup handles entries left over by interrupted operations.
        try {
            store.deleteEntry(alias)
        } catch (_: GeneralSecurityException) {
        }
    }

    override fun prune(keep: Set<String>) {
        val aliases = java.util.Collections.list(store.aliases())
        val credential = "$CREDENTIAL_PREFIX$namespace."
        val biometric = "$BIOMETRIC_PREFIX$namespace."
        aliases.filter { it.startsWith(credential) || it.startsWith(biometric) }
            .filterNot(keep::contains)
            .forEach(::delete)
    }

    companion object {
        private const val PROVIDER = "AndroidKeyStore"
        const val CREDENTIAL_PREFIX = "silentpocket.credential."
        const val BIOMETRIC_PREFIX = "silentpocket.biometric."
    }
}
