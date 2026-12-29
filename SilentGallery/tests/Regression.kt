package pl.silentgallery.test
import java.io.*
import java.nio.file.Files

// This fixture contains only synthetic data and was written by unmodified alpha4.
fun regression(){
 val root=Files.createTempDirectory("sg-regression-").toFile()
 fun old()="Stara fraza do testu".toCharArray()
 fun fresh()="Nowa fraza do testu".toCharArray()
 fun mustFail(block:()->Unit){check(runCatching{block()}.isFailure)}
 try{
  val dir=File(root,"safe")
  val original=File("robolectric/test.jpg").readBytes()
  val sample=File("tests/alpha4-sample.sg").readBytes()
  mustFail{Vault.restore(sample.inputStream(),dir,fresh())}
  mustFail{Vault.restore((sample+byteArrayOf(1)).inputStream(),dir,old())}
  mustFail{Vault.restore(sample.inputStream(),dir,old()){false}}
  check(root.listFiles()!!.isEmpty())
  Vault.restore(sample.inputStream(),dir,old())
  mustFail{Vault.restore(sample.inputStream(),dir,old())}
  Vault.open(dir,old()).use{it.changePassword(old(),fresh())}
  mustFail{Vault.open(dir,old())}
  val archive=ByteArrayOutputStream()
  val v=Vault.open(dir,fresh())
  v.use{
   val entries=v.list()
   val picture=entries.single{it.name=="Foto"&&it.album=="Dom"}
   check(entries.single{it.type=="note"}.body=="Łódź")
   v.image(picture){check(it.readBytes().contentEquals(original))}
   v.backup(archive)
   println("PASS migration from alpha4 source fixture, password rotation, note + album + JPEG")
   val media=File(dir,picture.id)
   val tmp=File(root,"parked")
   check(media.renameTo(tmp));check(media.mkdir())
   File(media,"placeholder").writeText("test")
   mustFail{v.remove(picture)}
   check(v.list()==entries)
   media.deleteRecursively();check(tmp.renameTo(media))
   val slot=File(dir,"key")
   val wrapped=slot.readBytes()
   for(damaged in listOf(wrapped.copyOf(75),wrapped.copyOf().apply{this[lastIndex]++})){
    slot.writeBytes(damaged)
    val out=ByteArrayOutputStream()
    mustFail{v.backup(out)}
    check(out.size()==0)
    mustFail{v.remove(picture)}
    check(media.isFile && v.list()==entries)
   }
   slot.writeBytes(wrapped)
   println("PASS failed removal retains entry, shortened or changed key stops backup and deletion")
   mustFail{v.save(entries+picture)}
   check(v.list()==entries)
   val file=Item(name="bytes.txt",type="text/plain")
   val data=ByteArray(512*1024+1){(it*19).toByte()}
   mustFail{v.add(file,data.inputStream(),data.size+1L)}
   mustFail{v.add(file,data.inputStream(),data.size-1L)}
   var steps=0
   mustFail{v.add(file,data.inputStream(),data.size.toLong()){++steps<5}}
   check(!File(dir,file.id).exists() && v.list()==entries)
   v.add(file,data.inputStream(),data.size.toLong())
   var valid=true
   val sink=object:ByteArrayOutputStream(){
    override fun write(b:ByteArray,off:Int,len:Int){super.write(b,off,len);valid=false}
   }
   mustFail{v.export(file,sink){valid}}
   check(sink.size() in 1..65536)
   val large=File(dir,file.id)
   RandomAccessFile(large,"rw").use{it.setLength(it.length()-1)}
   val plain=ByteArrayOutputStream()
   mustFail{v.export(file,plain)}
   check(plain.size()==0)
   mustFail{v.backup(ByteArrayOutputStream())}
   v.remove(file)
   check(v.list()==entries && dir.list()!!.none{it.endsWith(".part")})
   println("PASS duplicate ID, short/long import, interrupted import and export, damaged tail before plaintext")
  }
  mustFail{v.list()}
  val next=File(root,"next")
  Vault.restore(archive.toByteArray().inputStream(),next,fresh())
  Vault.open(next,fresh()).use{copy->
   check(copy.list().single{it.type=="note"}.body=="Łódź")
   copy.image(copy.list().single{it.type=="image/jpeg"}){check(it.readBytes().contentEquals(original))}
  }
  Vault.restore(sample.inputStream(),File(root,"oldcopy"),old())
  val secret=old()
  mustFail{Vault.create(dir,secret)}
  check(secret.all{it=='\u0000'})
  val interrupted=File(root,"interrupted")
  mustFail{Vault.create(interrupted,old()){false}}
  check(!interrupted.exists() && root.list()!!.none{it.startsWith("init-") || it.startsWith("restore-")})
  println("PASS restored beta backup byte-for-byte JPEG, old backup still opens, no staged data on cancellation")
 }finally{root.deleteRecursively()}
}
