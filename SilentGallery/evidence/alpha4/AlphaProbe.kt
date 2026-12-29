package pl.silentgallery.test
import java.io.*
import java.nio.file.Files
fun main(){
 val parent=Files.createTempDirectory("sg-alpha4-check").toFile()
 val dir=File(parent,"safe")
 fun pass()="Robocza fraza testowa".toCharArray()
 try{
  Vault.create(dir,pass()).use{v->
   val item=Item(name="test.txt",type="text/plain")
   v.add(item,"pomiar".byteInputStream())
   val media=File(dir,item.id)
   val temp=File(dir,"saved")
   check(media.renameTo(temp));check(media.mkdir());File(media,"placeholder").writeText("test")
   val deleted=runCatching{v.remove(item)}.isSuccess
   println("REMOVE: success=$deleted, entryPresent=${item in v.list()}, pathExists=${media.exists()}")
   media.deleteRecursively();check(temp.renameTo(media))
   val original=File(dir,"key").readBytes()
   File(dir,"key").writeBytes(original.copyOf(75))
   val buf=ByteArrayOutputStream()
   val ok=runCatching{v.backup(buf)}.isSuccess
   println("BACKUP: success=$ok, restore=${runCatching{Vault.restore(buf.toByteArray().inputStream(),File(parent,"restore-test"),pass())}.isSuccess}")
   File(dir,"key").writeBytes(original)
  }
 }finally{parent.deleteRecursively()}
}
