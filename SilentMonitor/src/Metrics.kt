package com.silentsuite.silentmonitor
import android.app.*
import android.content.*
import android.os.*
import android.net.*
import android.net.wifi.WifiInfo
import android.view.Display
import android.hardware.display.DisplayManager
import java.util.Locale
import java.io.File

const val NA="Niedostępne"
fun num(v:Number?,unit:String="",n:Int=1)=if(v==null)NA else String.format(Locale.forLanguageTag("pl"),"%."+n+"f",v.toDouble())+" "+unit
fun gib(v:Long?)=num(v?.div(1073741824.0),"GiB",2)
fun deg(v:Int?)=v?.takeIf{it in -600..1200}?.div(10.0)
fun ma(v:Long?)=v?.takeIf{it in -30000000L..30000000L}?.div(1000.0)
fun volts(v:Int?)=v?.takeIf{it in 1000..15000}?.div(1000.0)
fun watts(m:Double?,v:Double?)=if(m==null||v==null)null else m*v/1000
fun String.valid()=takeUnless{it.isBlank()||it.equals("unknown",true)}?:NA
data class Point(val t:Long,val values:List<Double?>)
data class Card(val name:String,val value:String,val summary:String,val details:List<Pair<String,String>>,val note:String,val progress:Double?=null)
data class Sample(val point:Point,val cards:List<Card>){
 // Explicit allowlist, independent of translated card names.
 fun report()=report(false)
 fun report(full:Boolean):String{
  val permitted=setOf("Poziom","Stan","Zasilanie","Temperatura baterii","Napięcie","Prąd chwilowy","Prąd średni","Moc baterii ≈","Pozostały ładunek","Pozostała energia","Stan wg systemu","Liczba cykli","Ograniczenia termiczne","Całkowita","Dostępna","Wykorzystanie ≈","Próg niskiej pamięci","Wolumin danych","Zajęte","Wolne","Dostępne aplikacji","Odświeżanie","HDR")
  val device=setOf("Producent","Marka","Model","Android","API","Poprawka zabezpieczeń","Kompilacja","SoC","Producent SoC","ABI","Procesory logiczne dostępne aplikacji","Od uruchomienia","Aktywny tryb","Tryby","Gęstość logiczna")
  return "SilentMonitor 1.0-alpha2\n"+time(point.t,"dd.MM.yyyy HH:mm:ss")+"\n"+cards.flatMap{it.details}.filter{it.first in permitted||(full&&it.first in device)}.joinToString("\n"){(k,v)->"$k — $v"}
 }
}
fun sample(ctx:Context):Sample{
 val now=System.currentTimeMillis()
 val b=runCatching{ctx.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))}.getOrNull()
 fun get(k:String)=b?.getIntExtra(k,Int.MIN_VALUE)?.takeUnless{it==Int.MIN_VALUE}
 val scale=get("scale")?.takeIf{it>0}
 val level=scale?.let{s->get("level")?.takeIf{it in 0..s}?.let{it*100.0/s}}
 val temp=deg(get("temperature"));val v=volts(get("voltage"))
 fun prop(id:Int)=runCatching{ctx.getSystemService(BatteryManager::class.java).getLongProperty(id)}.getOrNull()?.takeUnless{it==Long.MIN_VALUE||it==Int.MIN_VALUE.toLong()}
 val current=ma(prop(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
 val avg=ma(prop(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE));val w=watts(current,v)
 val state=when(get("status")){2->"Ładowanie";3->"Rozładowywanie";4->"Bez ładowania";5->"Pełna";else->NA}
 val plug=when(get("plugged")){0->"Odłączone";1->"Sieciowe";2->"USB";4->"Bezprzewodowe";8->"Stacja dokująca";else->NA}
 val health=when(get("health")){2->"Dobry";3->"Przegrzanie";4->"Niesprawna";5->"Za wysokie napięcie";6->"Błąd";7->"Zbyt zimna";else->NA}
 val cycles=if(Build.VERSION.SDK_INT>=34)get(BatteryManager.EXTRA_CYCLE_COUNT)?.takeIf{it>=0} else null
 val thermal=runCatching{listOf("Bez ograniczeń","Lekkie","Umiarkowane","Znaczne","Krytyczne","Awaryjne","Wyłączanie").getOrNull(ctx.getSystemService(PowerManager::class.java).currentThermalStatus)}.getOrNull()?:NA
 val battery=Card("Bateria",num(level,"%",0),state+"  ·  "+num(temp,"°C")+"\nTermika systemu • "+thermal,listOf(
 "Poziom" to num(level,"%",0),"Stan" to state,"Zasilanie" to plug,"Temperatura baterii" to num(temp,"°C"),"Napięcie" to num(v,"V",3),
 "Prąd chwilowy" to num(current,"mA"),"Prąd średni" to num(avg,"mA"),"Moc baterii ≈" to num(w,"W",2),
 "Pozostały ładunek" to num(prop(1)?.takeIf{it>0}?.div(1000.0),"mAh"),
 "Pozostała energia" to num(prop(5)?.takeIf{it>0}?.div(1e9),"Wh",2),
 "Stan wg systemu" to health,"Liczba cykli" to (cycles?.toString()?:NA),"Ograniczenia termiczne" to thermal),
 "Dodatni prąd oznacza według Androida ładowanie. Moc to przybliżony iloczyn prądu i napięcia po stronie baterii. Nie pokazuje mocy ładowarki SUPERVOOC. OPPO i realme mogą ograniczać odczyty. Stan baterii nie określa procentu zużycia.",level)
 val mem=runCatching{ActivityManager.MemoryInfo().also{ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it)}}.getOrNull()
 val used=mem?.takeIf{it.totalMem>0&&it.availMem in 0..it.totalMem}?.let{100.0*(1-it.availMem.toDouble()/it.totalMem)}
 val ram=Card("Pamięć RAM",num(used,"%",0),"Dostępne "+gib(mem?.availMem),listOf("Całkowita" to gib(mem?.totalMem),"Dostępna" to gib(mem?.availMem),"Wykorzystanie ≈" to num(used,"%"),"Próg niskiej pamięci" to gib(mem?.threshold)),"Wykorzystanie = 100% × (1 − dostępna RAM / całkowita RAM). Wysokie wykorzystanie samo w sobie nie świadczy o awarii. Wynik nie obejmuje reklamowanego rozszerzenia RAM na dysku.",used)
 val stat=runCatching{StatFs(ctx.filesDir.absolutePath)}.getOrNull()
 val total=stat?.totalBytes?.takeIf{it>0};val taken=total?.minus(stat.freeBytes)
 val volumes=runCatching{ctx.getExternalFilesDirs(null).filterNotNull().mapIndexedNotNull{j,f->runCatching{"Wolumin "+(j+1)+" • dostępne" to gib(StatFs(f.absolutePath).availableBytes)}.getOrNull()}}.getOrDefault(emptyList())
 val disk=Card("Pamięć urządzenia",gib(taken),"Zajęte z "+gib(total),listOf("Wolumin danych" to gib(total),"Zajęte" to gib(taken),"Wolne" to gib(stat?.freeBytes),"Dostępne aplikacji" to gib(stat?.availableBytes))+volumes,"1 GiB = 1 073 741 824 bajty. Zajęte to pojemność minus wolne bloki. Woluminy mogą współdzielić nośnik.",if(total!=null&&taken!=null)taken.toDouble()*100/total else null)
 val sec=SystemClock.elapsedRealtime()/1000
 val up="${sec/86400} d  ${sec/3600%24} godz.  ${sec/60%60} min"
 val system=Card("Sprzęt i system",Build.MODEL.valid(),Build.MANUFACTURER+"  ·  Android "+Build.VERSION.RELEASE,listOf(
 "Producent" to Build.MANUFACTURER.valid(),"Marka" to Build.BRAND.valid(),"Model" to Build.MODEL.valid(),"Android" to Build.VERSION.RELEASE,"API" to Build.VERSION.SDK_INT.toString(),"Poprawka zabezpieczeń" to Build.VERSION.SECURITY_PATCH.valid(),"Kompilacja" to Build.DISPLAY.valid(),"SoC" to Build.SOC_MODEL.valid(),"Producent SoC" to Build.SOC_MANUFACTURER.valid(),"ABI" to Build.SUPPORTED_ABIS.joinToString(),"Procesory logiczne dostępne aplikacji" to Runtime.getRuntime().availableProcessors().toString(),"Użycie, temperatura i zegary CPU" to "Brak wiarygodnego odczytu w tym trybie","Od uruchomienia" to up),"Deklaracje urządzenia. Liczba dostępnych procesorów może zależeć od trybu zasilania.")
 val net=runCatching{
  val cm=ctx.getSystemService(ConnectivityManager::class.java)
  val network=cm.activeNetwork;val caps=cm.getNetworkCapabilities(network)
  val kind=when{network==null->"Brak połączenia";caps==null->NA;caps.hasTransport(4)->"VPN";caps.hasTransport(1)->"Wi-Fi";caps.hasTransport(0)->"Komórkowa";caps.hasTransport(3)->"Ethernet";else->"Inna sieć"}
  val wifi=caps?.transportInfo as? WifiInfo
  val status=if(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true)"Internet potwierdzony" else "Brak potwierdzenia internetu"
  val ip=cm.getLinkProperties(network)?.linkAddresses?.mapNotNull{it.address.hostAddress}?.joinToString("\n")?.valid()?:NA
  Card("Sieć",kind,status,listOf("Połączenie" to kind,"Weryfikacja systemowa" to status,"Lokalne adresy" to ip,"Częstotliwość" to num(wifi?.frequency?.takeIf{it>0},"MHz",0),"Łącze Wi-Fi" to num(wifi?.linkSpeed?.takeIf{it>0},"Mb/s",0)),"Android ocenia dostęp do internetu. Aplikacja nie wykonuje sond. Szybkość łącza nie jest pomiarem transferu.")
 }.getOrElse{Card("Sieć",NA,"Brak danych systemowych",emptyList(),"System nie zwrócił danych.")}
 val screen=runCatching{
  val d=ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)!!
  val mode=d.mode;val size="${mode.physicalWidth} × ${mode.physicalHeight} px"
  Card("Ekran",num(d.refreshRate,"Hz"),size,listOf("Aktywny tryb" to size,"Odświeżanie" to num(d.refreshRate,"Hz"),"Tryby" to d.supportedModes.map{"${it.physicalWidth} × ${it.physicalHeight} • ${num(it.refreshRate,"Hz")}"}.distinct().joinToString("\n"),"Gęstość logiczna" to "${ctx.resources.displayMetrics.densityDpi} dpi","HDR" to if(d.isHdr)"Tak" else "Nie"),"Deklaracje systemu. Częstotliwość może zmieniać się w trakcie użytkowania.")
 }.getOrElse{Card("Ekran",NA,NA,emptyList(),NA)}
 return Sample(Point(now,listOf(level,temp,used,w)),listOf(battery,ram,disk,net,system,screen))
}
