package sg.check
import android.app.*
import android.content.*
import android.os.*
import android.widget.*
import android.view.*
open class Check:Instrumentation(){
 override fun onCreate(args:Bundle?){super.onCreate(args);start()}
 lateinit var a:Activity
 fun views(v:View=a.window.decorView):List<View>{
  val out=mutableListOf(v)
  if(v is ViewGroup)for(j in 0 until v.childCount)out.addAll(views(v.getChildAt(j)))
  return out
 }
 fun step(title:String,action:()->Unit={}){
  for(n in 1..480){
   var found=false
   var fail:Throwable?=null
   runOnMainSync{
    try{
     if(views().any{it is TextView && it.text.toString()==title}){
      found=true;action()
     }
    }catch(t:Throwable){fail=t}
   }
   if(fail!=null)throw fail!!
   if(found){android.util.Log.i("SGTEST","PASS $title");return}
   Thread.sleep(500)
  }
  error("timeout $title")
 }
 fun press(t:String){views().filterIsInstance<Button>().first{it.text.toString()==t}.performClick()}
 fun pinch(img:ImageView){
  val initial=FloatArray(9)
  img.imageMatrix.getValues(initial)
  val start=SystemClock.uptimeMillis()
  val props=Array(2){j->MotionEvent.PointerProperties().apply{id=j;toolType=MotionEvent.TOOL_TYPE_FINGER}}
  fun event(t:Long,action:Int,r:Float,n:Int=2){
   val points=Array(n){j->MotionEvent.PointerCoords().apply{x=220f+if(j==0)-r else r;y=260f;pressure=1f;size=1f}}
   val e=MotionEvent.obtain(start,start+t,action,n,props,points,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
   img.dispatchTouchEvent(e);e.recycle()
  }
  event(0,0,55f,1);event(15,261,55f);event(30,2,100f);event(50,2,150f);event(70,2,196f)
  val scaled=FloatArray(9);img.imageMatrix.getValues(scaled)
  event(90,2,90f);event(110,2,40f);event(120,262,40f);event(140,1,40f,1)
  check(scaled[0]>initial[0]){"pinch zoom did not increase scale"}
  android.util.Log.i("SGTEST","PASS pinch")
  // Some devices stop tracking a pinch before the image has returned to 1x.
  // Swiping then pans the image. Use the same double tap as a user to fit it.
  val fit=FloatArray(9)
  img.imageMatrix.getValues(fit)
  if(fit[0]>initial[0]+0.0001f){
   fun tap(time:Long){
    for(action in intArrayOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
     val e=MotionEvent.obtain(time,time+if(action==MotionEvent.ACTION_UP)25 else 0,action,img.width/2f,img.height/2f,0)
     img.dispatchTouchEvent(e);e.recycle()
    }
   }
   tap(start+600L);tap(start+730L)
   img.imageMatrix.getValues(fit)
   android.util.Log.i("SGTEST","Double tap after zoom")
  }
  check(kotlin.math.abs(fit[0]-initial[0])<0.0001f){"image is not fitted before horizontal swipe"}
  android.util.Log.i("SGTEST","PASS fit before swipe")
 }
 override fun onStart(){
  val b=Bundle()
  try{
   check(Build.FINGERPRINT.contains("generic") || Build.HARDWARE in listOf("ranchu","goldfish")){"Use an empty test emulator"}
   check(!java.io.File(targetContext.noBackupFilesDir,"safe").exists()){"Existing vault, stopped"}
   a=startActivitySync(Intent(Intent.ACTION_MAIN).setClassName("pl.silentgallery.beta1","pl.silentgallery.test.Main").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
   step("Utwórz"){
    check((a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)!=0)
    views().filterIsInstance<EditText>().forEach{
     check(it.transformationMethod is android.text.method.PasswordTransformationMethod)
     it.setText("test-only-12345")
    }
    press("Utwórz")
   }
   step("Notatki"){press("Notatki")}
   step("＋  Nowa notatka"){press("＋  Nowa notatka")}
   step("Nowa notatka"){
    val fields=views().filterIsInstance<EditText>()
    fields[0].setText("Próba");fields[1].setText("Łódź 123")
    press("Zapisz")
   }
   step("Próba\nŁódź 123"){press("Próba\nŁódź 123")}
   step("Edytuj notatkę"){
    views().filterIsInstance<EditText>().last().setText("Zmiana")
    press("Zapisz")
   }
   step("Próba\nZmiana"){press("Zablokuj")}
   step("Odblokuj"){
    views().filterIsInstance<EditText>().first().setText("test-only-12345")
    press("Odblokuj")
   }
   step("Notatki"){press("Notatki")}
   step("Próba\nZmiana"){press("Próba\nZmiana")}
   step("Usuń notatkę"){press("Usuń notatkę")}
   step("Tak, usuń"){press("Tak, usuń")}
   step("Tu pojawią się Twoje zaszyfrowane notatki."){press("Wszystkie zdjęcia")}
   step("Sortuj  ·  Najnowszy import"){press("Sortuj  ·  Najnowszy import")}
   step("Nazwa A–Z"){press("Nazwa A–Z")}
   step("Sortuj  ·  Nazwa A–Z"){press("Ustawienia")}
   step("Usuń oryginały po imporcie  ·  Nie"){press("Usuń oryginały po imporcie  ·  Nie")}
   step("Usuń oryginały po imporcie  ·  Tak"){press("Usuń oryginały po imporcie  ·  Tak")}
   step("Usuń oryginały po imporcie  ·  Nie"){press("‹   Wróć")}
   val resolver=a.contentResolver
   val photos=listOf("A","B").map{letter->
    val uri=resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
     put("_display_name","SG-$letter.jpg");put("mime_type","image/jpeg")
    })!!
    val bmp=android.graphics.Bitmap.createBitmap(320,210,android.graphics.Bitmap.Config.ARGB_8888)
    bmp.eraseColor(if(letter=="A")android.graphics.Color.RED else android.graphics.Color.GREEN)
    resolver.openOutputStream(uri)!!.use{check(bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it))}
    resolver.openFileDescriptor(uri,"rw")!!.use{
     android.media.ExifInterface(it.fileDescriptor).apply{setAttribute("Model","SGtest");saveAttributes()}
    }
    uri
   }
   step("Wszystkie zdjęcia"){
    val intent=Intent().apply{clipData=ClipData.newRawUri("test",photos[0]).apply{addItem(ClipData.Item(photos[1]))}}
    a.javaClass.getDeclaredMethod("onActivityResult",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Intent::class.java).apply{isAccessible=true}.invoke(a,1,Activity.RESULT_OK,intent)
   }
   step("SG-A.jpg"){
    val img=views().filterIsInstance<ImageView>().first{it.contentDescription=="SG-A.jpg"}
    (img.parent as View).performClick()
   }
   step("1 / 2")
   var ready=false
   for(k in 0..180){
    runOnMainSync{
     val img=views().filterIsInstance<ImageView>().first()
     ready=img.drawable is android.graphics.drawable.BitmapDrawable && img.width>0
     if(ready){
      pinch(img)
      val t=SystemClock.uptimeMillis()
      fun touch(dt:Long,action:Int,x:Float){
       val e=MotionEvent.obtain(t,t+dt,action,x,200f,0)
       img.dispatchTouchEvent(e);e.recycle()
      }
      touch(0,0,350f);touch(30,2,190f);touch(60,1,50f)
     }
    }
    if(ready)break
    Thread.sleep(500)
   }
   check(ready)
   step("2 / 2"){press("Opcje")}
   step("Informacje o zdjęciu")
   var exif=false
   for(k in 0..120){
    runOnMainSync{exif=views().filterIsInstance<TextView>().any{it.text.contains("SGtest")}}
    if(exif)break
    Thread.sleep(500)
   }
   check(exif)
   android.util.Log.i("SGTEST","PASS EXIF")
   step("‹   Wróć"){press("‹   Wróć")}
   step("‹  Wróć"){press("‹  Wróć")}
   for(uri in photos)check(resolver.delete(uri,null,null)==1)
   step("Zablokuj"){press("Zablokuj")}
   step("Odblokuj"){
    views().filterIsInstance<EditText>().first().setText("test-only-12345")
    press("Odblokuj")
   }
   step("Ustawienia"){press("Ustawienia")}
   step("Motyw  ·  Systemowy"){press("Motyw  ·  Systemowy")}
   step("Ustawienia"){press("Ustawienia")}
   step("Motyw  ·  Jasny"){press("Motyw  ·  Jasny")}
   step("Zablokuj"){press("Zablokuj")}
   step("Motyw  ·  Ciemny")
   step("Odblokuj"){
    views().filterIsInstance<EditText>().first().setText("test-only-12345")
    press("Odblokuj")
   }
   step("Ustawienia"){press("Ustawienia")}
   step("Zmień hasło"){press("Zmień hasło")}
   step("Zapisz nowe hasło"){
    val input=views().filterIsInstance<EditText>()
    input[0].setText("test-only-12345")
    input[1].setText("nowa-fraza-test-2026")
    input[2].setText("nowa-fraza-test-2026")
    press("Zapisz nowe hasło")
   }
   step("Odblokuj"){
    views().filterIsInstance<EditText>().first().setText("nowa-fraza-test-2026")
    press("Odblokuj")
   }
   step("SG-A.jpg")
   step("SG-B.jpg")
   step("Zablokuj"){press("Zablokuj")}
   b.putString("result","PASS SG");finish(-1,b)
  }catch(t:Throwable){b.putString("error",t.stackTraceToString());finish(1,b)}
 }
}
