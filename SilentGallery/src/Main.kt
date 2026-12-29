package pl.silentgallery.test

import android.app.Activity
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import java.io.*
import java.nio.ByteBuffer
import java.util.concurrent.Executors

private val worker=Executors.newSingleThreadExecutor()
private class Source(v:Vault,i:Item):MediaDataSource(){
 private val c=v.channel(i)
 @Synchronized override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
  if(size==0)return 0
  if(position>=c.size())return -1
  c.position(position)
  return c.read(ByteBuffer.wrap(buffer,offset,size))
 }
 override fun getSize()=c.size()
 @Synchronized override fun close()=c.close()
}
class Main:Activity(){
 private val dir by lazy {File(noBackupFilesDir,"safe")}
 private val prefs by lazy {getSharedPreferences("ui",0)}
 private var vault:Vault?=null
 private var items=listOf<Item>()
 private var player:MediaPlayer?=null
 private var source:Source?=null
 private var prepared=false
 private var pending:Uri?=null
 private var gateScreen=-1
 private var operation=0
 private var exportId:String?=null
 @Volatile private var epoch=0
 private var offset=0
 @Volatile private var screen=0
 private var back:(()->Unit)?=null
 private lateinit var root:FrameLayout
 private lateinit var col:LinearLayout
 private fun dp(i:Int)=(i*resources.displayMetrics.density).toInt()
 private var bg=0;private var ink=0;private var card=0;private var green=0;private var muted=0
 private fun palette(){
  val mode=prefs.getInt("mode",0)
  val dark=mode==2 || mode==0 && (resources.configuration.uiMode and 48)==32
  fun tone(a:String,b:String)=Color.parseColor(if(dark)b else a)
  bg=tone("#E9EFE6","#0C1915");ink=tone("#132E24","#E1F3E7")
  card=tone("#F5F8F1","#182D24");green=tone("#126044","#92DFB7");muted=tone("#476456","#ACC7B7")
  window.decorView.windowInsetsController?.setSystemBarsAppearance(if(dark)0 else 24,24)
 }
 override fun onCreate(state:Bundle?){
  super.onCreate(null)
  window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
  root=FrameLayout(this)
  root.importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
  root.importantForContentCapture=View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
  if(Build.VERSION.SDK_INT<35)window.setDecorFitsSystemWindows(false)
  if(Build.VERSION.SDK_INT>=33){
   onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT){navigateBack()}
  }
  root.setOnApplyWindowInsetsListener{v,w->
   val a=w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
   v.setPadding(a.left,a.top,a.right,a.bottom);w
  }
  setContentView(root);gate()
  registerReceiver(off,IntentFilter(Intent.ACTION_SCREEN_OFF))
 }
 private var tab=0
 private var album:String?=null
 private val handler=Handler(Looper.getMainLooper())
 private var stopped=-1L
 private var picking=false
 private var batch=listOf<Uri>()
 private val off=object:BroadcastReceiver(){
  override fun onReceive(c:Context,intent:Intent){if(intent.action==Intent.ACTION_SCREEN_OFF)lock()}
 }
 private fun delaySeconds()=if(picking)300 else prefs.getInt("timeout",60)
 private val timeout=Runnable{if(stopped>=0)lock()}
 private fun checkTime(){
  if(expired(stopped,SystemClock.elapsedRealtime(),delaySeconds()))lock()
 }
 override fun onStart(){
  super.onStart();checkTime();stopped=-1;handler.removeCallbacks(timeout)
 }
 override fun onDestroy(){
  unregisterReceiver(off);handler.removeCallbacks(timeout);lock();super.onDestroy()
 }
 override fun onSaveInstanceState(out:Bundle){}
 override fun onStop(){
  stopped=SystemClock.elapsedRealtime()
  if(isFinishing||delaySeconds()==0||!getSystemService(PowerManager::class.java).isInteractive)lock()
  else handler.postDelayed(timeout,delaySeconds()*1000L)
  super.onStop()
 }
 private fun navigateBack(){back?.invoke()?:finish()}
 @Deprecated("API 31 and 32 only")
 override fun onBackPressed(){navigateBack()}
 override fun onPause(){
  isResumedNow=false;if(prepared)runCatching{player?.pause()}
  super.onPause()
 }
 private fun lock(){
  handler.removeCallbacks(timeout);tab=0;album=null;epoch++;offset=0;val v=vault;vault=null;items=emptyList()
  if(operation==3 && dir.exists()){pending=null;batch=emptyList()}
  gate();worker.execute{v?.close()}
 }
 private fun shape(color:Int)=GradientDrawable().apply{setColor(color);cornerRadius=dp(16).toFloat()}
 private fun page(title:String,up:(()->Unit)?=null){
  if(full){
   full=false
   window.insetsController?.show(WindowInsets.Type.systemBars())
  }
  screen++;back=up
  releasePlayback()
  currentFocus?.let{getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0)}
  palette();root.removeAllViews();root.setBackgroundColor(bg)
  col=LinearLayout(this).apply{orientation=1;setPadding(dp(18),dp(20),dp(18),dp(32))}
  root.addView(ScrollView(this).apply{addView(col)})
  if(up!=null) button("‹   Wróć",false,up)
  label(title,29,ink)
 }
 private fun add(v:View,h:Int=-2){
  col.addView(v,LinearLayout.LayoutParams(-1,if(h>0)dp(h) else h).apply{bottomMargin=dp(10)})
 }
 private fun label(s:String,size:Int=15,color:Int=muted)=TextView(this).apply{
  text=s;textSize=size.toFloat();setTextColor(color);setLineSpacing(dp(2).toFloat(),1f)
  if(size>18)setTypeface(Typeface.DEFAULT_BOLD)
 }.also{add(it)}
 private fun btn(s:String,primary:Boolean,click:()->Unit)=Button(this).apply{
  text=s;isAllCaps=false;textSize=15f;minHeight=dp(50);minimumWidth=0
  background=shape(if(primary)green else card);setTextColor(if(primary)bg else green)
  val drawn=screen
  setPadding(dp(8),dp(6),dp(8),dp(6));setOnClickListener{if(screen==drawn)click()}
 }
 private fun button(s:String,p:Boolean=false,f:()->Unit)=add(btn(s,p,f))
 private fun pair(a:String,b:String,f:()->Unit,g:()->Unit){
  val row=LinearLayout(this)
  for((s,action) in listOf(a to f,b to g))row.addView(btn(s,false,action),LinearLayout.LayoutParams(0,-1,1f).apply{marginEnd=dp(4)})
  add(row)
 }
 private fun field(s:String,secret:Boolean=false)=EditText(this).apply{
  hint=s;setHintTextColor(muted);setTextColor(ink);textSize=17f;isSaveEnabled=false
  background=shape(card);setPadding(dp(16),dp(16),dp(16),dp(16))
  isSingleLine=true
  inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or (if(secret)InputType.TYPE_TEXT_VARIATION_PASSWORD else 0)
  if(secret)transformationMethod=android.text.method.PasswordTransformationMethod.getInstance()
  imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_DONE
 }.also{add(it)}
 private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
 private fun theme(){
  val m=prefs.getInt("mode",0)
  button("Motyw  ·  "+listOf("Systemowy","Jasny","Ciemny")[m]){
   prefs.edit().putInt("mode",(m+1)%3).apply()
   if(vault==null)gate() else home()
  }
 }
 private fun gate(){
  val restoring=operation==3 && pending!=null && !dir.exists()
  val fresh=!dir.exists()&&!restoring
  page("SilentGallery")
  add(ImageView(this).apply{setImageDrawable(applicationInfo.loadIcon(packageManager))},88)
  label(when{restoring->"Odtwórz kopię";fresh->"Utwórz schowek";else->"Odblokuj schowek"},22,green)
  label(when{fresh->"Użyj długiej frazy (min. 12 znaków). Utraconego hasła nie można odzyskać."
   restoring->"Wpisz hasło użyte przy tworzeniu kopii."
   pending!=null->"Potwierdź hasłem, aby dokończyć operację na pliku."
   else->"Twoje pliki są zaszyfrowane."})
  val displayed=screen;gateScreen=displayed
  val p=field("Hasło",true);val q=if(fresh)field("Powtórz hasło",true)else null
  val submit={
   if(screen!=displayed) Unit
   else if(fresh && (p.length()<12 || !p.text.contentEquals(q!!.text)))toast("Sprawdź długość i zgodność haseł.")
   else{
    val pass=CharArray(p.length()){p.text[it]};p.text.clear();q?.text?.clear()
    val e=epoch;val uri=pending
    page("Otwieranie…"){lock()}
    worker.execute{
     var v:Vault?=null
     try{
      check(e==epoch)
      if(restoring)contentResolver.openInputStream(uri!!)!!.use{Vault.restore(it,dir,pass.copyOf()){epoch==e}}
      v=if(fresh)Vault.create(dir,pass){epoch==e}else Vault.open(dir,pass)
      val list=v.list()
      runOnUiThread{
       if(e==epoch){
        vault=v;items=list
        if(restoring){pending=null;batch=emptyList()}
        complete()
       }else{
        v.close()
        if(vault==null && !isDestroyed && (fresh||restoring) && dir.exists() && screen==gateScreen)gate()
       }
      }
     }catch(t:Throwable){
      v?.close()
      runOnUiThread{if(e==epoch){gate();toast(if(t is OutOfMemoryError)"Za mało pamięci." else "Sprawdź hasło, plik i wolne miejsce.")}}
     }finally{pass.fill('\u0000')}
    }
   }
  }
  button(if(fresh)"Utwórz" else "Odblokuj",true,submit)
  (q?:p).setOnEditorActionListener{_,_,_->submit();true}
  if(fresh)button("Przywróć zaszyfrowaną kopię"){pick(3)}
  if(pending!=null)button("Anuluj operację"){pending=null;batch=emptyList();gate()}
  theme()
  label("AES-256-GCM   ·   Argon2id   ·   Offline",13)
 }
 private fun pick(code:Int,i:Item?=null){
  val writing=code==2||code==4
  exportId=i?.id
  val intent=Intent(if(writing)Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
  intent.addCategory(Intent.CATEGORY_OPENABLE)
  intent.type=when(code){2->"application/octet-stream";4->i!!.type;else->"*/*"}
  if(code==1)intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("image/*","video/*","audio/*","text/plain"))
  if(writing)intent.putExtra(Intent.EXTRA_TITLE,i?.name?:"SilentGallery.sg")
  try{picking=true;startActivityForResult(intent,code)}catch(e:Exception){picking=false;toast("Brak systemowego wyboru plików.")}
 }
 override fun onActivityResult(code:Int,result:Int,data:Intent?){
  super.onActivityResult(code,result,data)
  checkTime();picking=false
  if(code==9){
   if(vault!=null)toast(if(result==RESULT_OK)"Android potwierdził usunięcie." else "Brak potwierdzenia usunięcia. Kopie pozostały w schowku.")
   return
  }
  if(code !in 1..4 || (code==4 && exportId==null))return
  operation=code
  val clip=data?.clipData
  batch=when{
   result!=RESULT_OK->emptyList()
   code==1 && clip!=null->List(clip.itemCount){clip.getItemAt(it).uri}
   else->listOfNotNull(data?.data)
  }.filterNotNull().filter{it.scheme=="content"}.distinct()
  pending=batch.firstOrNull()
  if(vault==null)gate() else if(pending!=null)complete()
 }
 private fun checkedMedia(v:Vault,item:Item,uri:Uri):Uri?{
  if(item.type.substringBefore('/') !in listOf("image","audio","video"))return null
  val media=if(uri.authority==MediaStore.AUTHORITY)uri else MediaStore.getMediaUri(this,uri)?:return null
  val parts=media.pathSegments
  val category=when(item.type.substringBefore('/')){"image"->"images";"audio"->"audio";else->"video"}
  if(media.scheme!="content"||media.authority!=MediaStore.AUTHORITY||media.query!=null||media.fragment!=null)return null
  val isItem=parts.size==4 && parts[1]==category && parts[2]=="media"
  val isFile=parts.size==3 && parts[1]=="file"
  if((!isItem && !isFile) || parts[0].startsWith("picker") || (parts.last().toLongOrNull()?:0L)<=0L)return null
  val size=contentResolver.query(media,arrayOf(OpenableColumns.SIZE),null,null,null)?.use{
   if(it.moveToFirst())it.getLong(0) else null
  }?:return null
  if(size<=0||v.channel(item).use{it.size()}!=size)return null
  var ok=false
  contentResolver.openInputStream(media)?.use{src->v.image(item){copy->ok=identical(src,copy)}}
  return if(ok)media else null
 }
 private fun requestRemoval(uris:List<Uri>){
  if(uris.isEmpty())return
  if(isFinishing||!isResumedNow||uris.size>2000){
   toast("Pozostawiono oryginały. Importuj w mniejszych grupach na otwartym ekranie.");return
  }
  try{
   val intent=MediaStore.createDeleteRequest(contentResolver,uris)
   startIntentSenderForResult(intent.intentSender,9,null,0,0,0)
  }catch(_:Exception){toast("System nie pozwolił usunąć oryginałów. Zachowano kopie.")}
 }
 private var isResumedNow=false
 override fun onResume(){super.onResume();isResumedNow=true}
 private fun work(msg:String,after:()->Unit={},action:(Vault)->Any?){
  val v=vault?:return;val e=epoch
  page("Przetwarzanie…"){toast("Poczekaj na zakończenie.")};label("Pozostań w aplikacji.")
  worker.execute{
   try{
    val result=action(v)
    val list=v.list()
    runOnUiThread{if(e==epoch){items=list;home();toast(result as? String?:msg);after()}}
   }catch(t:Throwable){runOnUiThread{if(e==epoch){lock();toast("Operacja nieudana. Sprawdź format i wolne miejsce.")}}}
  }
 }
 private fun declaredSize(uri:Uri):Long?=runCatching{
  contentResolver.query(uri,arrayOf(OpenableColumns.SIZE),null,null,null)?.use{
   if(it.moveToFirst() && !it.isNull(0))it.getLong(0).takeIf{n->n>=0L}else null
  }
 }.getOrNull()
 private fun writeAndCheck(uri:Uri,active:()->Boolean,writer:(OutputStream)->Unit):Boolean{
  check(active())
  val sent=java.security.MessageDigest.getInstance("SHA-256")
  java.security.DigestOutputStream(contentResolver.openOutputStream(uri,"wt")?:throw IOException(),sent).use{writer(it)}
  check(active())
  val saved=java.security.MessageDigest.getInstance("SHA-256")
  try{
   val input=contentResolver.openInputStream(uri)?:return false
   java.security.DigestInputStream(input,saved).use{transfer(it,null,active)}
  }catch(_:SecurityException){return false}
   catch(_:FileNotFoundException){return false}
  if(!java.security.MessageDigest.isEqual(sent.digest(),saved.digest()))throw IOException("Incomplete write")
  return true
 }
 private fun complete(){
  val u=pending?:return home()
  val selection=batch;batch=emptyList();pending=null
  val session=epoch
  val active={epoch==session}
  when(operation){
   1->{
    val target=album.orEmpty()
    val remove=prefs.getBoolean("remove",false)
    val candidates=linkedSetOf<Uri>()
    val imported=mutableListOf<Pair<Item,Uri>>()
    work("Import zakończony",{requestRemoval(candidates.toList())}){v->
     var count=0
     for(uri in selection){
      if(!active())break
      try{
       val type=contentResolver.getType(uri)?:""
       require(type=="text/plain"||type.substringBefore('/') in listOf("image","audio","video"))
       val name=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
        if(it.moveToFirst())it.getString(0)else null
       }?.take(240)?:"Plik"
       val item=Item(name=name,type=type,album=target)
       val size=declaredSize(uri)
       contentResolver.openInputStream(uri)!!.use{v.add(item,it,size,active)}
       count++
       if(remove)imported.add(item to uri)
      }catch(_:Exception){}
     }
     if(remove && active()){
      v.checkStorage()
      val persisted=v.list().toHashSet()
      for((item,uri) in imported){
       if(!active())break
       if(item in persisted)runCatching{checkedMedia(v,item,uri)}.getOrNull()?.let{candidates.add(it)}
      }
      v.checkStorage()
     }
     "Dodano $count z ${selection.size}. "+if(candidates.isEmpty())"Oryginały pozostają na miejscu." else "Do zatwierdzenia przez Androida: ${candidates.size}."
    }
   }
   2->work("Kopia .sg zapisana. Sprawdzono zgodność bajtów."){v->
    v.checkStorage()
    if(writeAndCheck(u,active){v.backup(it,active)})null
    else "Nie można sprawdzić kopii u dostawcy. Zachowaj schowek i sprawdź przywracanie."
   }
   4->{
    val i=items.firstOrNull{it.id==exportId}?:return home()
    work("Zapisano i sprawdzono odszyfrowany plik."){v->
     if(writeAndCheck(u,active){v.export(i,it,active)})null
     else "Dostawca nie pozwolił sprawdzić eksportu. Sprawdź plik przed usunięciem źródła."
    }
   }
   else->home()
  }
 }
 private val order get()=prefs.getInt("order",0).coerceIn(orders.indices)
 private fun sortedFiles()=items.gallery(album).ordered(order)
 private fun sorting(){
  page("Sortowanie"){home()}
  orders.forEachIndexed{n,title->button(title,n==order){prefs.edit().putInt("order",n).apply();offset=0;home()}}
 }
 private fun home(){
  val parent:()->Unit={if(album!=null){album=null;offset=0;home()}else lock()}
  page(album?.ifEmpty{"Bez albumu"}?:"SilentGallery")
  back=parent
  pair("Ustawienia","Zablokuj",{settings()},{lock()})
  val tabs=LinearLayout(this)
  listOf("Wszystkie zdjęcia","Albumy","Notatki").forEachIndexed{n,title->
   tabs.addView(btn(title,n==tab){tab=n;album=null;offset=0;home()},LinearLayout.LayoutParams(0,-1,if(n==0)1.4f else 1f).apply{marginEnd=dp(3)})
  }
  add(tabs)
  fun <T> paged(rows:List<T>):List<T>{
   if(offset>=rows.size)offset=0
   if(rows.size>24){
    label("Strona ${1+offset/24} z ${(rows.size+23)/24}")
    pair("‹  Poprzednia","Następna  ›",{if(offset>0){offset-=24;home()}},{if(offset+24<rows.size){offset+=24;home()}})
   }
   return rows.subList(offset,minOf(rows.size,offset+24))
  }
  if(tab==2){
   button("＋  Nowa notatka",true){editor(null)}
   val notes=items.filter{it.type=="note"}
   if(notes.isEmpty())label("Tu pojawią się Twoje zaszyfrowane notatki.")
   for(i in paged(notes))button(i.name+"\n"+i.body.take(65)){editor(i)}
   return
  }
  if(tab==1 && album==null){
   button("＋  Nowy album",true){choose(null)}
   val groups=items.gallery(null).groupBy{it.album}
   if(groups.isEmpty())label("Utwórz album i dodaj do niego pierwsze pliki.")
   for((name,files) in paged(groups.entries.toList()))button(name.ifEmpty{"Bez albumu"}+"   ·   "+files.size){album=name;offset=0;home()}
   return
  }
  val files=sortedFiles()
  if(album!=null)button("‹  Wszystkie albumy",false,parent)
  button("＋  Dodaj pliki",true){offset=0;pick(1)}
  button("Sortuj  ·  "+orders[order]){sorting()}
  label("Pliki: ${files.size}   ·   "+if(prefs.getBoolean("remove",false))"Po imporcie Android zapyta o trwałe usunięcie obsługiwanych oryginałów." else "Import zachowuje oryginały.",13)
  if(files.isEmpty())label(if(album!=null)"Album zostanie zapisany po dodaniu plików." else "Wybierz jedno lub kilka zdjęć, filmy, nagrania lub pliki TXT.")
  val s=screen;val v=vault?:return
  for(group in paged(files).chunked(2)){
   val row=LinearLayout(this)
   for(i in group){
    val cell=LinearLayout(this).apply{
     orientation=1;background=shape(card);setPadding(dp(9),dp(9),dp(9),dp(9))
     setOnClickListener{if(screen==s)detail(i)}
    }
    val kind=i.type.substringBefore('/')
    if(kind=="image"){
     val image=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription=i.name}
     cell.addView(image,-1,dp(110));preview(v,i,image,240,s)
    }else cell.addView(TextView(this).apply{
     text=when(kind){"audio"->"♫  Audio";"video"->"▶  Film";else->"Aa  Tekst"}
     gravity=Gravity.CENTER;textSize=19f;setTextColor(green)
    },-1,dp(110))
    cell.addView(TextView(this).apply{text=i.name;setTextColor(ink);textSize=15f;maxLines=2;setPadding(0,dp(6),0,0)})
    row.addView(cell,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(6)})
   }
   row.weightSum=2f;add(row)
  }
 }
 private fun choose(i:Item?){
  page(if(i==null)"Nowy album" else "Wybierz album"){home()}
  val name=field("Nazwa albumu")
  fun applyTo(value:String){
   if(i==null){album=value;offset=0;home()}
   else work("Zmieniono album."){v->v.save(v.list().updated(i.copy(album=value)))}
  }
  button("Użyj nazwy",true){
   val value=name.text.toString().trim()
   if(value.length in 1..80)applyTo(value)else toast("Wpisz od 1 do 80 znaków.")
  }
  if(i!=null){
   button("Bez albumu"){applyTo("")}
   for(n in items.gallery(null).map{it.album}.distinct())if(n.isNotEmpty())button(n){applyTo(n)}
  }
 }
 private fun editor(i:Item?){
  page(if(i==null)"Nowa notatka" else "Edytuj notatkę"){home()}
  val title=field("Tytuł").apply{setText(i?.name)}
  val body=field("Treść").apply{
   isSingleLine=false;minLines=6;gravity=Gravity.TOP
   imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
   setText(i?.body)
  }
  label("Zapisz przed wyjściem. Blokada usuwa niezapisane zmiany.",13)
  button("Zapisz",true){
   val name=title.text.toString().trim();val text=body.text.toString()
   if(name.length !in 1..150 || text.toByteArray().size>400000)toast("Tytuł 1–150 znaków, treść do 400 kB.")
   else{
    val note=i?.copy(name=name,body=text)?:Item(name=name,type="note",body=text)
    work("Zapisano notatkę."){v->v.save(v.list().updated(note))}
   }
  }
  if(i!=null)button("Usuń notatkę"){
   page("Usunąć notatkę?"){editor(i)}
   label(i.name);button("Tak, usuń",true){work("Usunięto notatkę."){it.remove(i)}}
  }
 }
 private fun change(){
  val v=vault?:return
  page("Zmiana hasła"){settings()}
  val id=screen
  label("Nowe hasło musi mieć co najmniej 12 znaków. Zmiana dotyczy tylko tego schowka. Do starszych kopii .sg potrzebujesz poprzedniego hasła.")
  val old=field("Obecne hasło",true)
  val a=field("Nowe hasło",true)
  val b=field("Powtórz nowe hasło",true)
  button("Zapisz nowe hasło",true){
   when{
    screen!=id->Unit
    old.length()==0->toast("Podaj obecne hasło.")
    a.length()<12->toast("Nowe hasło jest za krótkie.")
    !a.text.contentEquals(b.text)->toast("Nowe hasła różnią się.")
    old.text.contentEquals(a.text)->toast("Wybierz inne hasło.")
    else->{
     val current=CharArray(old.length()){old.text[it]}
     val next=CharArray(a.length()){a.text[it]}
     listOf(old,a,b).forEach{it.text.clear()}
     val e=epoch
     page("Zmienianie hasła…"){toast("Poczekaj na zakończenie.")}
     worker.execute{
      val result=runCatching{v.changePassword(current,next){epoch==e}}
      runOnUiThread{
       if(result.isSuccess){
        if(e==epoch)lock()
        toast("Hasło zmienione. Odblokuj schowek i utwórz nową kopię .sg.")
       }else if(e==epoch){
        change();toast("Nie zmieniono hasła. Sprawdź obecne hasło i wolne miejsce.")
       }
      }
     }
    }
   }
  }
 }
 private fun settings(){
  page("Ustawienia"){home()}
  theme()
  button("Zmień hasło",true){change()}
  val seconds=prefs.getInt("timeout",60)
  button("Blokada w tle  ·  "+if(seconds==0)"od razu" else "$seconds s"){
   prefs.edit().putInt("timeout",when(seconds){0->30;30->60;60->300;else->0}).apply();settings()
  }
  label("Podczas wyboru plików masz 5 minut. Wyłączenie ekranu blokuje schowek od razu.")
  val remove=prefs.getBoolean("remove",false)
  button("Usuń oryginały po imporcie  ·  "+if(remove)"Tak" else "Nie",remove){
   prefs.edit().putBoolean("remove",!remove).apply();settings()
  }
  label("Po sprawdzeniu kopii Android poprosi o trwałe usunięcie lokalnych zdjęć, filmów i nagrań. Odmowa zachowuje oba pliki. Usunięcie może objąć synchronizowane urządzenia. Zachowaj osobną kopię zapasową.",14)
  button("Zapisz kopię .sg",true){pick(2)}
  label("Kopia .sg zawiera cały schowek. Zapisz ją przed odinstalowaniem aplikacji. Przywracanie jest dostępne na ekranie tworzenia schowka.")
  label("Bez hasła nie odzyskasz plików. Wersja testowa 1.0 β1.",14)
 }
 private fun preview(v:Vault,i:Item,image:ImageView,limit:Int,s:Int){
  worker.execute{
   if(screen!=s)return@execute
   try{
    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    v.image(i){BitmapFactory.decodeStream(it,null,opts)}
    require(opts.outWidth>0 && opts.outHeight>0)
    opts.inJustDecodeBounds=false
    while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>limit)opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
    v.image(i){stream->
     val b=BitmapFactory.decodeStream(stream,null,opts)?:error("image")
     val rotation=runCatching{
      var orientation=1
      v.image(i){orientation=ExifInterface(it).getAttributeInt("Orientation",1)}
      orientation
     }.getOrDefault(1)
     val matrix=Matrix().apply{
      when(rotation){
       2->setScale(-1f,1f)
       3->setRotate(180f)
       4->setScale(1f,-1f)
       5->{setRotate(90f);postScale(-1f,1f)}
       6->setRotate(90f)
       7->{setRotate(270f);postScale(-1f,1f)}
       8->setRotate(270f)
      }
     }
     val result=if(matrix.isIdentity)b else Bitmap.createBitmap(b,0,0,b.width,b.height,matrix,true).also{if(it!==b)b.recycle()}
     runOnUiThread{if(s==screen){
      image.setImageBitmap(result)
      if(image is Zoom){image.alpha=0f;image.animate().alpha(1f).setDuration(160).start()}
     }else result.recycle()}
    }
   }catch(t:Throwable){runOnUiThread{if(s==screen)image.setImageResource(android.R.drawable.ic_dialog_alert)}}
  }
 }
 private fun detail(i:Item){
  val v=vault?:return
  page(i.name){home()}
  val s=screen
  when(i.type.substringBefore('/')){
   "image"->{
    showPhoto(v,i,s)
    return
   }
   "text"->{
    val view=label("Wczytywanie…",17,ink)
    worker.execute{
     val txt=runCatching{
      var value=""
      v.image(i){val buf=ByteArray(131073);var n=0;while(n<buf.size){val count=it.read(buf,n,buf.size-n);if(count<0)break;n+=count}
       value=String(buf,0,minOf(n,131072),Charsets.UTF_8)+if(n>131072)"\n… (skrócony podgląd)" else ""}
      value
     }.getOrDefault("Nie udało się odczytać tekstu.")
     runOnUiThread{if(screen==s)view.text=txt}
    }
   }
   else->{
    if(i.type.startsWith("video")){
     val surface=SurfaceView(this);surface.setSecure(true);add(surface,242)
     surface.holder.addCallback(object:SurfaceHolder.Callback{
      override fun surfaceCreated(h:SurfaceHolder){if(screen==s)play(v,i,h)}
      override fun surfaceChanged(h:SurfaceHolder,f:Int,w:Int,height:Int){}
      override fun surfaceDestroyed(h:SurfaceHolder){if(screen==s)releasePlayback()}
     })
    }else play(v,i,null)
    button("Odtwórz  /  Pauza",true){
     if(prepared && isResumedNow)runCatching{player?.let{if(it.isPlaying)it.pause()else it.start()}}
    }
   }
  }
  fileActions(i)
 }
 private var full=false
 private fun showPhoto(v:Vault,i:Item,s:Int){
  val files=sortedFiles()
  val photos=files.filter{it.type.startsWith("image/")}
  val index=photos.indexOf(i)
  if(index<0)return home()
  full=true
  root.removeAllViews();root.setBackgroundColor(Color.BLACK)
  window.insetsController?.apply{
   systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
   hide(WindowInsets.Type.systemBars())
  }
  val top=LinearLayout(this).apply{setPadding(dp(8),dp(8),dp(8),dp(8))}
  fun go(step:Int){
   if(screen!=s)return
   val next=photos.getOrNull(index+step)?:return
   offset=files.indexOf(next)/24*24
   detail(next)
  }
  val image=Zoom(this,::go){top.visibility=if(top.visibility==View.VISIBLE)View.GONE else View.VISIBLE}
  image.contentDescription=i.name
  root.addView(image,-1,-1)
  top.addView(btn("‹  Wróć",false){home()})
  top.addView(TextView(this).apply{
   text="${index+1} / ${photos.size}";gravity=Gravity.CENTER;setTextColor(Color.WHITE);setBackgroundColor(0x77000000);textSize=16f
  },LinearLayout.LayoutParams(0,-1,1f))
  top.addView(btn("Opcje",false){info(v,i)})
  root.addView(top,FrameLayout.LayoutParams(-1,-2,Gravity.TOP))
  preview(v,i,image,3072,s)
 }
 private fun info(v:Vault,i:Item){
  page("Informacje o zdjęciu"){detail(i)}
  label(i.name,20,ink)
  val s=screen
  val output=label("Odczyt danych EXIF…")
  worker.execute{
   if(screen!=s)return@execute
   val lines=mutableListOf(i.type)
   runCatching{
    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    v.image(i){BitmapFactory.decodeStream(it,null,opts)}
    if(opts.outWidth>0)lines.add("${opts.outWidth} × ${opts.outHeight} px")
    v.channel(i).use{lines.add("${it.size()} B")}
   }
   val tags=linkedMapOf("DateTimeOriginal" to "Wykonano","Make" to "Producent","Model" to "Aparat","LensModel" to "Obiektyw","FNumber" to "Przysłona","ExposureTime" to "Ekspozycja (s)","PhotographicSensitivity" to "ISO","FocalLength" to "Ogniskowa (mm)","Flash" to "Lampa (kod)")
   val count=lines.size
   runCatching{
    v.image(i){input->
     val ex=ExifInterface(input)
     for((tag,name) in tags)ex.getAttribute(tag)?.take(120)?.let{lines.add("$name  ·  $it")}
     val gps=FloatArray(2)
     if(ex.getLatLong(gps))lines.add("GPS  ·  ${gps[0]}, ${gps[1]}")
    }
   }
   if(lines.size==count)lines.add("Brak dostępnych danych EXIF.")
   runOnUiThread{if(s==screen)output.text=lines.joinToString("\n")}
  }
  fileActions(i)
 }
 private fun fileActions(i:Item){
  button("Album  ·  "+i.album.ifEmpty{"Bez albumu"}){choose(i)}
  button("Eksportuj bez szyfrowania"){
   page("Jawna kopia"){detail(i)}
   label("Wybrana lokalizacja otrzyma plik bez ochrony. Może być synchronizowana z chmurą. Blokada przerywa eksport. W miejscu zapisu może pozostać fragment pliku.")
   button("Wybierz miejsce",true){pick(4,i)}
  }
  button("Usuń ze schowka"){
   page("Usunąć plik?"){detail(i)}
   label(i.name);label("Tej operacji nie można cofnąć.")
   button("Tak, usuń",true){work("Usunięto ze schowka."){it.remove(i)}}
  }
 }
 private fun releasePlayback(){
  prepared=false
  val current=player;player=null
  runCatching{current?.release()}
  runCatching{source?.close()};source=null
 }
 private fun play(v:Vault,i:Item,h:SurfaceHolder?){
  try{
   releasePlayback()
   val src=Source(v,i);source=src
   val p=MediaPlayer();player=p
   p.setDataSource(src);if(h!=null)p.setDisplay(h)
   p.setOnErrorListener{mp,_,_->if(player===mp){releasePlayback();toast("Nie można odtworzyć pliku.")};true}
   p.setOnPreparedListener{
    if(player===it){
     prepared=true
     if(isResumedNow && hasWindowFocus())runCatching{it.start()}
    }
   }
   p.prepareAsync()
  }catch(e:Exception){releasePlayback();toast("Błąd odtwarzania.")}
 }
}
