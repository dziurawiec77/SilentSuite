package com.silentsuite.silentmonitor
import android.app.Activity
import android.content.*
import android.os.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import android.text.InputType
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

fun time(t:Long,pattern:String="dd.MM • HH:mm")=SimpleDateFormat(pattern,Locale.getDefault()).format(Date(t))
open class Base:Activity(){
 val prefs by lazy{getSharedPreferences("prefs",0)}
 val worker=Executors.newSingleThreadExecutor()
 fun pref(k:String,d:String="")=prefs.getString(k,d)?:d
 fun set(k:String,v:String){prefs.edit().putString(k,v).apply()}
 lateinit var root:LinearLayout
 lateinit var body:LinearLayout
 lateinit var scroll:ScrollView
 var bg=0;var ink=0;var accent=0;var muted=0;var card=0;var soft=0
 var tab=0
 var screen=0
 var back:(()->Unit)?=null
 open val tabs=listOf<String>()
 open fun select(i:Int){}
 open fun settings(){}
 fun dp(i:Int)=(resources.displayMetrics.density*i).toInt()
 fun say(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
 override fun onCreate(b:Bundle?){
  super.onCreate(null);window.setDecorFitsSystemWindows(false)
  root=LinearLayout(this).apply{orientation=1}
  root.setOnApplyWindowInsetsListener{v,w->val a=w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout());v.setPadding(a.left,a.top,a.right,a.bottom);w}
  setContentView(root)
 }
 override fun onBackPressed(){back?.invoke()?:if(tab!=0)select(0)else super.onBackPressed()}
 override fun onDestroy(){worker.shutdownNow();super.onDestroy()}
 fun palette(){
  val mode=pref("theme","Systemowy")
  val dark=mode=="AMOLED"||mode=="Ciemny"||mode=="Systemowy"&&(resources.configuration.uiMode and 48)==32
  fun c(a:String,b:String)=Color.parseColor(if(dark)b else a)
  bg=c("#E9EFE6",if(mode=="AMOLED")"#000000" else "#0C1915");ink=c("#132E24","#E1F3E7")
  accent=c("#126044","#92DFB7");muted=c("#476456","#ACC7B7");soft=c("#CBEAD7","#264B3C");card=c("#FAFCF7",if(mode=="AMOLED")"#101411" else "#182D24")
  window.insetsController?.setSystemBarsAppearance(if(dark)0 else 24,24)
 }
 fun shape(color:Int,r:Int=17)=GradientDrawable().apply{setColor(color);cornerRadius=dp(r).toFloat()}
 fun pad(v:View,x:Int,y:Int=x)=v.setPadding(dp(x),dp(y),dp(x),dp(y))
 fun add(v:View,parent:LinearLayout=body,margin:Int=9,h:Int=-2){
  parent.addView(v,LinearLayout.LayoutParams(-1,if(h>0)dp(h) else h).apply{bottomMargin=dp(margin)})
 }
 fun text(s:String,size:Int=15,color:Int=ink,p:LinearLayout=body,bold:Boolean=false)=TextView(this).apply{
  text=s;setTextColor(color);textSize=size.toFloat();setLineSpacing(dp(2).toFloat(),1f);if(bold||size>=20)setTypeface(Typeface.DEFAULT_BOLD)
 }.also{add(it,p,6)}
 fun hint(s:String,p:LinearLayout=body)=text(s,14,muted,p)
 fun panel(p:LinearLayout=body)=LinearLayout(this).apply{orientation=1;background=shape(card,20);pad(this,16,13)}.also{add(it,p,12)}
 fun btn(title:String,on:Boolean=false,size:Int=15,f:()->Unit)=Button(this).apply{
  text=title;isAllCaps=false;textSize=size.toFloat();minimumWidth=0;minWidth=0;minHeight=dp(46)
  background=shape(if(on)accent else soft,15);setTextColor(if(on)bg else accent);pad(this,9,8);setOnClickListener{f()}
 }
 fun button(s:String,p:LinearLayout=body,on:Boolean=false,f:()->Unit)=btn(s,on,15,f).also{add(it,p,7)}
 fun row(p:LinearLayout=body,vararg actions:Pair<String,()->Unit>){
  val line=LinearLayout(this)
  actions.forEach{(s,f)->line.addView(btn(s,false,14,f),LinearLayout.LayoutParams(0,-1,1f).apply{marginEnd=dp(4)})}
  add(line,p,7)
 }
 fun strip(p:LinearLayout=body,values:List<String>,active:Set<String>,choose:(String)->Unit){
  val line=LinearLayout(this)
  values.forEach{s->line.addView(btn(s,s in active,14){choose(s)},LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)})}
  add(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(line)},p)
 }
 fun field(title:String,value:String="",p:LinearLayout=body)=EditText(this).apply{
  hint=title;setText(value);setHintTextColor(muted);setTextColor(ink);textSize=16f;isSingleLine=true;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
  background=shape(bg);pad(this,14);imeOptions=EditorInfo.IME_ACTION_DONE
 }.also{add(it,p)}
 fun cycle(k:String,title:String,opts:List<String>,p:LinearLayout=body,f:()->Unit={}){
  val value=pref(k,opts.first())
  val b=btn("",false,15){}
  b.text="$title  ·  $value  ›";b.setOnClickListener{val v=opts[(opts.indexOf(pref(k,opts.first()))+1)%opts.size];set(k,v);b.text="$title  ·  $v  ›";f()}
  add(b,p,8)
 }
 fun theme(p:LinearLayout)=cycle("theme","Motyw",listOf("Systemowy","Jasny","Ciemny","AMOLED"),p){settings()}
 fun ask(title:String,msg:String,f:()->Unit){android.app.AlertDialog.Builder(this).setTitle(title).setMessage(msg).setNegativeButton("Anuluj",null).setPositiveButton("Potwierdź"){_,_->f()}.show()}
 fun page(title:String,up:(()->Unit)?=null){
  screen++;back=up;palette()
  currentFocus?.let{getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0)}
  root.removeAllViews();root.setBackgroundColor(bg)
  val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;pad(this,14,9)}
  if(up==null)header.addView(ImageView(this).apply{setImageDrawable(applicationInfo.loadIcon(packageManager))},dp(36),dp(36))
  else header.addView(btn("‹",false,22,up).apply{contentDescription="Wróć"},dp(48),dp(48))
  header.addView(TextView(this).apply{text=title;textSize=22f;setTextColor(ink);typeface=Typeface.DEFAULT_BOLD;pad(this,9,0)},LinearLayout.LayoutParams(0,-2,1f))
  if(up==null)header.addView(btn("⚙",false,20){settings()}.apply{contentDescription="Ustawienia"},dp(48),dp(48))
  root.addView(header,-1,-2)
  body=LinearLayout(this).apply{orientation=1;pad(this,14,8)}
  scroll=ScrollView(this).apply{addView(body)}
  root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
  if(up==null){
   val nav=LinearLayout(this).apply{setBackgroundColor(card);pad(this,5,7)}
   tabs.forEachIndexed{i,t->nav.addView(btn(t,i==tab,12){select(i)}.apply{pad(this,1,9);isSelected=i==tab},LinearLayout.LayoutParams(0,-1,if(t=="Aktualności"||t=="Narzędzia")1.24f else 1f).apply{marginEnd=dp(3)})}
   root.addView(nav,-1,-2)
  }
 }
 fun share(s:String){runCatching{startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,s)},"Udostępnij"))}.onFailure{say("Brak aplikacji do udostępniania")}}
}
