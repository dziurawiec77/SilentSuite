package pl.silentgallery.test

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.io.*
import java.nio.file.*
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.*

data class Item(val id:String=UUID.randomUUID().toString(),val name:String,val type:String,
 val album:String="",val body:String="",val star:Boolean=false,val time:Long=System.currentTimeMillis())

private val random=SecureRandom()
private fun bytes(n:Int)=ByteArray(n).also{random.nextBytes(it)}
private fun crypt(key:ByteArray,iv:ByteArray,input:ByteArray,mode:Int):ByteArray {
 val c=Cipher.getInstance("AES/GCM/NoPadding")
 c.init(mode,SecretKeySpec(key,"AES"),GCMParameterSpec(128,iv))
 c.updateAAD("SilentGallery/1".toByteArray())
 return c.doFinal(input)
}
private fun derive(pass:CharArray,salt:ByteArray):ByteArray {
 try {
  val p=Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt(salt)
   .withMemoryAsKB(65536).withIterations(3).withParallelism(1).build()
  return ByteArray(32).also { Argon2BytesGenerator().apply{init(p)}.generateBytes(pass,it) }
 } finally {pass.fill('\u0000')}
}
private fun File.replace(active:()->Boolean={true},write:(OutputStream)->Unit){
 val tmp=File(parentFile,"$name.part")
 try{
  tmp.outputStream().use{write(it)}
  RandomAccessFile(tmp,"rw").use{it.fd.sync()}
  check(active())
  Files.move(tmp.toPath(),toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
 }finally{tmp.delete()}
}
private fun DataInputStream.takeBytes(n:Int)=ByteArray(n).also{readFully(it)}
private fun checkId(id:String){require(id.length==36 && UUID.fromString(id).toString()==id)}

// One worker owns the vault. A UI lock invalidates active() even during a long transfer.
internal fun transfer(src:InputStream,out:OutputStream?,active:()->Boolean,expected:Long?=null):Long{
 val buf=ByteArray(65536)
 var count=0L
 try{
  while(true){
   check(active())
   val n=src.read(buf)
   check(active())
   if(n<0)break
   if(n==0)throw IOException("No progress")
   count+=n
   if(expected!=null && count>expected)throw IOException("Size mismatch")
   out?.write(buf,0,n)
  }
  if(expected!=null && count!=expected)throw EOFException("Size mismatch")
  return count
 }finally{buf.fill(0)}
}
class Vault private constructor(val dir:File,private val key:ByteArray,private var envelope:ByteArray):Closeable{
 private var closed=false
 companion object {
  fun create(dir:File,pass:CharArray,active:()->Boolean={true}):Vault {
   try{
    require(pass.size>=12 && !dir.exists())
    val stage=Files.createTempDirectory(dir.parentFile!!.toPath(),"init-").toFile()
    val v=Vault(stage,bytes(32),byteArrayOf())
    try{
     v.password(pass,active);v.save(emptyList(),active)
     check(active()&&!dir.exists())
     Files.move(stage.toPath(),dir.toPath(),StandardCopyOption.ATOMIC_MOVE)
     return Vault(dir,v.key,v.envelope)
    }catch(t:Throwable){v.close();stage.deleteRecursively();throw t}
   }finally{pass.fill('\u0000')}
  }
  private fun readEnvelope(dir:File):ByteArray{
   val f=File(dir,"key")
   require(f.length()==76L)
   return DataInputStream(f.inputStream()).use{it.takeBytes(76).also{_ -> require(it.read()==-1)}}
  }
  fun open(dir:File,pass:CharArray):Vault{
   try{
    val data=readEnvelope(dir)
    val k=derive(pass,data.copyOfRange(0,16))
    return try{Vault(dir,crypt(k,data.copyOfRange(16,28),data.copyOfRange(28,76),Cipher.DECRYPT_MODE),data)}
    finally{k.fill(0)}
   }finally{pass.fill('\u0000')}
  }
  fun restore(input:InputStream,dir:File,pass:CharArray,active:()->Boolean={true}){
   try{
    require(!dir.exists())
    val stage=Files.createTempDirectory(dir.parentFile!!.toPath(),"restore-").toFile()
    try{
     val d=DataInputStream(input.buffered())
     require(d.readInt()==0x53474731)
     fun unpack(file:File,max:Long){
      var left=d.readLong()
      require(left in 1..max && !file.exists())
      val buf=ByteArray(65536)
      file.outputStream().use{out->
       while(left>0){
        check(active())
        val n=d.read(buf,0,minOf(left,buf.size.toLong()).toInt())
        require(n>0);out.write(buf,0,n);left-=n
       }
       out.fd.sync()
      }
     }
     unpack(File(stage,"key"),76)
     unpack(File(stage,"index"),64L shl 20)
     check(active())
     open(stage,pass).use{v->
      for(i in v.list()) if(i.type!="note"){
       unpack(File(stage,i.id),stage.usableSpace)
       v.verify(i,active)
      }
      require(d.read()==-1)
     }
     check(active()&&!dir.exists())
     Files.move(stage.toPath(),dir.toPath(),StandardCopyOption.ATOMIC_MOVE)
    }finally{stage.deleteRecursively()}
   }finally{pass.fill('\u0000')}
  }
 }
 fun changePassword(old:CharArray,next:CharArray,active:()->Boolean={true}){
  try {
   check(!closed)
   require(next.size>=12 && !old.contentEquals(next))
   open(dir,old).use{verified->require(java.security.MessageDigest.isEqual(key,verified.key))}
   check(active())
   password(next,active)
  }finally{old.fill(0.toChar());next.fill(0.toChar())}
 }
 private fun password(pass:CharArray,active:()->Boolean){
  require(pass.size>=12)
  val salt=bytes(16);val iv=bytes(12);val k=derive(pass,salt)
  try{
   check(active())
   val next=salt+iv+crypt(k,iv,key,Cipher.ENCRYPT_MODE)
   File(dir,"key").replace(active){it.write(next)}
   envelope=next
  }finally{k.fill(0)}
 }
 fun checkStorage(){
  check(!closed && envelope.contentEquals(readEnvelope(dir)))
 }
 private fun stream():AesGcmHkdfStreaming{
  check(!closed)
  return AesGcmHkdfStreaming(key,"HmacSha256",32,65536,0)
 }
 private fun read(id:String):InputStream {
  if(id!="index")checkId(id)
  return stream().newDecryptingStream(File(dir,id).inputStream(),id.toByteArray())
 }
 fun channel(i:Item):java.nio.channels.SeekableByteChannel{
  checkId(i.id)
  return stream().newSeekableDecryptingChannel(File(dir,i.id).inputStream().channel,i.id.toByteArray())
 }
 fun list():List<Item> {
  require(File(dir,"index").length() in 1..(64L shl 20))
  return DataInputStream(read("index").buffered()).use{d->
   val count=d.readInt();require(count in 0..100000)
   val ids=HashSet<String>()
   val items=List(count){
    val id=d.readUTF();checkId(id);require(ids.add(id))
    Item(id,d.readUTF(),d.readUTF(),d.readUTF(),String(d.takeBytes(d.readInt().also{require(it in 0..400000)}),Charsets.UTF_8),d.readBoolean(),d.readLong())
   }
   require(d.read()==-1);items
  }
 }
 fun save(items:List<Item>,active:()->Boolean={true}){
  checkStorage()
  require(items.size<=100000)
  val ids=HashSet<String>()
  File(dir,"index").replace(active){raw->
   DataOutputStream(stream().newEncryptingStream(raw,"index".toByteArray()).buffered()).use{d->
    d.writeInt(items.size)
    for(i in items){
     checkId(i.id);require(ids.add(i.id))
     d.writeUTF(i.id);d.writeUTF(i.name);d.writeUTF(i.type);d.writeUTF(i.album)
     val body=i.body.toByteArray();require(body.size<=400000)
     d.writeInt(body.size);d.write(body);d.writeBoolean(i.star);d.writeLong(i.time)
     require(d.size()<60*1024*1024)
    }
   }
  }
 }
 fun add(i:Item,input:InputStream,expected:Long?=null,active:()->Boolean={true}){
  checkId(i.id);require(i.type!="note")
  val f=File(dir,i.id);require(!f.exists())
  try{
   f.replace(active){out->stream().newEncryptingStream(out,i.id.toByteArray()).use{require(transfer(input,it,active,expected)>0)}}
   verify(i,active);save(listOf(i)+list(),active)
  }catch(t:Throwable){f.delete();throw t}
 }
 private fun verify(i:Item,active:()->Boolean){read(i.id).use{require(transfer(it,null,active)>0)}}
 fun export(i:Item,out:OutputStream,active:()->Boolean={true}){
  // Detect a damaged tail before sending the first plaintext segment to a provider.
  verify(i,active)
  read(i.id).use{transfer(it,out,active)}
 }
 fun image(i:Item,block:(InputStream)->Unit){read(i.id).use(block)}
 fun remove(i:Item){
  val before=list()
  require(i in before)
  val f=File(dir,i.id)
  if(i.type!="note" && !f.isFile)throw IOException("Missing file")
  save(before.filterNot{it.id==i.id})
  if(i.type!="note" && !f.delete()){
   save(before)
   throw IOException("Deletion failed")
  }
 }
 fun backup(out:OutputStream,active:()->Boolean={true}){
  checkStorage()
  val items=list()
  val d=DataOutputStream(out.buffered())
  d.writeInt(0x53474731)
  fun pack(name:String){
   val f=File(dir,name);val size=f.length();require(size>0)
   d.writeLong(size)
   f.inputStream().use{transfer(it,d,active,size)}
  }
  d.writeLong(envelope.size.toLong());d.write(envelope)
  pack("index")
  for(i in items) if(i.type!="note"){verify(i,active);pack(i.id)}
  check(active());d.flush()
 }
 override fun close(){closed=true;key.fill(0);envelope.fill(0)}
}
