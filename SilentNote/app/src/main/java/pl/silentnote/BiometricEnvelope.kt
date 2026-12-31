package pl.silentnote

import java.nio.ByteBuffer
import java.security.MessageDigest

/** Device-local ciphertext only. The .snote v1 format does not change. */
internal class BiometricEnvelope(val binding:ByteArray, val iv:ByteArray, val wrapped:ByteArray) {
    init { require(binding.size==32 && iv.size==12 && wrapped.size==48) }
    fun matches(header:ByteArray)=MessageDigest.isEqual(binding,vaultBinding(header))
    fun encode():ByteArray = ByteBuffer.allocate(SIZE).putInt(MAGIC)
        .put(binding).put(iv).put(wrapped).array()
    companion object {
        const val SIZE=96
        private const val MAGIC=0x534e4231 // SNB1
        fun decode(bytes:ByteArray):BiometricEnvelope {
            require(bytes.size==SIZE)
            val b=ByteBuffer.wrap(bytes)
            require(b.int==MAGIC)
            fun take(n:Int)=ByteArray(n).also { b.get(it) }
            return BiometricEnvelope(take(32),take(12),take(48))
        }
    }
}
