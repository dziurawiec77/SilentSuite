package pl.silentgallery.test

import java.io.*
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

// This test exercises the data stream, not a video decoder.
object LargeMedia {
 private const val SIZE=64*1024*1024+123
 private fun sample(pos:Int):Byte=((pos*37) xor (pos ushr 10) xor (pos ushr 18)).toByte()
 private fun pass()="Syntetyczny test galerii".toCharArray()
 @JvmStatic fun main(args:Array<String>){
  val root=Files.createTempDirectory("sg-volume-").toFile()
  try{
   val src=File(root,"test.bin")
   src.outputStream().use{out->
    val buf=ByteArray(65536)
    var pos=0
    while(pos<SIZE){
     val n=minOf(buf.size,SIZE-pos)
     for(k in 0 until n)buf[k]=sample(pos+k)
     out.write(buf,0,n);pos+=n
    }
   }
   val i=Item(name="Długi plik",type="video/mp4",album="Test")
   val notes=List(1000){Item(name="Próba $it",type="note",body="Druga linia 🍂 $it")}
   val expected=MessageDigest.getInstance("SHA-256")
   val backup=File(root,"large.sg")
   Vault.create(File(root,"a"),pass()).use{v->
    v.save(notes)
    DigestInputStream(src.inputStream(),expected).use{v.add(i,it,src.length())}
    v.channel(i).use{c->
     check(c.size()==SIZE.toLong())
     for(pos in listOf(0,1,65450,65536,65537,16777209,SIZE-1,42,SIZE-65538,2000000)){
      val buf=ByteBuffer.allocate(minOf(1031,SIZE-pos))
      c.position(pos.toLong())
      while(buf.hasRemaining())check(c.read(buf)>0)
      for(k in buf.array().indices)check(buf.get(k)==sample(pos+k))
     }
    }
    val broken=object:OutputStream(){
     var remaining=100000
     override fun write(b:Int){if(--remaining<0)throw IOException("simulated full disk")}
     override fun write(b:ByteArray,off:Int,len:Int){remaining-=len;if(remaining<0)throw IOException("simulated full disk")}
    }
    check(runCatching{v.backup(broken)}.exceptionOrNull() is IOException)
    check(v.list().size==1001)
    backup.outputStream().use{v.backup(it)}
   }
   val restored=File(root,"b")
   backup.inputStream().use{Vault.restore(it,restored,pass())}
   Vault.open(restored,pass()).use{v->
    check(v.list()==listOf(i)+notes)
    val output=File(root,"export.bin")
    val actual=MessageDigest.getInstance("SHA-256")
    DigestOutputStream(output.outputStream(),actual).use{v.export(i,it)}
    check(output.length()==SIZE.toLong() && actual.digest().contentEquals(expected.digest()))
   }
   println("PASS JVM maximum heap "+Runtime.getRuntime().maxMemory()+" bytes")
   println("PASS 1000 notes, "+SIZE+" bytes, 10 seek positions, output failure, retry, restore and exact export")
  }finally{root.deleteRecursively()}
 }
}
