package pl.silentgallery.test

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files

// Input files are generated locally by media.sh in a new disposable directory.
object Formats {
 private fun pass()="Galeria – próba mediów".toCharArray()
 @JvmStatic fun main(args:Array<String>){
  val root=File(args.single())
  check(root.name.startsWith("sg-media-") && File(root,"fixture").isFile)
  val files=listOf(
   Item(name="plansza.mp4",type="video/mp4",album="Test 🎥"),
   Item(name="cisza.m4a",type="audio/mp4",album="Nagranie"),
   Item(name="Łódź.txt",type="text/plain",album="Dokumenty")
  )
  val original=File(root,"safe")
  val backup=File(root,"backup.sg")
  Vault.create(original,pass()).use{v->
   for(i in files){
    val src=File(root,i.name)
    src.inputStream().use{v.add(i,it,src.length())}
   }
   backup.outputStream().use{v.backup(it)}
  }
  val restored=File(root,"restore")
  backup.inputStream().use{Vault.restore(it,restored,pass())}
  Vault.open(restored,pass()).use{v->
   check(v.list()==files.reversed())
   for(i in v.list()){
    val src=File(root,i.name)
    val dst=File(root,"out-"+i.name)
    val bytes=src.readBytes()
    if(i.type.startsWith("video"))check(bytes.size>2*65536)
    v.channel(i).use{channel->
     check(channel.size()==src.length())
     val offsets=listOf(bytes.size-1,0,bytes.size/2,65520,131070,1,bytes.size-14).filter{it in bytes.indices}
     for(offset in offsets){
      val n=minOf(4096,bytes.size-offset)
      val buf=ByteArray(n+10){-1}
      val slice=ByteBuffer.wrap(buf,5,n)
      channel.position(offset.toLong())
      while(slice.hasRemaining())check(channel.read(slice)>0)
      check(buf.copyOfRange(5,n+5).contentEquals(bytes.copyOfRange(offset,offset+n)))
      check(buf.take(5).all{it.toInt()==-1} && buf.takeLast(5).all{it.toInt()==-1})
     }
     channel.position(src.length())
     check(channel.read(ByteBuffer.allocate(16)) == -1)
    }
    dst.outputStream().use{v.export(i,it)}
    check(Files.mismatch(src.toPath(),dst.toPath()) == -1L)
    println("PASS ${i.type} ${src.length()} bytes, metadata, seek, EOF and exact export after restore")
   }
  }
 }
}
