package pl.silentgallery.test
import java.io.*
import java.nio.ByteBuffer
import java.nio.file.Files
fun main(){
 regression()
 alpha3()
 check(expired(1,60001,60) && !expired(1,60000,60) && !expired(-1,500,0))
 check(direction(-70f,2f,50)==1 && direction(80f,20f,50)==-1 && direction(50f,80f,50)==0)
 val photo=Item(name="a",type="image/jpeg",album="Dom")
 val group=listOf(photo,photo.copy(id="2",album=""),Item(name="n",type="note"))
 check(group.gallery(null).size==2 && group.photos("Dom")==listOf(photo) && group.updated(photo.copy(album="")).photos("").size==2)
 val root=Files.createTempDirectory("sg").toFile()
 val dir=File(root,"vault")
 fun pw()="Słońce i mgła 23".toCharArray()
 fun second()="inna długa fraza".toCharArray()
 val note=Item(name="Sekret",body="Zażółć 🍃",type="note")
 val media=Item(album="Wakacje",name="test.mp4",type="video/mp4")
 val data=ByteArray(1000003){it.toByte()}
 val archive=ByteArrayOutputStream()
 Vault.create(dir,pw()).use{v->v.save(listOf(note));v.add(media,data.inputStream());check(runCatching{v.changePassword(second(),pw())}.isFailure)
 check(runCatching{v.changePassword(pw(),pw())}.isFailure)
 check(runCatching{v.changePassword(pw(),second()){false}}.isFailure)
 v.changePassword(pw(),second())}
 check(runCatching{Vault.open(dir,pw())}.isFailure)
 Vault.open(dir,second()).use{v->
  check(v.list()==listOf(media,note))
  v.channel(media).use{c->c.position(65534);val buf=ByteBuffer.allocate(100);while(buf.hasRemaining())check(c.read(buf)>0);check(buf.array().contentEquals(data.copyOfRange(65534,65634)))}
  v.backup(archive)
 }
 val copy=File(root,"copy")
 val a=archive.toByteArray()
 check(runCatching{Vault.restore(a.copyOf(a.size-1).inputStream(),copy,second())}.isFailure && !copy.exists())
 Vault.restore(a.inputStream(),copy,second())
 Vault.open(copy,second()).use{v->
  val out=ByteArrayOutputStream();v.export(media,out);check(data.contentEquals(out.toByteArray()))
  v.remove(media);check(v.list()==listOf(note))
 }
 a[a.lastIndex]=(a.last().toInt() xor 1).toByte()
 check(runCatching{Vault.restore(a.inputStream(),File(root,"bad"),second())}.isFailure)
 extra(root)
 root.deleteRecursively();println("OK password rotation, notes, seek, backup, truncation, tamper, export, delete")
}
private fun extra(root:File){
 val dir=File(root,"more")
 fun pw()="długie hasło 12345 🚲".toCharArray()
 check(runCatching{Vault.create(dir,"abcd".toCharArray())}.isFailure && !dir.exists())
 val p=pw()
 val token="very private test phrase 19823"
 val note=Item(name="poufne zdjęcie",type="text/plain")
 Vault.create(dir,p).use{v->
  check(p.all{it=='\u0000'})
  check(runCatching{Vault.create(dir,pw())}.isFailure)
  check(runCatching{v.add(note,byteArrayOf().inputStream())}.isFailure && v.list().isEmpty())
  v.add(note,token.byteInputStream())
  check(dir.listFiles()!!.all{val s=it.readText();!s.contains(token)&&!s.contains(note.name)})
  val f=File(dir,note.id)
  val saved=f.readBytes()
  check(runCatching{v.add(note,"other".byteInputStream())}.isFailure)
  check(f.readBytes().contentEquals(saved))
  val other=Item(name="plik",type="image/png")
  v.add(other,token.byteInputStream())
  check(!File(dir,other.id).readBytes().contentEquals(saved))
  f.writeBytes(File(dir,other.id).readBytes())
  check(runCatching{v.export(note,ByteArrayOutputStream())}.isFailure)
  f.writeBytes(saved)
  for(n in listOf(1,65536,65537,5*1024*1024)){
   val i=Item(name="test",type="audio/ogg")
   val sample=ByteArray(n){(it*33).toByte()}
   v.add(i,sample.inputStream())
   val out=ByteArrayOutputStream()
   v.export(i,out);check(sample.contentEquals(out.toByteArray()))
   v.remove(i)
  }
  val idx=File(dir,"index")
  idx.writeBytes(idx.readBytes().dropLast(1).toByteArray())
  check(runCatching{v.list()}.isFailure)
 }
 val key=File(dir,"key")
 key.writeBytes(key.readBytes().copyOf(75))
 check(runCatching{Vault.open(dir,pw())}.isFailure)
 println("OK minimum length, overwrite refusal, empty input, encrypted metadata, substitution, 1..5242880 bytes, damaged index/key")
}

fun alpha3(){
 val a=Item(name="Żaba",album="B",type="image/png",time=5)
 val b=Item(name="Ala",album="A",type="image/jpeg",time=1)
 for(m in orders.indices)check(listOf(a,b).ordered(m).first()==if(m==0||m==3)a else b)
 val data=ByteArray(140000){it.toByte()}
 check(identical(data.inputStream(),data.inputStream()))
 check(!identical(data.inputStream(),data.copyOf().apply{this[70000]++}.inputStream()))
 check(!identical(data.inputStream(),data.copyOf(data.size+1).inputStream()))
 check(!identical(byteArrayOf().inputStream(),byteArrayOf().inputStream()))
 check(!runCatching{identical(data.inputStream(),data.copyOf(9000).inputStream())}.getOrDefault(false))
 println("OK six sort modes, comparison equal, changed, extended, empty and truncated")
}
