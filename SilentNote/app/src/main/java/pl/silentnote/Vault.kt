package pl.silentnote

import java.io.*
import java.nio.ByteBuffer
import java.nio.file.*
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.*
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

data class Note(val title:String="", val body:String="", val folder:String="",
                val pinned:Boolean=false, val trash:Boolean=false, val date:Long=0)
data class Book(val notes:List<Note> = emptyList(), val size:Int=18, val timeout:Int=60) {
    fun filter(bin:Boolean, folder:String?, q:String, alpha:Boolean):List<Int> {
        val query=NoteQuery(q)
        val hits=ArrayList<Int>()
        for(i in notes.indices) {
            if(Thread.currentThread().isInterrupted) return emptyList()
            val n=notes[i]
            if(n.trash==bin && (folder==null || n.folder==folder) &&
                (query.matches(n.title) || query.matches(n.body))) hits.add(i)
        }
        hits.sortWith(compareByDescending<Int>{ notes[it].pinned }.then(
            if(alpha) compareBy { notes[it].title.lowercase() } else compareByDescending { notes[it].date }))
        return hits
    }
    fun encode():ByteArray {
        val out=ByteBuffer.allocate(encodedSize())
        fun field(s:String) {
            val b=s.encodeToByteArray(throwOnInvalidSequence=true)
            try { out.putInt(b.size).put(b) } finally { b.fill(0) }
        }
        try {
            out.putInt(size).putInt(timeout).putInt(notes.size)
            for(n in notes) {
                field(n.title)
                field(n.body)
                field(n.folder)
                out.putLong(n.date)
                out.put(if(n.pinned) 1.toByte() else 0.toByte())
                out.put(if(n.trash) 1.toByte() else 0.toByte())
            }
            check(!out.hasRemaining())
            return out.array()
        } catch(e:Throwable) { out.array().fill(0); throw e }
    }
    companion object {
        fun decode(raw:ByteArray):Book {
            require(raw.size in BOOK_HEADER..MAX_BOOK_BYTES)
            val d=DataInputStream(raw.inputStream())
            fun field(max:Int):String {
                val n=d.readInt()
                require(n in 0..minOf(max,d.available()))
                val bytes=ByteArray(n)
                return try { d.readFully(bytes); bytes.decodeToString(throwOnInvalidSequence=true) } finally { bytes.fill(0) }
            }
            fun flag()=d.readUnsignedByte().also { require(it<=1) }==1
            val size=d.readInt()
            val timeout=d.readInt()
            require(size in 14..32 && timeout in 15..600)
            val notes=List(d.readInt().also { require(it in 0..MAX_NOTES) }) {
                val t=field(1024).also { require(it.length<=MAX_TITLE) }
                val b=field(1048576).also { require(it.length<=MAX_BODY) }
                val f=field(512).also { require(it.length<=MAX_FOLDER) }
                val time=d.readLong()
                Note(t,b,f,flag(),flag(),time)
            }
            require(d.available()==0)
            return Book(notes,size,timeout)
        }
    }
}

private val rng=SecureRandom()
private fun random(n:Int)=ByteArray(n).also(rng::nextBytes)
private val prefix=ByteBuffer.allocate(20).putInt(0x534e4f54).putInt(1)
    .putInt(19456).putInt(2).putInt(1).array()
private fun derive(password:CharArray,salt:ByteArray):ByteArray {
    require(password.size in 1..256)
    val params=Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
        .withVersion(Argon2Parameters.ARGON2_VERSION_13).withSalt(salt)
        .withMemoryAsKB(19456).withIterations(2).withParallelism(1).build()
    val generator=Argon2BytesGenerator()
    generator.init(params)
    val bytes=params.charToByteConverter.convert(password)
    val result=ByteArray(32)
    try {
        generator.generateBytes(bytes,result)
        return result
    } catch(e:Throwable) {
        result.fill(0)
        throw e
    } finally { bytes.fill(0); params.clear() }
}
private fun crypt(mode:Int,key:ByteArray,iv:ByteArray,aad:ByteArray,input:ByteArray):ByteArray {
    val cipher=Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(mode,SecretKeySpec(key,"AES"),GCMParameterSpec(128,iv))
    cipher.updateAAD(aad)
    return cipher.doFinal(input)
}
internal fun vaultHeader(file:ByteArray):ByteArray {
    require(file.size in 136..LIMIT && file.copyOf(20).contentEquals(prefix))
    return file.copyOfRange(0,96)
}
internal fun vaultBinding(header:ByteArray):ByteArray =
    MessageDigest.getInstance("SHA-256").digest(header)

