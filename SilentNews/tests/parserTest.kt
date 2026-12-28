package com.silentsuite.silentnews
import java.io.File
fun main(){
 starters.forEachIndexed{i,f->
 val a=parse(File("feeds/"+(i+1)).readBytes(),f)
 check(a.second.isNotEmpty())
 println(f.name+" • "+a.second.size+" • linki "+a.second.count{it.url!=""}+" • tekst "+a.second.count{it.body!=""}+" • daty "+a.second.count{it.date>0})}
 check(opml(exportOpml(starters).toByteArray())==starters)
 check(safe("javascript:alert(4)")=="")
 check(!clean("A<script>alert(4)</script>B").contains("alert"))
 check("Łódź".folded()=="lodz")
 println("OPML, HTML, URL, PL OK")
}
