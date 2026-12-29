package sg.check

import android.app.*
import android.content.*
import android.media.MediaPlayer
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import android.util.Log
import java.io.File

/**
 * Optional second run on the disposable emulator immediately after sg.check.Check.
 * Requires the files created by device/clips in the test APK only.
 */
class Playback:Check(){
 private fun get(name:String):Any?=a.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(a)
 private fun waitUi(title:String,test:()->Boolean){
  for(k in 0..360){
   var match=false
   var thrown:Throwable?=null
   runOnMainSync{
    try{match=test()}catch(t:Throwable){thrown=t}
   }
   if(thrown!=null)throw thrown!!
   if(match){Log.i("SGPLAY","PASS $title");return}
   Thread.sleep(500)
  }
  error("timeout $title")
 }
 private fun create(name:String,video:Boolean):Uri{
  val resolver=a.contentResolver
  val col=if(video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
  val uri=resolver.insert(col, ContentValues().apply{
   put("_display_name",name)
   put("mime_type",if(video)"video/mp4" else "audio/mp4")
   put("is_pending",1)
  })!!
  context.assets.open(if(video)"chart.mp4" else "silence.m4a").use{input->
   resolver.openOutputStream(uri)!!.use{check(input.copyTo(it)>0)}
  }
  check(resolver.update(uri,ContentValues().apply{put("is_pending",0)},null,null)==1)
  return uri
 }
 private fun playOne(name:String,video:Boolean){
  step(name){
   val title=views().filterIsInstance<TextView>().first{it.text.toString()==name}
   (title.parent as View).performClick()
  }
  step("Odtwórz  /  Pauza")
  var player:MediaPlayer?=null
  waitUi("prepared $name"){
   player=get("player") as? MediaPlayer
   get("prepared")==true && player!=null && player!!.duration>20000
  }
  val p=player!!
  runOnMainSync{if(!p.isPlaying)press("Odtwórz  /  Pauza")}
  waitUi("playing $name"){
   p.isPlaying && p.currentPosition>0 && (!video || p.videoWidth==176 && p.videoHeight==144)
  }
  runOnMainSync{press("Odtwórz  /  Pauza")}
  waitUi("paused $name"){!p.isPlaying}
  runOnMainSync{press("Odtwórz  /  Pauza")}
  waitUi("resumed $name"){p.isPlaying}
  step("‹   Wróć"){press("‹   Wróć")}
  waitUi("released $name"){get("player")==null && ! (get("prepared") as Boolean)}
 }
 override fun onStart(){
  val b=Bundle()
  try{
   check(Build.FINGERPRINT.contains("generic") || Build.HARDWARE in listOf("ranchu","goldfish"))
   check(File(targetContext.noBackupFilesDir,"safe").isDirectory)
   check(context.assets.list("")!!.toList().containsAll(listOf("silence.m4a","chart.mp4")))
   a=startActivitySync(Intent(Intent.ACTION_MAIN).setClassName("pl.silentgallery.beta1","pl.silentgallery.test.Main").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
   step("Odblokuj"){
    views().filterIsInstance<EditText>().first().setText("nowa-fraza-test-2026")
    press("Odblokuj")
   }
   step("SG-A.jpg")
   step("SG-B.jpg")
   step("Wszystkie zdjęcia"){
    check(views().filterIsInstance<TextView>().any{it.text.contains("Import zachowuje oryginały.")})
   }
   Log.i("SGPLAY","PASS cold restart, saved gallery and password")
   val id=SystemClock.elapsedRealtime().toString()
   val video="SG-$id.mp4"
   val audio="SG-$id.m4a"
   val items=mutableListOf<Uri>()
   try{
    items.add(create(video,true))
    items.add(create(audio,false))
    step("Wszystkie zdjęcia"){
     val result=Intent().apply{clipData=ClipData.newRawUri("test",items[0]).apply{addItem(ClipData.Item(items[1]))}}
     a.javaClass.getDeclaredMethod("onActivityResult",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Intent::class.java).apply{isAccessible=true}.invoke(a,1,Activity.RESULT_OK,result)
    }
    step(video)
    step(audio)
   }finally{
    for(uri in items)check(a.contentResolver.delete(uri,null,null)==1)
   }
   playOne(video,true)
   playOne(audio,false)
   step("Zablokuj"){press("Zablokuj")}
   step("Odblokuj")
   b.putString("result","PASS SG MEDIA");finish(-1,b)
  }catch(t:Throwable){b.putString("error",t.stackTraceToString());finish(1,b)}
 }
}