class Vault private constructor(private val key:ByteArray,private val header:ByteArray):Closeable {
    private var closed=false
    fun seal(book:Book):ByteArray {
        check(!closed)
        val iv=random(12)
        val raw=book.encode()
        return try { header+iv+crypt(Cipher.ENCRYPT_MODE,key,iv,header+iv,raw) }
        finally { raw.fill(0) }
    }
    // Only the authenticated cryptographic operation may receive the data key.
    // The existing password envelope and every .snote byte are left unchanged.
    internal fun wrapForBiometrics(cipher:Cipher, currentHeader:ByteArray):BiometricEnvelope {
        check(!closed)
        require(MessageDigest.isEqual(header,currentHeader))
        val iv=checkNotNull(cipher.iv)
        require(iv.size==12)
        cipher.updateAAD(header)
        return BiometricEnvelope(vaultBinding(header),iv,cipher.doFinal(key))
    }
    override fun close() { key.fill(0); closed=true }
    companion object {
        fun create(pass:CharArray):Vault {
            require(validNewPassword(pass))
            val salt=random(16)
            val iv=random(12)
            val aad=prefix+salt+iv
            val k=derive(pass,salt)
            val data=random(32)
            return try { Vault(data,aad+crypt(Cipher.ENCRYPT_MODE,k,iv,aad,data)) }
            catch(e:Throwable) { data.fill(0); throw e }
            finally { k.fill(0) }
        }
        fun open(pass:CharArray,file:ByteArray):Pair<Vault,Book> {
            val header=vaultHeader(file)
            fun part(a:Int,b:Int)=file.copyOfRange(a,b)
            val k=derive(pass,part(20,36))
            val data=try { crypt(Cipher.DECRYPT_MODE,k,part(36,48),part(0,48),part(48,96)) }
                finally { k.fill(0) }
            return openWithKey(file,header,data)
        }
        internal fun openWithBiometrics(file:ByteArray,record:BiometricEnvelope,cipher:Cipher):Pair<Vault,Book> {
            val header=vaultHeader(file)
            require(record.matches(header) && MessageDigest.isEqual(record.iv,cipher.iv))
            cipher.updateAAD(header)
            return openWithKey(file,header,cipher.doFinal(record.wrapped))
        }
        private fun openWithKey(file:ByteArray,header:ByteArray,data:ByteArray):Pair<Vault,Book> {
            try {
                require(data.size==32)
                val raw=crypt(Cipher.DECRYPT_MODE,data,file.copyOfRange(96,108),
                    file.copyOfRange(0,108),file.copyOfRange(108,file.size))
                return try { Vault(data,header) to Book.decode(raw) } finally { raw.fill(0) }
            } catch(e:Throwable) { data.fill(0); throw e }
        }
    }
}
fun bounded(input:InputStream):ByteArray=input.use {
    val out=ByteArrayOutputStream()
    val buf=ByteArray(8192)
    while(true) {
        val n=it.read(buf)
        if(n<0) break
        require(n>0 && out.size()+n<=LIMIT)
        out.write(buf,0,n)
    }
    out.toByteArray()
}
class Store(dir:File) {
    private val file=File(dir,"notes.bin")
    private val temp=File(dir,"notes.new")
    fun exists():Boolean {
        // An unreadable path is not a first launch. Never initialize over it.
        if(Files.notExists(file.toPath(),LinkOption.NOFOLLOW_LINKS)) return false
        check(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
        return true
    }
    fun read()=bounded(file.inputStream())
    fun commit(bytes:ByteArray) {
        require(bytes.size in 136..LIMIT)
        try {
            FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }
}
