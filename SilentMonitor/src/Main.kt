package com.silentsuite.silentmonitor
import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.graphics.*
import android.view.*
import android.widget.*
import android.hardware.*
import java.io.File

class Main:Base(),SensorEventListener{
 override val tabs=listOf("Pulpit","Sprzęt","Bateria","Narzędzia")
 private var live=false
 private var paused=false
 private var tickId=0
 private var metric=0
 private val readings=ArrayList<Point>()
 private var snap:Sample?=null
 private val handler=Handler(Looper.getMainLooper())
 private val sm by lazy{getSystemService(SensorManager::class.java)}
 private var sensor:Sensor?=null
 private var sensorText:TextView?=null
 private var last=0L
 private var report=""
 private val history by lazy{History(File(filesDir,"historia.csv"))}
 private var exportPending=false
 private val interval get()=pref("rate","2 s").first().digitToInt()*1000L
 private val labels=listOf("Bateria %","Temperatura °C","RAM %","Moc W")
 private var measuring=false
 private val updates=ArrayList<(Sample)->Unit>()
 override fun onCreate(b:Bundle?){super.onCreate(b);select(b?.getInt("tab")?:0)}
 override fun onSaveInstanceState(out:Bundle){out.putInt("tab",tab)}
 override fun onPause(){live=false;tickId++;sm.unregisterListener(this);handler.removeCallbacksAndMessages(null);super.onPause()}
 override fun onResume(){super.onResume();live=true;startSensor();tick()}
 private fun tick(force:Boolean=false){
  handler.removeCallbacksAndMessages(null)
  val request=++tickId
  if(!live||!measuring||paused&&!force)return
  worker.execute{
   val result=runCatching{sample(applicationContext)}
   runOnUiThread{
    if(request!=tickId||!live||!measuring)return@runOnUiThread
    result.onSuccess{s->
     snap=s
     if(readings.lastOrNull()?.t!=s.point.t)readings.add(s.point)
     if(readings.size>360)readings.removeAt(0)
     updates.forEach{it(s)}
    }.onFailure{say("Brak pełnego odczytu w systemie.")}
    if(!paused)handler.postDelayed({tick()},interval)
   }
  }
 }
 private fun begin(title:String,up:(()->Unit)?=null){
  measuring=false;handler.removeCallbacksAndMessages(null);updates.clear();sensor=null;sm.unregisterListener(this)
  window.insetsController?.show(WindowInsets.Type.systemBars())
  page(title,up)
 }
 override fun select(i:Int){tab=i;when(i){3->tools();2->dashboard(0);else->dashboard(-1)}}
 private fun dashboard(index:Int){
  val nested=index>=0&&tab!=2
  val title=if(nested)snap?.cards?.get(index)?.name?:"Szczegóły" else listOf("SilentMonitor","Sprzęt","Bateria","Narzędzia")[tab]
  begin(title,if(nested)({select(tab)})else null)
  measuring=true
  val h=if(index<0&&tab==0)text("",18,ink,body,true)else null
  val status=hint("Odczytywanie danych…")
  val pause=btn("",false){}
  pause.text=if(paused)"Wznów" else "Pauza"
  pause.setOnClickListener{paused=!paused;pause.text=if(paused)"Wznów" else "Pauza";tick();if(paused)status.text=snap?.let{"Pauza • "+time(it.point.t,"HH:mm:ss")} ?: "Brak pomiaru"}
  val line=LinearLayout(this)
  for(v in listOf(pause,btn("Odśwież",true){tick(true)}))line.addView(v,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(5)})
  add(line)
  updates.add{s->status.text=(if(paused)"Pauza" else "Pomiar")+" • "+time(s.point.t,"HH:mm:ss")+" • wiek "+((System.currentTimeMillis()-s.point.t).coerceAtLeast(0)/1000)+" s   /   "+pref("rate","2 s");h?.text=Build.MANUFACTURER+" "+Build.MODEL+"  ·  Android "+Build.VERSION.RELEASE+" / API "+Build.VERSION.SDK_INT+"\nDziała "+s.cards[4].details.last().second}
  val indices=if(index>=0)listOf(index)else if(tab==0)listOf(0,1,2,3,4,5) else listOf(4,5,2,1,3)
  for(j in indices){
   val p=panel()
   val label=text("",15,accent,p,true);val value=text("",26,ink,p);val info=hint("",p)
   val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{progressTintList=android.content.res.ColorStateList.valueOf(accent)}
   add(bar,p,4,9)
   updates.add{s->val a=s.cards[j];label.text=a.name+if(index<0)"     ›" else "";value.text=a.value;info.text=a.summary
    bar.visibility=if(a.progress==null)View.GONE else View.VISIBLE;bar.progress=a.progress?.toInt()?:0}
   if(index<0)p.setOnClickListener{metric=if(j==1)2 else 0;dashboard(j)}
   else{
    if(j<=1)trend(readings)
    val section=panel();val bodyText=text("",16,ink,section);val desc=hint("",section)
    updates.add{s->
     val a=s.cards[j];val bounds=windowManager.currentWindowMetrics.bounds
     bodyText.text=a.details.joinToString("\n\n"){it.first+"\n"+it.second}+if(j==5)"\n\nOkno aplikacji\n${bounds.width()} × ${bounds.height()} px" else ""
     desc.text=a.note
    }
    if(j==2)storage()
    if(j<=1)button("Historia i zapis sesji"){sessions()}
   }
  }
  if(index<0)button("Czujniki  ›"){sensors()}
  snap?.let{s->updates.forEach{it(s)}};tick()
 }
 private fun trend(list:List<Point>){
  val p=panel();text("Przebieg pomiarów",17,ink,p,true)
  val plot=object:View(this){
   val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeWidth=dp(2).toFloat();textSize=dp(12).toFloat()}
   override fun onDraw(c:Canvas){
    val a=list.map{it.values[metric]};val vals=a.filterNotNull();pen.color=accent
    if(vals.size<2){c.drawText("Potrzebne dwa odczyty",4f,dp(40).toFloat(),pen);return}
    val lo=vals.min()-0.1;val hi=vals.max()+0.1;val span=(list.last().t-list.first().t).coerceAtLeast(1)
    val left=dp(65).toFloat();val bottom=height-dp(26).toFloat()
    fun x(k:Int)=left+(width-left-5)*(list[k].t-list.first().t)/span
    fun y(d:Double)=bottom-((d-lo)/(hi-lo)*(bottom-dp(18))).toFloat()
    c.drawText(num(hi),0f,dp(19).toFloat(),pen);c.drawText(num(lo),0f,bottom,pen)
    c.drawText(time(list.first().t,"HH:mm:ss"),0f,height-5f,pen);c.drawText(time(list.last().t,"HH:mm:ss"),width-dp(64).toFloat(),height-5f,pen)
    a.forEachIndexed{k,d->if(d!=null){
     c.drawCircle(x(k),y(d),2f,pen)
     if(k>0&&a[k-1]!=null&&list[k].t-list[k-1].t in 1..15000)c.drawLine(x(k-1),y(a[k-1]!!),x(k),y(d),pen)
    }}
   }
  }
  val read=hint("",p)
  fun draw(){read.text=labels[metric]+"  ·  "+num(list.lastOrNull()?.values?.get(metric))+" • "+list.size+" próbek";plot.contentDescription=read.text;plot.invalidate()}
  strip(p,labels,emptySet()){metric=labels.indexOf(it);draw()}
  add(plot,p,2,148);draw();updates.add{draw()}
 }
 private fun storage(){
  val p=panel();val t=hint("Obliczanie rozmiaru…",p)
  fun refresh(clear:Boolean){
   worker.execute{
    if(clear)cacheDir.listFiles()?.forEach{it.deleteRecursively()}
    fun size(f:File)=num(f.walkTopDown().filter{it.isFile}.sumOf{it.length()}/1048576.0,"MiB",2)
    val value="Dane aplikacji z cache • "+size(dataDir)+"\nCache • "+size(cacheDir)
    runOnUiThread{t.text=value}
   }
  }
  refresh(false);button("Wyczyść własny cache",p){refresh(true)}
 }
 private fun sessions(){
  begin("Historia",{select(tab)})
  val seen=screen;val p=panel();text("Sesja • "+readings.size,20,ink,p)
  hint("Do 360 bieżących pomiarów i 1800 zapisanych lokalnie. Niezapisana sesja może zniknąć po zamknięciu procesu. NA = brak danych.",p)
  val loading=hint("Odczyt historii…",p)
  worker.execute{
   val load=runCatching{history.read()}
   val recovery=history.hasRecovery()
   runOnUiThread{
    if(isDestroyed||seen!=screen)return@runOnUiThread
    val current=load.getOrElse{loading.text="Błąd odczytu. Nie nadpisano historii.";return@runOnUiThread}
    val existing=current.points
    loading.text="Zapisane pomiary: ${existing.size} • uszkodzone wiersze: ${current.damaged}"+if(recovery)" • zachowano kopię uszkodzonego pliku" else ""
    button("Zapisz sesję",p,true){
     val copy=readings.toList();begin("Zapis historii…",{select(tab)})
     val request=screen
     worker.execute{
      val result=runCatching{history.append(copy)}
      runOnUiThread{if(!isDestroyed&&screen==request){say(if(result.isSuccess)"Zapisano historię" else "Błąd zapisu; zachowano poprzednią historię.");sessions()}}
     }
    }
    button("Wyczyść historię i sesję",p){
     ask("Wyczyścić pomiary?","Ustawienia pozostaną bez zmian. Usunięta zostanie również kopia uszkodzonej historii."){
      report="";exportPending=false;val request=screen
      worker.execute{
       val result=runCatching{history.clear()}.getOrDefault(false)
       runOnUiThread{if(!isDestroyed&&screen==request){if(result)readings.clear();say(if(result)"Wyczyszczono" else "Nie udało się usunąć całej historii");sessions()}}
      }
     }
    }
    if(existing.isNotEmpty()){
     trend(existing)
     button("Eksportuj CSV"){save("czas_unix_ms;bateria_proc;temperatura_C;RAM_proc;moc_W\n"+existing.joinToString("\n"){historyLine(it)},"csv")}
     existing.takeLast(15).reversed().forEach{hint(time(it.t,"dd.MM HH:mm:ss")+"  •  "+num(it.values[0],"%")+"  •  "+num(it.values[1],"°C"))}
    }
   }
  }
 }
 private fun tools(){
  begin("Narzędzia")
  val p=panel();text("Testy ręczne",19,ink,p,true)
  button("Kolory ekranu",p){test(false)}
  button("Dotyk i multitouch",p){test(true)}
  button("Czujniki",p){sensors()}
  button("Wibracje • 180 ms",p){runCatching{
   val v=getSystemService(VibratorManager::class.java).defaultVibrator
   if(v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE))else say("Brak wibratora")
  }.onFailure{say(NA)}}
  button("Historia i zapis sesji"){sessions()}
  button("Podgląd raportu",body,true){
   showReport(false)
  }
  button("Oszczędzanie baterii"){open(Settings.ACTION_BATTERY_SAVER_SETTINGS)}
  button("Pamięć urządzenia"){open(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)}
  button("Uprawnienia aplikacji"){open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+packageName))}
 }
 private fun open(s:String,uri:Uri?=null){runCatching{startActivity(Intent(s,uri))}.onFailure{say("Brak ekranu w tej wersji systemu")}}
 private fun showReport(full:Boolean){
  begin("Raport",{tools()});val request=screen
  hint("Pobieranie aktualnego pomiaru…")
  worker.execute{
   val result=runCatching{sample(applicationContext)}
   runOnUiThread{
    if(isDestroyed||request!=screen)return@runOnUiThread
    val value=result.getOrElse{say(NA);tools();return@runOnUiThread}
    begin("Raport",{tools()})
    val report=value.report(full)
    hint("Wiek pomiaru przy otwarciu: "+((System.currentTimeMillis()-value.point.t).coerceAtLeast(0)/1000)+" s. Raport nie zawiera adresów sieciowych.")
    button(if(full)"Pokaż uproszczony" else "Pokaż szczegółowy (model i system)"){showReport(!full)}
    button("Nowy odczyt"){showReport(full)}
    text(report,16,ink,panel())
    row(body,"Zapisz TXT" to {save(report,"txt")},"Udostępnij" to {ask("Udostępnić raport?","Wybrana aplikacja otrzyma tekst raportu."+if(full)" Zawiera dane modelu i systemu." else ""){share(report)}})
   }
  }
 }
 private fun save(s:String,ext:String){
  if(exportPending)return
  report=s;exportPending=true
  runCatching{startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type=if(ext=="csv")"text/csv" else "text/plain";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"SilentMonitor.$ext")},41)}.onFailure{report="";exportPending=false;say(NA)}
 }
 override fun onActivityResult(code:Int,result:Int,data:Intent?){
  super.onActivityResult(code,result,data)
  if(code!=41)return
  val payload=report;val active=exportPending;report="";exportPending=false
  val uri=data?.data
  if(!active||result!=RESULT_OK||uri?.scheme!="content"||payload.isEmpty())return
  say("Zapisywanie…")
  worker.execute{
   val outcome=runCatching{contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use{it.write(payload)}}
   runOnUiThread{if(!isDestroyed)say(if(outcome.isSuccess)"Zapisano" else "Błąd zapisu. W wybranym miejscu mógł pozostać niepełny plik.")}
  }
 }
 private fun sensors(){
  begin("Czujniki",{select(tab)})
  val list=sm.getSensorList(Sensor.TYPE_ALL)
  hint("Wykryte czujniki • "+list.size+". Wybierz jeden, by uruchomić test.")
  for(s in list){
   val p=panel();text(s.name+"  ›",17,accent,p,true);hint(s.stringType+"  •  "+s.vendor,p)
   p.setOnClickListener{
    begin("Test czujnika",{sensors()});sensor=s
    val u=when(s.type){1,9,10->"m/s²";4->"rad/s";2->"µT";5->"lx";6->"hPa";8->"cm";13->"°C";else->"jedn. czujnika"}
    text(s.name,21);hint("Zakres do ${s.maximumRange} $u  •  krok ${s.resolution} $u")
    hint("Porusz telefonem lub zasłoń górną część ekranu. Niektóre czujniki reagują tylko na zmianę.")
    sensorText=text("Oczekiwanie na odczyt",19,accent,panel(),true)
    button("Pauza / Wznów"){if(sensor!=null){sensor=null;sm.unregisterListener(this);sensorText?.text="Pauza"}else{sensor=s;startSensor()}}
    startSensor()
   }
  }
 }
 private fun startSensor(){val s=sensor?:return;last=0;if(live&&!runCatching{sm.registerListener(this,s,200000)}.getOrDefault(false))sensorText?.text=NA}
 override fun onSensorChanged(e:SensorEvent){
  if(sensor!=e.sensor||!live||last!=0L&&e.timestamp-last<interval*1000000L)return
  last=e.timestamp;sensorText?.text=e.values.take(6).joinToString("  ·  "){num(it,"",3)}+"\n"+time(System.currentTimeMillis(),"HH:mm:ss")
 }
 override fun onAccuracyChanged(s:Sensor?,a:Int){}
 private fun test(touch:Boolean){
  begin("Test",{tools()});root.removeAllViews();window.insetsController?.hide(WindowInsets.Type.systemBars())
  val colors=intArrayOf(Color.BLACK,Color.WHITE,Color.RED,Color.GREEN,Color.BLUE);var i=0
  val frame=FrameLayout(this);root.addView(frame,-1,-1)
  val exit=btn(if(touch)"Wyjdź • dotknij ekranu" else "Wyjdź • dotknij tła, by zmienić kolor"){tools()}
  exit.setOnLongClickListener{
   val lp=exit.layoutParams as FrameLayout.LayoutParams
   lp.gravity=(if((lp.gravity and Gravity.VERTICAL_GRAVITY_MASK)==Gravity.TOP)Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
   exit.layoutParams=lp;true
  }
  val surface=object:View(this){
   val points=ArrayDeque<PointF>();val pen=Paint().apply{color=Color.CYAN}
   override fun onDraw(c:Canvas){c.drawColor(colors[i]);points.forEach{c.drawCircle(it.x,it.y,dp(6).toFloat(),pen)}}
   override fun onTouchEvent(e:MotionEvent):Boolean{
    if(touch){for(j in 0 until e.pointerCount)points.addLast(PointF(e.getX(j),e.getY(j)));while(points.size>650)points.removeFirst()
     exit.text="Wyjdź  •  Dotyk: "+when(e.actionMasked){1,3->0;6->e.pointerCount-1;else->e.pointerCount}
    }else if(e.actionMasked==1)i=(i+1)%5
    invalidate();return true
   }
  }
  frame.addView(surface,-1,-1);frame.addView(exit,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{topMargin=dp(12)})
 }
 override fun settings(){
  begin("Ustawienia",{select(tab)})
  val p=panel();theme(p);cycle("rate","Interwał",listOf("2 s","5 s","1 s"),p)
  hint("Pomiary zatrzymują się poza aplikacją. Dla realme i OPPO wybierz 2 lub 5 s, aby ograniczyć liczbę odczytów.",p)
  text("SilentMonitor 1.0-alpha2",18,accent,body,true);hint("Made by Maxi and Dżipiti Kapela");hint("Bez internetu i analityki. Historia pozostaje w telefonie, dopóki jej nie wyeksportujesz. Kotlin • Apache 2.0.")
 }
}
