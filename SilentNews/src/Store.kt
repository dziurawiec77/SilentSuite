package com.silentsuite.silentnews
import android.app.*
import android.app.job.*
import android.content.*
import android.database.sqlite.*
import android.database.Cursor
import android.net.*
import android.os.CancellationSignal
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

class Store(ctx:Context):SQLiteOpenHelper(ctx,"news.db",null,2){
 override fun onCreate(db:SQLiteDatabase){
  db.execSQL("CREATE TABLE feeds (url TEXT PRIMARY KEY,name TEXT,cats TEXT,active INTEGER,star INTEGER,last INTEGER,error TEXT,etag TEXT,modif TEXT,retry INTEGER,failures INTEGER)")
  db.execSQL("CREATE TABLE stories (id INTEGER PRIMARY KEY AUTOINCREMENT,source TEXT,publisher TEXT,guid TEXT,url TEXT,title TEXT,body TEXT,author TEXT,stamp INTEGER,photo TEXT,read INTEGER DEFAULT 0,saved INTEGER DEFAULT 0,search TEXT,guidOrigin INTEGER NOT NULL DEFAULT 0)")
  db.execSQL("CREATE UNIQUE INDEX identity1 ON stories(source,guid,guidOrigin)")
  db.execSQL("CREATE INDEX address ON stories(source,url)")
  db.execSQL("CREATE INDEX recent ON stories(stamp)")
  createSeen(db)
 }
 private fun createSeen(db:SQLiteDatabase){
  db.execSQL("CREATE TABLE IF NOT EXISTS seen(source TEXT NOT NULL,guid TEXT NOT NULL,origin INTEGER NOT NULL,until INTEGER NOT NULL,PRIMARY KEY(source,guid,origin))")
  db.execSQL("CREATE INDEX IF NOT EXISTS seen_expiry ON seen(until)")
 }
 override fun onUpgrade(db:SQLiteDatabase,o:Int,n:Int){
  if(o<2){
   db.execSQL("ALTER TABLE stories ADD COLUMN guidOrigin INTEGER NOT NULL DEFAULT 0")
   db.execSQL("DROP INDEX identity1")
   db.execSQL("CREATE UNIQUE INDEX identity1 ON stories(source,guid,guidOrigin)")
   createSeen(db)
   val old="https://niebezpiecznik.pl/feed/";val next="https://feeds.feedburner.com/niebezpiecznik/"
   db.execSQL("UPDATE OR IGNORE feeds SET url=?,etag='',modif='',retry=0,error='' WHERE url=?",arrayOf(next,old))
   db.execSQL("UPDATE OR IGNORE stories SET source=? WHERE source=?",arrayOf(next,old))
   // Preserve saved records if the user already subscribed to both addresses.
   db.execSQL("DELETE FROM feeds WHERE url=? AND EXISTS(SELECT 1 FROM feeds WHERE url=?)",arrayOf(old,next))
  }
 }
 fun tx(f:()->Unit){val db=writableDatabase;db.beginTransaction();try{f();db.setTransactionSuccessful()}finally{db.endTransaction()}}
 fun feeds():List<Feed>{
  val list=mutableListOf<Feed>()
  readableDatabase.rawQuery("SELECT * FROM feeds ORDER BY name",null).use{c->while(c.moveToNext())list.add(Feed(c.getString(0),c.getString(1),c.getString(2),c.getInt(3)==1,c.getInt(4)==1,c.getLong(5),c.getString(6),c.getString(7),c.getString(8),c.getLong(9),c.getInt(10)))}
  return list
 }
 fun add(f:Feed)=writableDatabase.insertWithOnConflict("feeds",null,ContentValues().apply{
  put("url",f.url);put("name",f.name);put("cats",f.cats);put("active",f.active);put("star",f.star);put("last",f.last);put("error",f.err);put("etag",f.etag);put("modif",f.mod);put("retry",f.retry);put("failures",f.failures)
 },SQLiteDatabase.CONFLICT_IGNORE)!=-1L
 fun edit(f:Feed){writableDatabase.execSQL("UPDATE feeds SET name=?,cats=?,active=?,star=? WHERE url=?",arrayOf<Any>(f.name,f.cats,if(f.active)1 else 0,if(f.star)1 else 0,f.url))}
 fun delete(url:String)=tx{
  writableDatabase.delete("feeds","url=?",arrayOf(url))
  writableDatabase.delete("stories","source=? AND saved=0",arrayOf(url))
  writableDatabase.delete("seen","source=?",arrayOf(url))
 }
 fun merge(f:Feed,rows:List<Story>,result:Response,now:Long):Int{
  val db=writableDatabase;var n=0
  tx{
   if(feeds().none{it.url==f.url&&it.active})return@tx
   rows.forEachIndexed{i,a->
    val existing=db.rawQuery("SELECT id,stamp FROM stories WHERE source=? AND guid=? AND (guidOrigin=? OR (guidOrigin=0 AND (guid<>url OR title=?))) ORDER BY guidOrigin DESC LIMIT 1",arrayOf(f.url,a.guid,a.guidOrigin.toString(),a.title)).use{if(it.moveToFirst())it.getLong(0) to it.getLong(1) else null}
     ?: if(a.guidOrigin==2 && a.url.isNotBlank())db.rawQuery("SELECT id,stamp FROM stories WHERE source=? AND guidOrigin=0 AND guid=url AND url=? AND title=? AND (stamp=? OR ?=0) LIMIT 1",arrayOf(f.url,a.url,a.title,a.date.toString(),a.date.toString())).use{if(it.moveToFirst())it.getLong(0) to it.getLong(1) else null} else null
    if(existing==null && db.rawQuery("SELECT 1 FROM seen WHERE source=? AND guid=? AND (origin=? OR origin=0) AND until>?",arrayOf(f.url,a.guid,a.guidOrigin.toString(),now.toString())).use{it.moveToFirst()})return@forEachIndexed
    val data=ContentValues().apply{
     put("source",f.url);put("guid",a.guid);put("guidOrigin",a.guidOrigin);put("url",a.url);put("publisher",a.publisher)
     put("title",a.title);put("body",a.body);put("author",a.author);put("photo",a.photo)
     put("stamp",if(a.date>0)a.date else existing?.second?:now-i);put("search",(a.title+" "+a.body).folded())
    }
    if(existing==null){db.insertOrThrow("stories",null,data);n++}else db.update("stories",data,"id=?",arrayOf(existing.first.toString()))
   }
   db.execSQL("UPDATE feeds SET last=?,error='',etag=?,modif=?,failures=0,retry=0 WHERE url=?",arrayOf<Any>(now,if(result.bytes==null)f.etag else result.etag,if(result.bytes==null)f.mod else result.mod,f.url))
  }
  return n
 }
 fun fail(f:Feed,err:String){writableDatabase.execSQL("UPDATE feeds SET failures=failures+1,retry=?,error=? WHERE url=?",arrayOf<Any>(System.currentTimeMillis()+900000L*(1L shl f.failures.coerceIn(0,6)),err,f.url))}
 fun flag(ids:List<Long>,key:String,on:Boolean){
  require(key=="saved"||key=="read")
  tx{ids.chunked(400).forEach{writableDatabase.execSQL("UPDATE stories SET "+key+"="+(if(on)1 else 0)+" WHERE id IN ("+it.joinToString(",")+")")}}
 }
 fun expire(cutoff:Long)=tx{
  val db=writableDatabase;val now=System.currentTimeMillis()
  db.execSQL("INSERT OR REPLACE INTO seen(source,guid,origin,until) SELECT source,guid,guidOrigin,? FROM stories WHERE saved=0 AND read=1 AND stamp<?",arrayOf<Any>(now+90L*86400000,cutoff))
  db.delete("stories","saved=0 AND read=1 AND stamp<?",arrayOf(cutoff.toString()))
  db.delete("seen","until<=?",arrayOf(now.toString()))
  db.execSQL("DELETE FROM seen WHERE rowid IN (SELECT rowid FROM seen ORDER BY until DESC,rowid DESC LIMIT -1 OFFSET 50000)")
 }
 fun statistics():Triple<Int,Int,Int>{
  return readableDatabase.rawQuery("SELECT count(*),coalesce(sum(CASE WHEN read=0 AND saved=0 THEN 1 ELSE 0 END),0),coalesce(sum(saved),0) FROM stories",null).use{it.moveToFirst();Triple(it.getInt(0),it.getInt(1),it.getInt(2))}
 }
 fun trimUnread(keep:Int):Int{
  require(keep in 0..50000)
  val db=writableDatabase;var removed=0
  tx{
   val selection="saved=0 AND read=0 AND id IN (SELECT id FROM stories WHERE saved=0 AND read=0 ORDER BY stamp DESC,id DESC LIMIT -1 OFFSET $keep)"
   val now=System.currentTimeMillis()
   db.execSQL("INSERT OR REPLACE INTO seen(source,guid,origin,until) SELECT source,guid,guidOrigin,? FROM stories WHERE $selection",arrayOf(now+90L*86400000))
   removed=db.delete("stories",selection,null)
   db.execSQL("DELETE FROM seen WHERE rowid IN (SELECT rowid FROM seen ORDER BY until DESC,rowid DESC LIMIT -1 OFFSET 50000)")
  }
  return removed
 }
 fun clear()=tx{writableDatabase.delete("seen",null,null);writableDatabase.delete("stories","saved=0",null);writableDatabase.execSQL("UPDATE feeds SET etag='',modif='',retry=0")}
 data class Page(val groups:List<List<Story>>,val count:Int)
 private fun filter(saved:Boolean,mode:Int,src:String,cat:String,q:String,min:Long,mute:String,id:Long):Pair<String,Array<String>>{
  val terms=mutableListOf<String>();val args=mutableListOf<String>()
  fun where(t:String,v:String){terms.add(t);args.add(v)}
  if(id>0)where("s.id=?",id.toString()) else{
   terms.add(if(saved)"s.saved=1" else "f.active=1")
   if(mode==1)terms.add("s.read=0")
   if(mode==2)terms.add("s.saved=1")
   if(src!="")where("s.source=?",src)
   if(cat!="")where("instr('|'||f.cats||'|',?)>0","|"+cat+"|")
   if(q!="")where("instr(s.search,?)>0",q.folded())
   if(min>0)where("s.stamp>=?",min.toString())
   if(!saved)mute.split(',').filter{it.isNotBlank()}.take(30).forEach{where("instr(s.search,?)=0",it.trim().folded())}
  }
  return terms.joinToString(" AND ") to args.toTypedArray()
 }
 private fun rows(c:Cursor):List<Story>{
  val rows=ArrayList<Story>()
  while(c.moveToNext())rows.add(Story(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getLong(7),c.getString(8),c.getLong(9),c.getInt(10)==1,c.getInt(11)==1,c.getInt(12)))
  return rows
 }
 private fun fields(body:String)="s.source,coalesce(f.name,s.publisher),s.guid,s.url,s.title,$body,s.author,s.stamp,s.photo,s.id,s.read,s.saved,s.guidOrigin"
 fun list(saved:Boolean=false,mode:Int=0,src:String="",cat:String="",q:String="",min:Long=0,mute:String="",reverse:Boolean=false,id:Long=0):List<Story>{
  val (where,args)=filter(saved,mode,src,cat,q,min,mute,id)
  val body=if(id>0)"s.body" else "substr(s.body,1,180)"
  val sql="SELECT "+fields(body)+" FROM stories s LEFT JOIN feeds f ON s.source=f.url WHERE "+where+" ORDER BY s.stamp "+if(reverse)"ASC" else "DESC"
  return readableDatabase.rawQuery(sql,args).use{rows(it)}
 }
 fun page(saved:Boolean,mode:Int,src:String,cat:String,q:String,min:Long,mute:String,reverse:Boolean,grouped:Boolean,offset:Int,signal:CancellationSignal):Page{
  val (where,args)=filter(saved,mode,src,cat,q,min,mute,0)
  // Group only matching URL AND title; saved articles remain individually addressable.
  val key=if(grouped&&!saved)"CASE WHEN s.url<>'' THEN 'u:'||length(s.url)||':'||s.url||lower(s.title) ELSE 'i:'||s.id END" else "'i:'||s.id"
  val from=" FROM stories s LEFT JOIN feeds f ON s.source=f.url WHERE "+where
  val db=readableDatabase
  val count=db.rawQuery("SELECT count(*) FROM (SELECT $key AS k"+from+" GROUP BY k)",args,signal).use{it.moveToFirst();it.getInt(0)}
  val direction=if(reverse)"ASC" else "DESC"
  val aggregate=if(reverse)"MIN" else "MAX"
  val keys=db.rawQuery("SELECT $key AS k"+from+" GROUP BY k ORDER BY $aggregate(s.stamp) $direction,k LIMIT 25 OFFSET ?",args+offset.toString(),signal).use{c->buildList{while(c.moveToNext())add(c.getString(0))}}
  val groups=keys.map{k->
   db.rawQuery("SELECT "+fields("substr(s.body,1,180)")+from+" AND ($key)=? ORDER BY s.stamp $direction,s.id LIMIT 100",args+k,signal).use{rows(it)}
  }.filter{it.isNotEmpty()}
  return Page(groups,count)
 }

}
private var instance:Store?=null
@Synchronized fun Context.db()=instance?:Store(applicationContext).also{instance=it}
val syncing=AtomicBoolean()
fun Context.sync(manual:Boolean=true,network:Network?=null,control:DownloadControl?=null,stop:()->Boolean={false}):String{
 if(!manual&&network==null)return "Brak przydzielonej sieci"
 if(!syncing.compareAndSet(false,true))return "Trwa już odświeżanie"
 try{
  val prefs=getSharedPreferences("prefs",0);val store=db();var news=0;var errors=0
  for(f in store.feeds().filter{it.active&&(manual||it.retry<=System.currentTimeMillis())}){
   if(stop()||Thread.currentThread().isInterrupted)break
   try{
    val response=download(f.url,f,network=network,control=control);if(stop()||control?.active()==false)break;val rows=response.bytes?.let{parse(it,f).second}?:emptyList()
    if(stop()||control?.active()==false)break
    val n=store.merge(f,rows,response,System.currentTimeMillis());news+=n
    if(!manual&&n>0&&f.star&&prefs.getBoolean("notify",false))runCatching{
     val manager=getSystemService(NotificationManager::class.java)
     if(manager.areNotificationsEnabled()){
      val pi=PendingIntent.getActivity(this,0,Intent(this,Main::class.java),PendingIntent.FLAG_IMMUTABLE)
      manager.notify(f.url.hashCode(),Notification.Builder(this,"feeds").setContentTitle("SilentNews").setContentText("Nowe artykuły w ulubionych").setVisibility(Notification.VISIBILITY_PRIVATE).setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true).setContentIntent(pi).build())
     }
    }
   }catch(t:Exception){if(stop()||control?.active()==false)break;store.fail(f,message(t));errors++}
  }
  store.expire(System.currentTimeMillis()-prefs.getString("days","30")!!.toLong()*86400000L)
  return "Nowe artykuły: $news • błędy: $errors"
 }finally{syncing.set(false)}
}
class Refresh:JobService(){
 @Volatile var task:Thread?=null
 @Volatile private var control:DownloadControl?=null
 override fun onStartJob(p:JobParameters):Boolean{
  val network=p.network?:return false
  val wifi=getSharedPreferences("prefs",0).getString("wifi","Nie")=="Tak"
  if(wifi && getSystemService(ConnectivityManager::class.java).getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)!=true)return false
  val token=DownloadControl();control=token
  task=Thread{
   var retry=false
   try{sync(false,network,token){task!=Thread.currentThread()}}catch(e:Exception){retry=true}finally{if(task==Thread.currentThread())jobFinished(p,retry)}
  }
  task!!.start()
  return true
 }
 override fun onStopJob(p:JobParameters):Boolean{val old=control;control=null;task?.interrupt();task=null;Thread{old?.cancel()}.start();return true}
}
