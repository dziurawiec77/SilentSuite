import org.robolectric.*;
import org.robolectric.annotation.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import android.view.*;
import android.widget.*;
import android.os.*;
import java.util.*;
import com.silentsuite.silentnews.*;
import static com.silentsuite.silentnews.FeedsKt.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35},manifest=Config.NONE)
public class NewsTest{
 Main a;
 TextView find(View v,String name){
 if(v instanceof TextView t && t.getText().toString().contains(name))return t;
 if(v instanceof ViewGroup g)for(int j=0;j<g.getChildCount();j++){TextView t=find(g.getChildAt(j),name);if(t!=null)return t;}
 return null;
 }
 TextView get(String title)throws Exception{
 for(int j=0;j<100;j++){Shadows.shadowOf(Looper.getMainLooper()).idle();TextView t=find(a.getWindow().getDecorView(),title);if(t!=null)return t;Thread.sleep(25);}
 throw new AssertionError(title);
 }
 @Test public void channels()throws Exception{
 var c=Robolectric.buildActivity(Main.class).setup();a=c.get();
 get("Wybierz źródła").performClick();get("Zestaw startowy");get("Niebezpiecznik");
 var db=StoreKt.db(a);var f=getStarters().get(0);
 assertTrue(db.add(f));assertFalse(db.add(f));
 var bytes=("<rss><channel><title>Polska</title><item><guid>101</guid><title>Łódź i Gdańsk</title><link>https://example.org/1</link><description><![CDATA[<b>Próba</b><script>alert(4)</script>]]></description></item></channel></rss>").getBytes();
 var items=parse(bytes,f).getSecond();
 assertEquals("Próba",items.get(0).getBody());
 var res=new Response(f.getUrl(),bytes,"tag","");
 assertEquals(1,db.merge(f,items,res,100L));
 var row=db.list(false,0,"","Polska","lodz",0,"",false,0).get(0);
 assertEquals(0,db.list(false,0,"","","",0,"Gdańsk",false,0).size());
 db.flag(List.of(row.getId()),"read",true);
 assertEquals(0,db.merge(f,items,res,200L));
 assertEquals(0,db.list(false,1,"","","",0,"",false,0).size());
 a.select(0);get("☆ Zapisz").performClick();get("★ Zapisano");
 db.expire(201L);db.clear();a.select(2);
 ((View)get("Łódź i Gdańsk").getParent()).performClick();get("Próba");get("Oryginał");
 a.onBackPressed();get("★ Zapisano");
 a.settings();get("Motyw").performClick();get("Jasny").performClick();get("Ciemny").performClick();get("AMOLED");
 a.select(1);get("Polska");a.select(3);get("Wycisz").performClick();
 assertFalse(db.feeds().get(0).getActive());db.delete(f.getUrl());a.select(2);get("Łódź i Gdańsk");
 c.pause().stop().destroy();
 var other=Robolectric.buildActivity(Main.class).setup();a=other.get();a.select(2);get("Łódź i Gdańsk");other.pause().stop().destroy();
 }
 @Test public void bookmarkIdentityAndExpiry()throws Exception{
  var ctx=RuntimeEnvironment.getApplication();ctx.deleteDatabase("news.db");
  try(var db=new Store(ctx)){
   var f=getStarters().get(0);assertTrue(db.add(f));
   String a="<rss><channel><title>T</title><item><guid>A</guid><title>Article A</title><link>https://example.org/shared</link><description>First</description></item></channel></rss>";
   String b=a.replace("<guid>A","<guid>B").replace("Article A","Article B").replace("First","Second");
   long now=System.currentTimeMillis();var res=new Response(f.getUrl(),a.getBytes(),"","");
   var rowsA=parse(a.getBytes(),f).getSecond();var rowsB=parse(b.getBytes(),f).getSecond();
   assertEquals(1,db.merge(f,rowsA,res,now-10000));
   var origin=db.list(false,0,"","","",0,"",false,0).get(0);
   db.flag(List.of(origin.getId()),"saved",true);db.flag(List.of(origin.getId()),"read",true);
   assertEquals(1,db.merge(f,rowsB,res,now-5000));
   assertEquals("Article A",db.list(true,0,"","","",0,"",false,0).get(0).getTitle());
   assertEquals("Article B",db.list(false,1,"","","",0,"",false,0).get(0).getTitle());
   assertEquals(0,db.merge(f,rowsA,res,now));
   var newest=db.list(false,1,"","","",0,"",false,0).get(0);
   db.flag(List.of(newest.getId()),"read",true);db.expire(now+10000);
   assertEquals(0,db.merge(f,rowsB,res,now+1000));
   assertEquals(1,db.list(true,0,"","","",0,"",false,0).size());
   db.clear();assertEquals(1,db.merge(f,rowsB,res,now+2000));
   // SQL page only returns selected groups; no all-record materialization.
   for(int i=0;i<60;i++){
    String article=a.replace("<guid>A","<guid>X"+i).replace("Article A","Other "+i);
    db.merge(f,parse(article.getBytes(),f).getSecond(),res,now+i);
   }
   var page=db.page(false,0,"","","",0,"",false,true,0,new android.os.CancellationSignal());
   assertEquals(62,page.getCount());assertEquals(25,page.getGroups().size());
   assertEquals(12,db.page(false,0,"","","",0,"",false,true,50,new android.os.CancellationSignal()).getGroups().size());
   assertEquals(51,db.trimUnread(10));assertEquals(1,db.list(true,0,"","","",0,"",false,0).size());
  }
 }
 @Test public void migrateV1AndKeepBookmarks()throws Exception{
  var ctx=RuntimeEnvironment.getApplication();ctx.deleteDatabase("news.db");
  String old="https://niebezpiecznik.pl/feed/";
  try(var legacy=ctx.openOrCreateDatabase("news.db",0,null)){
   legacy.execSQL("CREATE TABLE feeds(url TEXT PRIMARY KEY,name TEXT,cats TEXT,active INTEGER,star INTEGER,last INTEGER,error TEXT,etag TEXT,modif TEXT,retry INTEGER,failures INTEGER)");
   legacy.execSQL("CREATE TABLE stories(id INTEGER PRIMARY KEY AUTOINCREMENT,source TEXT,publisher TEXT,guid TEXT,url TEXT,title TEXT,body TEXT,author TEXT,stamp INTEGER,photo TEXT,read INTEGER DEFAULT 0,saved INTEGER DEFAULT 0,search TEXT)");
   legacy.execSQL("CREATE UNIQUE INDEX identity1 ON stories(source,guid)");
   legacy.execSQL("CREATE INDEX address ON stories(source,url)");legacy.execSQL("CREATE INDEX recent ON stories(stamp)");
   legacy.execSQL("INSERT INTO feeds VALUES(?,?,?,?,?,?,?,?,?,?,?)",new Object[]{old,"Niebezpiecznik","IT i AI",1,1,1,"","abc","",0,0});
   legacy.execSQL("INSERT INTO stories(source,publisher,guid,url,title,body,author,stamp,photo,read,saved,search) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{old,"Niebezpiecznik","legacy-id","https://example.org/a","Saved legacy","text","",100,"",1,1,"saved legacy"});
   legacy.setVersion(1);
  }
  try(var db=new Store(ctx)){
   var f=db.feeds().get(0);
   assertEquals("https://feeds.feedburner.com/niebezpiecznik/",f.getUrl());assertTrue(f.getStar());
   var a=db.list(true,0,"","","",0,"",false,0).get(0);
   assertEquals("Saved legacy",a.getTitle());assertTrue(a.getRead());assertTrue(a.getSaved());
   assertEquals(0,db.trimUnread(0));assertEquals(1,db.list(true,0,"","","",0,"",false,0).size());
   assertEquals(1,db.statistics().getThird().intValue());
  }
 }
 @Test public void opmlPrivateAndLimits(){
  var src=new ArrayList<Feed>();
  for(int i=0;i<301;i++)src.add(new Feed("https://example.org/"+i+"?token=fake","F"+i,"",false,true,0,"","","",0,0));
  var parsed=opmlBatch(exportOpml(src).getBytes());
  assertEquals(300,parsed.getFeeds().size());assertEquals(1,parsed.getOmitted());
  assertFalse(parsed.getFeeds().get(0).getActive());assertTrue(parsed.getFeeds().get(0).getStar());
  assertTrue(privateAddress(parsed.getFeeds().get(0).getUrl()));
 }
 @Test public void opmlRoundTrip(){
 assertEquals(getStarters(),opml(exportOpml(getStarters()).getBytes()));
 assertEquals("",safe("javascript:alert(4)",""));
 assertThrows(Exception.class,()->parse("<html>bad</html>".getBytes(),getStarters().get(0)));
 assertThrows(Exception.class,()->parse("<!DOCTYPE rss><rss/>".getBytes(),getStarters().get(0)));
 }
}
