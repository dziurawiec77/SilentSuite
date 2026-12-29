package pl.silentgallery.test

import java.io.*
import java.nio.file.Files

// Emulator-only Android Runtime smoke test. No access to the installed application's data.
fun main(args:Array<String>){
 val root=Files.createTempDirectory(File(args.single()).toPath(),"sgsmoke").toFile()
 try{
  println("Android API "+android.os.Build.VERSION.SDK_INT+" ART")
  val tmp=File(root,"vault")
  val jpg=File(args[0],"test.jpg").readBytes()
  File(args[0],"alpha4-sample.sg").inputStream().use{
   Vault.restore(it,tmp,"Stara fraza do testu".toCharArray())
  }
  println("PASS alpha4 restore on ART")
  Vault.open(tmp,"Stara fraza do testu".toCharArray()).use{v->
   val entries=v.list()
   check(entries.single{it.type=="note"}.body=="Łódź")
   val photo=entries.single{it.album=="Dom"}
   val data=ByteArrayOutputStream()
   v.export(photo,data);check(jpg.contentEquals(data.toByteArray()))
   val archive=ByteArrayOutputStream();v.backup(archive)
   check(archive.toByteArray().contentEquals(File(args[0],"alpha4-sample.sg").readBytes()))
   println("PASS Android ART note, album, JPEG export, byte-identical backup")
  }
 }finally{root.deleteRecursively()}
}
