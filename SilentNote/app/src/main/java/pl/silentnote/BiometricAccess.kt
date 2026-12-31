package pl.silentnote

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.DataInputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** All Keystore and record I/O is called on NotebookModel's serial disk queue.
 * No biometric templates or plaintext passwords/data keys are stored here. */
internal class BiometricAccess(private val context:Context) {
    private val file=File(context.noBackupFilesDir,"biometric.bin")
    private val record=AtomicFile(file)
    private val alias="SilentNote.biometric.v1"
    fun configured()=file.exists() || File(file.path+".bak").exists()
    fun available()=runCatching {
        context.getSystemService(BiometricManager::class.java)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)
    private fun keys()=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun disable() {
        // If no envelope exists, no biometric path to the data key exists. An
        // unused key from a cancelled enrollment is replaced on the next enrollment.
        if(!configured()) return
        val removed=runCatching { keys().deleteEntry(alias) }
        record.delete()
        check(!configured())
        removed.getOrThrow()
    }

    fun prepareEnrollment():Cipher {
        check(available())
        disable()
        val ks=keys()
        ks.deleteEntry(alias)
        val spec=KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        val k=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
            .apply { init(spec) }.generateKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,k) }
    }

    fun finishEnrollment(vault:Vault,cipher:Cipher,file:ByteArray) {
        val wrapped=vault.wrapForBiometrics(cipher,vaultHeader(file))
        val out=record.startWrite()
        try {
            out.write(wrapped.encode())
            record.finishWrite(out)
        } catch(e:Throwable) { record.failWrite(out); throw e }
        check(readRecordBytes().contentEquals(wrapped.encode()))
    }

    private fun readRecordBytes()=DataInputStream(record.openRead()).use {
        ByteArray(BiometricEnvelope.SIZE).also { data ->
            it.readFully(data)
            require(it.read()==-1)
        }
    }

    class Unlock(val cipher:Cipher,val record:BiometricEnvelope)
    fun prepareUnlock(file:ByteArray):Unlock {
        check(available())
        val envelope=BiometricEnvelope.decode(readRecordBytes())
        require(envelope.matches(vaultHeader(file)))
        val key=keys().getKey(alias,null) as? SecretKey ?: error("No biometric key")
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,envelope.iv))
        }
        return Unlock(cipher,envelope)
    }
}
