package com.silentsuite.silentnews
import android.app.*
import android.app.job.*
import android.content.*
import android.graphics.*
import android.net.*
import android.os.*
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.abs

class Main:Base(){
 override val tabs=listOf("Aktualności","Kategorie","Zapisane","Źródła")
 private val store by lazy{db()}
 private val choices get()=pref("cats",categories).parts()
 private var mode=0;private var days=0;private var cat="";private var src="";private var query=""
 private var filters=false;private var offset=0;private var undo=listOf<Long>()
 private val pics=Executors.newFixedThreadPool(2)
 private val lists=Executors.newSingleThreadExecutor()
 private var listTask:java.util.concurrent.Future<*>?=null
 private var listSignal:CancellationSignal?=null
 private var opmlOutput:List<Feed>?=null
 private var pickerCode=0
 @Volatile private var generation=0
 private var inList=false
 private var pull=0f
 private var loading=false
 private var lastList=0L
 private var status:TextView?=null
 private val notifications by lazy{getSystemService(NotificationManager::class.java)}
 override fun onCreate(b:Bundle?){
  super.onCreate(b)
  notifications.createNotificationChannel(NotificationChannel("feeds","Ulubione źródła",NotificationManager.IMPORTANCE_LOW))
  if(b!=null){tab=b.getInt("tab");query=""}
  select(tab)
 }
 override fun onSaveInstanceState(out:Bundle){out.putInt("tab",tab)}
 override fun onResume(){
  super.onResume()
  if(inList&&store.feeds().any{it.last>lastList})listing(scroll.scrollY)
 }
 override fun onDestroy(){generation++;listSignal?.cancel();listTask?.cancel(true);lists.shutdownNow();pics.shutdownNow();opmlOutput=null;super.onDestroy()}
 private fun start(title:String,up:(()->Unit)?=null){
  listSignal?.cancel();listTask?.cancel(true);generation++;inList=false;status=null;page(title,up)
 }
 override fun select(i:Int){
  if(tab!=i)reset()
  tab=i
  when(tab){1->categoriesPage();3->sources();else->listing()}
 }
 private fun reset(){cat="";src="";query="";mode=0;days=0;offset=0;filters=false}
 private fun syncNow(){
  if(loading||syncing.get()){say("Odświeżanie w toku");return}
  if(store.feeds().none{it.active}){select(3);say("Wybierz kanał do pobierania");return}
  loading=true;status?.text="Pobieranie wiadomości…"
  worker.execute{
   val result=runCatching{applicationContext.sync()}.getOrElse{message(it)}
   runOnUiThread{if(!isDestroyed){loading=false;say(result);if(back==null)select(tab)}}
  }
 }
 private fun listing(y:Int=0){
  lastList=System.currentTimeMillis()
  start(if(tab==0)"SilentNews" else "Zapisane");inList=true
  val p=panel()
  row(p,"↻  Odśwież" to {syncNow()},(if(filters)"Ukryj filtry" else "Szukaj i filtruj") to {filters=!filters;listing()})
  val feeds=store.feeds()
  if(filters){
   val input=field("Tytuł lub treść",query,p)
   fun search(){query=input.text.toString().trim();offset=0;listing()}
   input.setOnEditorActionListener{_,_,_->search();true}
   row(p,"Szukaj" to {search()},"Wyczyść" to {reset();listing()})
   fun reload(){query=input.text.toString();offset=0;listing()}
   val types=listOf("Wszystkie","Nieprzeczytane","Zapisane")
   if(tab==0)strip(p,types,setOf(types[mode])){mode=types.indexOf(it);reload()}
   val ages=listOf("Dowolna data","24 godz.","7 dni","30 dni")
   val nums=listOf(0,1,7,30)
   strip(p,ages,setOf(ages[nums.indexOf(days)])){days=nums[ages.indexOf(it)];reload()}
   strip(p,choices,setOf(cat)){cat=if(cat==it)"" else it;reload()}
   val titles=feeds.mapIndexed{i,f->"${i+1} • ${f.name}"}
   if(titles.isNotEmpty())strip(p,titles,setOf(titles.getOrNull(feeds.indexOfFirst{it.url==src})?:"")){val address=feeds[titles.indexOf(it)].url;src=if(src==address)"" else address;reload()}
  }
  status=hint(if(loading)"Pobieranie wiadomości…" else "Odczyt listy…",p)
  if(undo.isNotEmpty())button("Cofnij oznaczenie • "+undo.size,p){store.flag(undo,"read",false);undo=emptyList();listing()}
  if(tab==0&&feeds.isEmpty()){
   status?.text="TWOJA PRASA";val box=panel();text("Co chcesz czytać?",23,ink,box)
   hint("Wybierz kanały startowe lub dodaj własny RSS albo Atom. Po pobraniu tekst będzie dostępny offline.",box)
   button("Wybierz źródła",box,true){select(3)};return
  }
  val seen=screen
  val saved=tab==2;val m=mode;val c=cat;val s=src;val q=query;val min=if(days==0)0L else System.currentTimeMillis()-days*86400000L
  val signal=CancellationSignal();listSignal=signal
  val at=offset
  val mute=pref("mute");val reverse=pref("sort")=="Najstarsze";val grouped=pref("group","Tak")=="Tak"
  listTask=lists.submit{
   val result=runCatching{store.page(saved,m,s,c,q,min,mute,reverse,grouped,at,signal)}
   runOnUiThread{
    if(isDestroyed||seen!=screen)return@runOnUiThread
    val resultPage=result.getOrElse{status?.text=message(it);return@runOnUiThread}
    val groups=resultPage.groups;val total=resultPage.count
    if(offset>=total&&offset>0){offset=0;listing();return@runOnUiThread}
    val active=listOf(c,feeds.firstOrNull{it.url==s}?.name.orEmpty(),q,if(days>0)"$days d" else "",if(m>0)"Filtr" else "").filter{it.isNotBlank()}.joinToString(" • ")
    status?.text=(if(loading)"Pobieranie…  " else "")+"Tematy • "+total+if(active!="")"   /   "+active else ""
    if(groups.isEmpty())hint(if(saved)"Dodaj zakładki gwiazdką lub zmień filtry." else "Brak wpisów. Odśwież listę lub sprawdź filtry i stan źródeł.",panel())
    val chunk=groups
    val unread=chunk.flatten().filterNot{it.read}.map{it.id}
    if(unread.isNotEmpty())button("Oznacz stronę jako przeczytaną • "+unread.size){store.flag(unread,"read",true);undo=unread;listing()}
    fun pages(){if(total>25){
     hint("Strona "+(offset/25+1)+" z "+((total+24)/25))
     row(body,"‹  Poprzednia" to {if(offset>0){offset-=25;listing()}},"Następna  ›" to {if(offset+25<total){offset+=25;listing()}})
    }}
    pages()
    chunk.forEach{group->
     storyCard(group.first())
     if(group.size>1)button("Inne publikacje • "+(group.size-1)){
      val pos=scroll.scrollY;start("Ten sam temat",{listing(pos)})
      group.forEach{storyCard(it,pos)}
      if(group.size>=100)hint("Do 100 wpisów w grupie. Wyłącz grupowanie, aby zobaczyć wszystkie.")
     }
    }
    pages()
    if(y>0)scroll.post{if(screen==seen)scroll.scrollTo(0,y)}
   }
  }
 }
 private fun toggle(a:Story,save:Boolean){
  val pos=scroll.scrollY
  store.flag(listOf(a.id),if(save)"saved" else "read",if(save)!a.saved else !a.read)
  if(!save)undo=emptyList()
  listing(pos)
 }
 private fun storyCard(a:Story,origin:Int?=null){
  val box=panel()
  text(a.publisher+"  •  "+time(a.date),13,accent,box,true)
  val big=pref("style","Karty")=="Karty"
  if(big&&a.photo!=""&&pref("images")=="Tak")image(a.photo,box)
  val title=text(a.title,pref("font","18").toInt(),if(a.read)muted else ink,box,!a.read)
  if(a.read)title.typeface=Typeface.DEFAULT
  if(big&&a.body.isNotBlank())hint(a.body.trim()+(if(a.body.length>=180)"…" else ""),box)
  row(box,(if(a.saved)"★ Zapisano" else "☆ Zapisz") to {toggle(a,true)},(if(a.read)"✓ Przeczytano" else "Oznacz jako przeczytane") to {toggle(a,false)})
  box.setOnClickListener{article(a.id,origin?:scroll.scrollY)}
  var x=0f;var y=0f
  box.setOnTouchListener{_,e->
   if(e.actionMasked==0){x=e.x;y=e.y}
   if(e.actionMasked==1&&abs(e.x-x)>dp(76)&&abs(e.y-y)<dp(45)&&pref("gesture")!="Wyłączony"){toggle(a,pref("gesture","Zapisz")=="Zapisz");true}else false
  }
 }
 override fun dispatchTouchEvent(e:MotionEvent):Boolean{
  if(inList&&e.actionMasked==0)pull=if(scroll.scrollY==0)e.y else -1f
  if(inList&&e.actionMasked==1&&pull>=0&&e.y-pull>dp(115)&&scroll.scrollY==0){pull=-1f;syncNow()}
  return super.dispatchTouchEvent(e)
 }
 private fun image(url:String,p:LinearLayout){
  val v=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;visibility=View.GONE}
  add(v,p,8,164);val id=generation
  pics.execute{
   if(id!=generation)return@execute
   runCatching{
    val bytes=download(url,limit=1500000).bytes!!
    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
    require(opts.outWidth in 1..16000&&opts.outHeight in 1..16000)
    opts.inJustDecodeBounds=false;opts.inSampleSize=1
    while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>780)opts.inSampleSize*=2
    val bmp=BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)?:return@execute
    runOnUiThread{if(id==generation){v.visibility=View.VISIBLE;v.setImageBitmap(bmp)}else bmp.recycle()}
   }
  }
 }
 private fun article(id:Long,pos:Int){
  val a=store.list(id=id).firstOrNull()?:return
  store.flag(listOf(id),"read",true)
  start("Czytnik",{listing(pos)})
  val p=panel()
  pad(p,pref("margin","14").toInt())
  text(a.publisher+"  •  "+time(a.date,"dd.MM.yyyy HH:mm"),14,accent,p,true)
  text(a.title,23,ink,p)
  if(a.author!="")hint(a.author,p)
  button(if(a.saved)"★ Usuń zakładkę" else "☆ Zapisz na później",p,true){store.flag(listOf(id),"saved",!a.saved);article(id,pos)}
  if(safe(a.url)!="")row(p,"Oryginał" to {runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(a.url)))}.onFailure{say("Brak przeglądarki")}},"Udostępnij" to {share(a.url)})
  hint("Treść z kanału może być skrócona. Pełny artykuł udostępnia wydawca.",p)
  text(a.body.ifBlank{"Kanał zawiera tylko tytuł."},pref("font","18").toInt(),ink,p).apply{setTextIsSelectable(true);typeface=Typeface.DEFAULT;setLineSpacing(0f,1.28f)}
 }
 private fun categoriesPage(){
  start("Kategorie")
  button("＋  Nowa kategoria",body,true){category("")}
  val feeds=store.feeds()
  choices.forEachIndexed{i,c->
   val p=panel();text(c+"  ›",20,ink,p);hint("Źródła • "+feeds.count{c in it.cats.parts()},p)
   p.setOnClickListener{reset();tab=0;cat=c;listing()}
   fun move(j:Int){if(j in choices.indices){set("cats",choices.toMutableList().apply{add(j,removeAt(i))}.joinToString("|"));categoriesPage()}}
   row(p,"Edytuj" to {category(c)},"↑ Wyżej" to {move(i-1)},"↓ Niżej" to {move(i+1)})
  }
 }
 private fun category(old:String){
  start("Kategoria",{categoriesPage()})
  val input=field("Nazwa",old,panel())
  button("Zapisz",body,true){
   val n=input.text.toString().trim()
   if(n.length !in 1..40||n in choices||n.contains('|')||n.contains(',')){say("Podaj nową, unikatową nazwę bez | ani przecinka.");return@button}
   set("cats",(if(old=="")choices+n else choices.map{if(it==old)n else it}).joinToString("|"))
   if(old!="")store.feeds().filter{old in it.cats.parts()}.forEach{f->store.edit(f.copy(cats=f.cats.parts().map{if(it==old)n else it}.joinToString("|")))}
   categoriesPage()
  }
  if(old!=""&&store.feeds().none{old in it.cats.parts()})button("Usuń pustą kategorię"){set("cats",(choices-old).joinToString("|"));categoriesPage()}
  hint("Kanały przypiszesz do kategorii w zakładce Źródła.")
 }
 private fun subscribe(list:List<Feed>,fetch:Boolean=true){
  var n=0;store.tx{list.forEach{if(store.add(it))n++}}
  set("cats",(choices+list.flatMap{it.cats.parts()}).distinct().joinToString("|"))
  say("Nowe źródła • $n");sources();if(n>0&&fetch)syncNow()
 }
 private fun sources(){
  start("Źródła")
  val feeds=store.feeds()
  button("＋  Dodaj adres RSS lub Atom",body,true){edit(null)}
  row(body,"Zestaw startowy" to {starter()},"Odśwież" to {syncNow()})
  row(body,"Import OPML" to {pick(false)},("Eksport • "+feeds.size) to {exportChoice()})
  status=hint(if(loading)"Pobieranie wiadomości…" else "Kanały • "+feeds.size)
  if(feeds.isEmpty())starterList()
  for(f in feeds){
   val p=panel();text(f.name,19,ink,p,true);hint(f.cats.parts().joinToString(" • ").ifBlank{"Bez kategorii"},p)
   text((if(f.active)"Aktywny" else "Wyciszony")+(if(f.star)"  ★" else ""),14,accent,p,true)
   hint("Ostatni sukces • "+if(f.last==0L)"jeszcze nie" else time(f.last),p)
   if(f.err!="")hint("Błąd • "+f.err,p)
   row(p,"Edytuj" to {edit(f)},(if(f.active)"Wycisz" else "Włącz") to {store.edit(f.copy(active=!f.active));sources()})
   row(p,(if(f.star)"★ Ulubiony" else "☆ Ulubione") to {store.edit(f.copy(star=!f.star));sources()},"Usuń" to {ask("Usunąć źródło?",f.name+" • zakładki pozostaną w Zapisanych."){store.delete(f.url);sources()}})
  }
 }
 private fun starter(){start("Kanały startowe",{sources()});starterList()}
 private fun starterList(){
  val urls=store.feeds().map{it.url}
  val list=starters.filter{it.url !in urls}
  hint("Wybierz pojedynczy kanał lub dodaj zestaw. Po dodaniu pobierzemy wiadomości.")
  if(list.isEmpty())hint("Masz już wszystkie kanały.") else{
   button("Dodaj zestaw • "+list.size,body,true){subscribe(list)}
   list.forEach{f->button("＋  "+f.name){subscribe(listOf(f))}}
  }
 }
 private fun edit(old:Feed?){
  start(if(old==null)"Nowy kanał" else "Edytuj kanał",{sources()})
  val p=panel();val url=field("Adres HTTPS strony lub kanału",old?.url.orEmpty(),p)
  val name=field("Nazwa kanału",old?.name.orEmpty(),p)
  val msg=hint("Adres strony sprawdzimy pod kątem deklaracji RSS lub Atom.",p)
  var verified=old?.url
  val id=screen
  button("Sprawdź adres",p){
   val addr=url.text.toString().trim();msg.text="Łączenie…"
   worker.execute{
    val result=runCatching{discover(addr)}
    runOnUiThread{if(id==screen&&addr==url.text.toString().trim())result.onSuccess{
     verified=it.url;url.setText(it.url);if(name.length()==0)name.setText(it.name);msg.text="Znaleziono • "+it.name
    }.onFailure{msg.text=message(it)}}
   }
  }
  val chosen=old?.cats.orEmpty().parts().toMutableSet()
  hint("Kategorie • możesz wybrać kilka")
  for(c in choices)add(CheckBox(this).apply{text=c;setTextColor(ink);buttonTintList=android.content.res.ColorStateList.valueOf(accent);isChecked=c in chosen;setOnCheckedChangeListener{_,on->if(on)chosen.add(c)else chosen.remove(c)}},body,1)
  button("Zapisz kanał",body,true){
   val addr=safe(url.text.toString())
   if(addr==""||addr!=verified||name.text.isBlank()){say("Sprawdź adres i uzupełnij nazwę.");return@button}
   if(old?.url!=addr&&store.feeds().any{it.url==addr}){say("Ten kanał już istnieje.");return@button}
   val f=Feed(addr,name.text.toString().trim().take(120),chosen.joinToString("|"),old?.active?:true,old?.star?:false)
   when{
    old==null->subscribe(listOf(f))
    old.url==addr->{store.edit(f);sources()}
    else->ask("Zmienić adres?","Stare artykuły poza zakładkami zostaną usunięte."){store.delete(old.url);subscribe(listOf(f))}
   }
  }
 }
 private fun exportChoice(){
  val feeds=store.feeds()
  val privateCount=feeds.count{privateAddress(it.url)}
  start("Eksport OPML",{sources()})
  hint("OPML to jawny XML z pełnymi adresami źródeł. Parametry i ścieżki mogą zawierać prywatne identyfikatory. Liczba adresów z parametrami: $privateCount. Plik nie zawiera artykułów ani zakładek. Zachowuje stan kanałów w rozszerzeniu SilentNews.")
  button("Pomiń adresy z parametrami",body,true){opmlOutput=feeds.filterNot{privateAddress(it.url)};pick(true)}
  button("Eksportuj wszystkie adresy"){ask("Zapisać pełne adresy?","Sprawdź, komu udostępniasz plik."){opmlOutput=feeds;pick(true)}}
 }
 private fun pick(write:Boolean){
  val i=Intent(if(write)Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply{type=if(write)"text/x-opml" else "*/*";addCategory(Intent.CATEGORY_OPENABLE)}
  if(write)i.putExtra(Intent.EXTRA_TITLE,"SilentNews.opml")
  pickerCode=if(write)4 else 5
  runCatching{startActivityForResult(i,pickerCode)}.onFailure{pickerCode=0;opmlOutput=null;say("Brak selektora plików")}
 }
 override fun onActivityResult(code:Int,result:Int,data:Intent?){
  super.onActivityResult(code,result,data)
  if(code!=pickerCode||code !in 4..5)return
  pickerCode=0
  val batchOut=opmlOutput;opmlOutput=null
  val uri=data?.data
  if(result!=RESULT_OK||uri?.scheme!="content")return
  worker.execute{runCatching{
   if(code==4){require(batchOut!=null);contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use{it.write(exportOpml(batchOut))};runOnUiThread{say("Zapisano OPML")}}
   else{
    val urls=store.feeds().map{it.url}.toSet()
    val parsed=contentResolver.openInputStream(uri)!!.use{opmlBatch(bounded(it,2000000))}
    val batch=parsed.feeds.filter{it.url !in urls}
    val omitted=parsed.omitted+parsed.feeds.size-batch.size
    runOnUiThread{if(!isFinishing&&!isDestroyed){
     start("Import OPML",{sources()})
     hint("Nowe: ${batch.size} • pominięte: $omitted (limit 300, powtórzenia lub niedozwolone adresy). Wyciszenie i gwiazdki z kopii SilentNews zostaną zachowane.")
     hint("Domeny: "+batch.map{java.net.URI(it.url).host}.distinct().sorted().joinToString(", "))
     button("Dodaj bez pobierania",body,true){subscribe(batch,false)}
     button("Dodaj i odśwież"){subscribe(batch,true)}
    }}
   }
  }.onFailure{runOnUiThread{say("Błąd operacji OPML. Przy eksporcie sprawdź, czy nie pozostał niepełny plik.")}}}
 }
 private fun schedule(){
  val js=getSystemService(JobScheduler::class.java)
  val mins=pref("period").substringBefore(" ").toLongOrNull()
  if(mins==null){js.cancel(71);return}
  val b=JobInfo.Builder(71,ComponentName(this,Refresh::class.java)).setPeriodic(mins*60000L).setPersisted(true).setRequiresBatteryNotLow(true)
  if(pref("wifi")=="Tak")b.setRequiredNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build())else b.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
  if(runCatching{js.schedule(b.build())}.getOrNull()!=JobScheduler.RESULT_SUCCESS){say("System odrzucił harmonogram");set("period","Ręcznie");js.cancel(71)}
 }
 override fun settings(){
  start("Ustawienia",{select(tab)})
  val p=panel();text("Czytanie",19,ink,p,true)
  theme(p);cycle("style","Lista",listOf("Karty","Kompaktowa"),p)
  cycle("font","Tekst • sp",listOf("18","20","22","25","16"),p)
  cycle("margin","Margines • dp",listOf("14","20","26","8"),p)
  cycle("images","Miniatury",listOf("Nie","Tak"),p)
  hint("Miniatury łączą się z serwerami obrazów przy wyświetlaniu listy.",p)
  cycle("gesture","Gest w bok",listOf("Zapisz","Przeczytane","Wyłączony"),p)
  cycle("sort","Kolejność",listOf("Najnowsze","Najstarsze"),p)
  cycle("group","Grupuj duplikaty",listOf("Tak","Nie"),p)
  val q=panel();text("Odświeżanie",19,ink,q,true)
  cycle("period","W tle",listOf("Ręcznie","30 min","60 min","180 min","360 min","720 min"),q){schedule()}
  cycle("wifi","W tle tylko Wi-Fi",listOf("Nie","Tak"),q){schedule()}
  hint("Terminy zależą od oszczędzania baterii i ograniczeń Androida. Ręczne odświeżenie używa dostępnej sieci.",q)
  val enabled=prefs.getBoolean("notify",false)&&notifications.areNotificationsEnabled()
  button("Powiadomienia • "+if(enabled)"Tak" else "Nie",q){
   if(!enabled&&Build.VERSION.SDK_INT>=33&&!notifications.areNotificationsEnabled())requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),71)
   else{prefs.edit().putBoolean("notify",!enabled).apply();settings()}
  }
  hint("Tylko nowe wiadomości z ulubionych podczas aktualizacji w tle.",q)
  val r=panel();text("Wyciszenie i pamięć",19,ink,r,true)
  val mute=field("Frazy po przecinku",pref("mute"),r)
  button("Zapisz wyciszenia",r){set("mute",mute.text.toString());say("Zapisano • do 30 fraz")}
  button("Wyczyść frazy wyciszenia",r){set("mute","");settings()}
  cycle("days","Przeczytane • dni",listOf("30","90","7"),r)
  val stats=hint("Obliczanie rozmiaru danych…",r);val request=screen
  worker.execute{
   val result=runCatching{store.statistics()};val size=listOf(getDatabasePath("news.db"),getDatabasePath("news.db-wal"),getDatabasePath("news.db-shm")).sumOf{it.length()}
   runOnUiThread{if(!isDestroyed&&request==screen){stats.text=result.fold({(all,unread,saved)->"Artykuły: $all • nieprzeczytane bez zakładki: $unread • zapisane: $saved • baza: "+String.format("%.1f MiB",size/1048576.0)},{"Nie udało się odczytać statystyk"})}}
  }
  button("Zostaw 1000 najnowszych nieprzeczytanych",r){
   ask("Ograniczyć nieprzeczytane?","Jednorazowo usuniesz starsze nieprzeczytane artykuły bez zakładki. Zakładki pozostaną. Usunięte wpisy nie wrócą przez 90 dni (do limitu znaczników)."){
    worker.execute{
     val result=runCatching{store.trimUnread(1000)}
     runOnUiThread{if(!isDestroyed){say(result.fold({"Usunięto: $it"},{message(it)}));if(screen==request)settings()}}
    }
   }
  }
  button("Wyczyść artykuły poza zapisanymi",r){ask("Wyczyścić listę?","Usuniesz lokalne artykuły i ich stan przeczytania. Zakładki pozostaną."){store.clear();say("Wyczyszczono")}}
  hint("SilentNews 1.0-alpha2 • Dane, kanały i zakładki są przechowywane lokalnie. Wydawcy widzą dane połączenia. Bez reklam i analityki. OPML zawiera adresy źródeł. Kotlin • Apache 2.0. jsoup • MIT.")
  hint("Made by Maxi and Dżipiti Kapela")
 }
 override fun onRequestPermissionsResult(code:Int,p:Array<out String>,r:IntArray){super.onRequestPermissionsResult(code,p,r);if(code==71){prefs.edit().putBoolean("notify",r.firstOrNull()==0).apply();settings()}}
}
