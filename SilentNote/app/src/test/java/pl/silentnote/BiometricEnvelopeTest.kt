package pl.silentnote

import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Software-key fixtures verify envelope-format and crypto invariants, not Android authentication. */
class BiometricEnvelopeTest {
    private val password="synthetic-update-1234".toCharArray()
    private val sample=Book(listOf(Note("Łódź","Treść 🌿","Praca",true),Note("Kosz",trash=true)),22,120)
    private fun key():SecretKey=KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun enc(k:SecretKey)=Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,k) }
    private fun dec(k:SecretKey,r:BiometricEnvelope)=Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.DECRYPT_MODE,k,GCMParameterSpec(128,r.iv))
    }
    private fun reject(f:()->Unit) { assertTrue(runCatching(f).isFailure) }
    @Test fun existingVaultUnchangedAndBothUnlockPathsWork() {
        val dir=Files.createTempDirectory("synthetic-update").toFile()
        try {
            val store=Store(dir)
            val original=Vault.create(password).use { it.seal(sample) }
            store.commit(original)
            val k=key()
            val (old,b)=Vault.open(password,store.read())
            val r=old.use { it.wrapForBiometrics(enc(k),vaultHeader(original)) }
            assertEquals(sample,b)
            assertArrayEquals(original,store.read())
            val restored=BiometricEnvelope.decode(r.encode())
            val (unlocked,book)=Vault.openWithBiometrics(store.read(),restored,dec(k,restored))
            val edited=sample.copy(notes=sample.notes+Note("Nowa"))
            assertEquals(sample,book)
            unlocked.use { store.commit(it.seal(edited)) }
            val (regular,reopened)=Vault.open(password,store.read())
            regular.close()
            assertEquals(edited,reopened)
            val (bioNew,bioBook)=Vault.openWithBiometrics(store.read(),restored,dec(k,restored))
            bioNew.close()
            assertEquals(edited,bioBook)
        } finally { dir.deleteRecursively() }
    }

    @Test fun refusesWrongVaultRotatedPasswordOrUnrelatedKeystore() {
        val a=Vault.create(password).use { it.seal(sample) }
        val b=Vault.create(password).use { it.seal(sample) }
        val c=Vault.create("synthetic-new-pass-123".toCharArray()).use { it.seal(sample) }
        val k=key()
        val r=Vault.open(password,a).first.use { it.wrapForBiometrics(enc(k),vaultHeader(a)) }
        for(file in listOf(b,c)) reject { Vault.openWithBiometrics(file,r,dec(k,r)) }
        reject { Vault.openWithBiometrics(a,r,dec(key(),r)) }
        assertFalse(r.matches(vaultHeader(b)))
        assertFalse(r.matches(vaultHeader(c)))
    }

    @Test fun refusesCorruptOrMalformedEnvelopeAndPayload() {
        val a=Vault.create(password).use { it.seal(sample) }
        val k=key()
        val r=Vault.open(password,a).first.use { it.wrapForBiometrics(enc(k),vaultHeader(a)) }
        for(i in listOf(4,36,48,95)) {
            val bad=r.encode().also { it[i]=(it[i].toInt() xor 1).toByte() }
            val corrupted=BiometricEnvelope.decode(bad)
            reject { Vault.openWithBiometrics(a,corrupted,dec(k,corrupted)) }
        }
        reject { BiometricEnvelope.decode(r.encode().copyOf(95)) }
        reject { BiometricEnvelope.decode(r.encode()+byteArrayOf(0)) }
        reject { BiometricEnvelope.decode(r.encode().also { it[0]=0 }) }
        val corrupted=a.clone().also { it[110]=(it[110].toInt() xor 1).toByte() }
        reject { Vault.openWithBiometrics(corrupted,r,dec(k,r)) }
        val (stillValid,value)=Vault.open(password,a)
        stillValid.close()
        assertEquals(sample,value)
    }

    @Test fun cannotWrapClosedOrMismatchedSession() {
        val a=Vault.create(password).use { it.seal(sample) }
        val other=Vault.create(password).use { it.seal(sample) }
        val (session,_)=Vault.open(password,a)
        val k=key()
        reject { session.wrapForBiometrics(enc(k),vaultHeader(other)) }
        session.close()
        reject { session.wrapForBiometrics(enc(k),vaultHeader(a)) }
    }
}
