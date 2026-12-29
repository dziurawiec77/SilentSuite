package pl.silentgallery.test

fun List<Item>.gallery(album:String?)=filter{it.type!="note" && (album==null || it.album==album)}
fun List<Item>.photos(album:String?)=gallery(album).filter{it.type.startsWith("image/")}
fun List<Item>.updated(item:Item)=if(any{it.id==item.id}) map{if(it.id==item.id)item else it} else listOf(item)+this
fun expired(start:Long,now:Long,seconds:Int)=start>=0 && now-start>=seconds*1000L
fun direction(x:Float,y:Float,threshold:Int)=when{
 kotlin.math.abs(x)<threshold || kotlin.math.abs(x)<=kotlin.math.abs(y)*1.3f->0
 x<0->1
 else->-1
}

val orders=listOf("Najnowszy import","Najstarszy import","Nazwa A–Z","Nazwa Z–A","Album","Typ pliku")
fun List<Item>.ordered(mode:Int):List<Item>{
 val c=java.text.Collator.getInstance(java.util.Locale.forLanguageTag("pl")).apply{strength=java.text.Collator.SECONDARY}
 val names=Comparator<Item>{a,b->c.compare(a.name,b.name)}
 return when(mode){
  1->sortedBy{it.time}
  2->sortedWith(names)
  3->sortedWith(names.reversed())
  4->sortedWith(Comparator<Item>{a,b->c.compare(a.album,b.album)}.then(names))
  5->sortedWith(compareBy<Item>{it.type}.then(names))
  else->sortedByDescending{it.time}
 }
}
fun identical(source:java.io.InputStream,copy:java.io.InputStream):Boolean {
 val a=ByteArray(65536);val b=ByteArray(65536)
 var any=false
 while(true){
  val n=source.read(a)
  if(n<0)return any && copy.read()==-1
  if(n==0)return false
  java.io.DataInputStream(copy).readFully(b,0,n)
  for(j in 0 until n)if(a[j]!=b[j])return false
  any=true
 }
}
