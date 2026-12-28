package com.silentsuite.silentnews
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.jsoup.nodes.Element
import java.net.*
import android.net.Network
import java.security.MessageDigest
import java.io.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.*
import javax.net.ssl.HttpsURLConnection

data class Feed(val url:String,val name:String,val cats:String="",val active:Boolean=true,val star:Boolean=false,val last:Long=0,val err:String="",val etag:String="",val mod:String="",val retry:Long=0,val failures:Int=0)
data class Story(val feed:String,val publisher:String,val guid:String,val url:String,val title:String,val body:String,val author:String,val date:Long,val photo:String="",val id:Long=0,val read:Boolean=false,val saved:Boolean=false,val guidOrigin:Int=1)
val categories="Polska|Świat|Sport|IT i AI"
val starters=listOf(
 Feed("https://www.polsatnews.pl/rss/polska.xml","Polsat News • Polska","Polska"),
 Feed("https://www.polsatnews.pl/rss/swiat.xml","Polsat News • Świat","Świat"),
 Feed("https://feeds.bbci.co.uk/sport/rss.xml","BBC Sport • EN","Sport"),
 Feed("https://feeds.bbci.co.uk/news/world/rss.xml","BBC World • EN","Świat"),
 Feed("https://feeds.feedburner.com/niebezpiecznik/","Niebezpiecznik","IT i AI"),
 Feed("https://www.rmf24.pl/fakty/polska/feed","RMF24 • Polska","Polska"),
 Feed("https://www.rmf24.pl/fakty/swiat/feed","RMF24 • Świat","Świat"),
 Feed("https://www.rmf24.pl/sport/feed","RMF24 • Sport","Sport"),
 Feed("https://openai.com/news/rss.xml","OpenAI • EN","IT i AI"))
