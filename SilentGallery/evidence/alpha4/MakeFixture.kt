package pl.silentgallery.test
import java.io.File
fun main(args:Array<String>){
 val dir=File(args[0])
 fun old()="Stara fraza do testu".toCharArray()
 fun fresh()="Nowa fraza do testu".toCharArray()
 val original=File("SilentGallery/robolectric/test.jpg").readBytes()
 val backup=File("old.sg")
 if(args[0]=="old"){
 Vault.create(dir,old()).use{v->
  v.save(listOf(Item(name="Test",type="note",body="Łódź")))
  v.add(Item(name="Foto",type="image/jpeg",album="Dom"),original.inputStream())
  backup.outputStream().use{v.backup(it)}
 }
 }else{
 backup.inputStream().use{Vault.restore(it,dir,old())}
 Vault.open(dir,old()).use{v->v.changePassword(old(),fresh())}
 check(runCatching{Vault.open(dir,old())}.isFailure)
 Vault.open(dir,fresh()).use{v->
  check(v.list().last().body=="Łódź")
  v.image(v.list().first()){check(it.readBytes().contentEquals(original))}
  File("new.sg").outputStream().use{v.backup(it)}
 }
 File("new.sg").inputStream().use{Vault.restore(it,File("again"),fresh())}
 println("PASS alpha3 backup -> alpha4 restore -> password change -> old password rejected -> note + JPEG bytes -> new backup restored")
 }
}