fun String.parts()=split('|').filter{it.isNotBlank()}
fun String.folded()=java.text.Normalizer.normalize(lowercase(Locale.ROOT).replace('ł','l'),java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"")
fun safe(address:String,base:String=""):String{
 if(address.isBlank()||address.length>4000)return ""
 return runCatching{
  val u=(if(base=="") URI(address.trim())else URI(base).resolve(address.trim())).normalize()
  val h=u.host?.lowercase()?:return ""
  if(u.scheme?.lowercase()!="https"||u.port !in listOf(-1,443)||u.userInfo!=null||h=="localhost"||h.endsWith(".local")||h.contains(':')||h.matches(Regex("[0-9.]+")))return ""
  "https://"+h+u.rawPath.orEmpty().ifEmpty{"/"}+(u.rawQuery?.let{"?"+it}?:"")
 }.getOrDefault("")
}
fun bounded(input:InputStream,max:Int,active:()->Boolean={true}):ByteArray{
 val out=ByteArrayOutputStream();val buf=ByteArray(16384)
 while(true){check(active());val n=input.read(buf);check(active());if(n<0)break;require(n>0&&out.size()+n<=max){"Za duży plik"};out.write(buf,0,n)}
 return out.toByteArray()
}
data class Response(val url:String,val bytes:ByteArray?,val etag:String="",val mod:String="")
class DownloadControl{
 @Volatile private var canceled=false
 @Volatile private var connection:HttpsURLConnection?=null
 fun active()=!canceled&&!Thread.currentThread().isInterrupted
 @Synchronized fun attach(c:HttpsURLConnection){check(!canceled);connection=c}
 @Synchronized fun detach(c:HttpsURLConnection){if(connection===c)connection=null}
 fun cancel(){val c=synchronized(this){canceled=true;connection};c?.disconnect()}
}
fun download(addr:String,f:Feed?=null,limit:Int=3000000,network:Network?=null,control:DownloadControl?=null):Response{
 fun active()=control?.active()!=false
 var current=safe(addr)
 repeat(5){
  check(active())
  require(current.isNotBlank()){"Wymagany publiczny adres HTTPS"}
  val url=URL(current)
  require((network?.getAllByName(url.host)?:InetAddress.getAllByName(url.host)).none{ip->ip.isSiteLocalAddress||ip.isLoopbackAddress||ip.isLinkLocalAddress||ip.isAnyLocalAddress||ip.isMulticastAddress||(ip.address.size==16&&ip.address[0].toInt() and 254==252)||(ip.address.size==4&&ip.address[0].toInt()==100&&ip.address[1].toInt() in 64..127)}){"Adres lokalny pominięto"}
  val c=(network?.openConnection(url)?:url.openConnection()) as HttpsURLConnection
  try{
   control?.attach(c);check(active())
   c.connectTimeout=8000;c.readTimeout=11000;c.instanceFollowRedirects=false;c.useCaches=false
   c.setRequestProperty("User-Agent","SilentNews/1.0 (Android RSS)")
   if(current==f?.url){
    if(f.etag!="")c.setRequestProperty("If-None-Match",f.etag)
    if(f.mod!="")c.setRequestProperty("If-Modified-Since",f.mod)
   }
   when(val code=c.responseCode){
    304->return Response(current,null)
    301,302,303,307,308->current=safe(c.getHeaderField("Location").orEmpty(),current)
    200->return Response(current,c.inputStream.use{bounded(it,limit,::active)},c.getHeaderField("ETag").orEmpty(),c.getHeaderField("Last-Modified").orEmpty())
    else->throw IOException("HTTP $code")
   }
  }finally{control?.detach(c);c.disconnect()}
 }
 error("Za dużo przekierowań")
}
fun parseDate(s:String):Long=runCatching{Instant.parse(s).toEpochMilli()}.getOrElse{
 runCatching{ZonedDateTime.parse(s,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()}.getOrElse{
 runCatching{OffsetDateTime.parse(s).toInstant().toEpochMilli()}.getOrDefault(0)}}
fun clean(s:String):String{
 val doc=Jsoup.parseBodyFragment(s.take(150000))
 doc.select("script,style,iframe,noscript,object,form,svg").remove()
 return doc.body().wholeText().replace(Regex("[ \\t]+")," ").replace(Regex("\\n{3,}"),"\n\n").trim().take(64000)
}
fun Element.tag(vararg tags:String)=children().firstOrNull{e->tags.any{it.equals(e.tagName(),true)}}
fun xml(bytes:ByteArray):org.jsoup.nodes.Document{
 val doc=Jsoup.parse(bytes.inputStream(),null,"",Parser.xmlParser())
 require(doc.documentType()==null){"Niedozwolony DTD"}
 return doc
}
fun parse(bytes:ByteArray,f:Feed):Pair<String,List<Story>>{
 val doc=xml(bytes)
 val root=doc.tag("rss")?.tag("channel")?:doc.tag("feed")?:error("Brak kanału RSS lub Atom")
 val name=clean(root.tag("title")?.text().orEmpty()).take(120).ifBlank{f.name}
 val rows=root.children().asSequence().filter{it.tagName().lowercase() in listOf("item","entry")}.take(120).mapNotNull{e->
  val link=e.children().firstOrNull{it.tagName()=="link"&&it.attr("rel") in listOf("","alternate")}
  val url=safe(link?.let{it.attr("href").ifBlank{it.text()}}.orEmpty(),f.url)
  val title=clean(e.tag("title")?.text().orEmpty()).take(500)
  val body=clean((e.tag("content:encoded","content")?:e.tag("description","summary"))?.wholeText().orEmpty())
  if(title.isEmpty()&&body.isEmpty())return@mapNotNull null
  val rawDate=e.tag("published","pubDate")?.text()?:e.tag("updated","dc:date")?.text().orEmpty()
  val publisherGuid=e.tag("guid","id")?.text().orEmpty().take(1500)
  val guid=publisherGuid.ifBlank{
   val material=listOf(url,title,rawDate,if(rawDate.isBlank())body else "").joinToString("\u0000")
   "fallback:"+MessageDigest.getInstance("SHA-256").digest(material.toByteArray()).joinToString(""){b->"%02x".format(b.toInt() and 255)}
  }
  val author=e.tag("author","dc:creator")?.let{it.tag("name")?.text()?:it.text()}.orEmpty().take(200)
  val pic=e.children().firstOrNull{it.tagName() in listOf("media:thumbnail","media:content","enclosure")&&!it.attr("type").startsWith("audio")&&!it.attr("type").startsWith("video")}
  Story(f.url,f.name,guid,url,title.ifBlank{body.take(90)},body,author,parseDate(rawDate),safe(pic?.attr("url").orEmpty(),f.url),guidOrigin=if(publisherGuid.isBlank())2 else 1)
 }.toList()
 require(rows.isNotEmpty()||root.tag("title")!=null){"Pusty lub uszkodzony kanał"}
 return name to rows
}
fun discover(addr:String):Feed{
 val first=download(addr)
 val data=first.bytes?:error("Brak treści")
 val page=Jsoup.parse(data.inputStream(),null,first.url)
 val actual=if(page.selectFirst("link[rel~=alternate][href]")!=null&&runCatching{xml(data).tag("rss","feed")}.getOrNull()==null){
  val link=page.select("link[rel~=alternate][href]").firstOrNull{it.attr("type").lowercase() in listOf("application/rss+xml","application/atom+xml")}?.absUrl("href")
  download(link?:error("Brak deklaracji kanału"))
 }else first
 val f=Feed(actual.url,URL(actual.url).host)
 return f.copy(name=parse(actual.bytes!!,f).first)
}
data class OpmlBatch(val feeds:List<Feed>,val omitted:Int)
fun opmlBatch(bytes:ByteArray):OpmlBatch{
 val root=xml(bytes).tag("opml")?:error("To nie jest OPML")
 val outlines=root.getElementsByTag("outline").filter{it.hasAttr("xmlUrl")}
 val valid=outlines.mapNotNull{e->
  val url=safe(e.attr("xmlUrl"))
  if(url.isBlank())null else Feed(url,e.attr("title").ifBlank{e.attr("text")}.ifBlank{URI(url).host}.take(120),e.attr("category").ifBlank{e.parent()?.attr("text").orEmpty()}.split(',').map{it.trim().take(40).replace("|","")}.joinToString("|"),
   active=if(e.hasAttr("silentActive"))e.attr("silentActive")=="true" else true,star=e.attr("silentStar")=="true")
 }.distinctBy{it.url}
 val accepted=valid.take(300)
 return OpmlBatch(accepted,outlines.size-accepted.size)
}
fun opml(bytes:ByteArray)=opmlBatch(bytes).feeds
fun privateAddress(url:String)=runCatching{URI(url).rawQuery!=null}.getOrDefault(true)
fun exportOpml(feeds:List<Feed>):String{
 fun esc(v:String)=v.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
 return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><opml version=\"2.0\"><head><title>SilentNews</title></head><body>"+feeds.joinToString(""){"<outline type=\"rss\" text=\"${esc(it.name)}\" xmlUrl=\"${esc(it.url)}\" category=\"${esc(it.cats.replace('|',','))}\" silentActive=\"${it.active}\" silentStar=\"${it.star}\"/>"}+"</body></opml>"
}
fun message(t:Throwable)=when(t){
 is UnknownHostException->"Brak sieci lub niedostępna domena"
 is SocketTimeoutException->"Przekroczono czas"
 is javax.net.ssl.SSLException->"Błąd bezpiecznego połączenia"
 else->t.message?.take(100)?:"Nie udało się odczytać danych"
}
