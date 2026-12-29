package sg.check

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * For a disposable AOSP emulator only, immediately after Check. The installed app
 * opens the system file picker and receives its own activity result. No callback
 * is injected here. All file selections use a unique, newly-created test photo.
 */
class Picker:Check(){
 private fun report(s:String)=Log.i("SGPICK",s)
 private var lastScreen=""
 private fun waitFor(title:String,seconds:Int=75, ready:()->Boolean){
  val end=SystemClock.elapsedRealtime()+seconds*1000L
  while(SystemClock.elapsedRealtime()<end){
   if(ready()){report("PASS $title");return}
   Thread.sleep(350)
  }
  error("timeout $title ($lastScreen)")
 }
 private fun ui(block:()->Boolean):Boolean{
  var result=false
  var failure:Throwable?=null
  runOnMainSync{try{result=block()}catch(t:Throwable){failure=t}}
  failure?.let{throw it}
  return result
 }
 private fun nodesOf(root:AccessibilityNodeInfo):List<AccessibilityNodeInfo>{
  val nodes=mutableListOf(root)
  var idx=0
  while(idx<nodes.size && nodes.size<350){
   val n=nodes[idx++]
   for(i in 0 until n.childCount)n.getChild(i)?.let{nodes.add(it)}
  }
  return nodes
 }
 private fun docs():List<AccessibilityNodeInfo>{
  val root=uiAutomation.rootInActiveWindow ?: return emptyList()
  val owner=root.packageName?.toString().orEmpty()
  if(owner!="com.android.documentsui" && owner!="com.google.android.documentsui")return emptyList()
  val list=nodesOf(root)
  val summary=list.mapNotNull{it.viewIdResourceName?.substringAfterLast('/')}.distinct().joinToString(",").take(180)
  if(summary!=lastScreen){lastScreen=summary;report("system picker $owner $summary")}
  return list
 }
 private fun click(node:AccessibilityNodeInfo):Boolean{
  var n:AccessibilityNodeInfo?=node
  repeat(7){
   val item=n?:return false
   if(item.isVisibleToUser && item.isEnabled && item.isClickable && item.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true
   n=item.parent
  }
  return false
 }
 private fun returned()=ui{
  !a.isDestroyed && a.hasWindowFocus() &&
    !a.javaClass.getDeclaredField("picking").apply{isAccessible=true}.getBoolean(a)
 }
 private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(Locale.ROOT,it)}
 private fun make(name:String):Uri{
  val cr=a.contentResolver
  val uri=cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
   put("_display_name",name);put("mime_type","image/jpeg");put("relative_path","Pictures/PickerTest")
   put("is_pending",1)
  })!!
  val bitmap=Bitmap.createBitmap(176,124,Bitmap.Config.ARGB_8888)
  bitmap.eraseColor(0xff219b87.toInt())
  cr.openOutputStream(uri)!!.use{check(bitmap.compress(Bitmap.CompressFormat.JPEG,92,it))}
  bitmap.recycle()
  check(cr.update(uri,ContentValues().apply{put("is_pending",0)},null,null)==1)
  return uri
 }
 override fun onStart(){
  val result=Bundle()
  try{
   check(Build.HARDWARE in listOf("ranchu","goldfish") && Build.FINGERPRINT.contains("sdk_phone")){"Dedicated AOSP test emulator required"}
   check(File(targetContext.noBackupFilesDir,"safe").isDirectory)
   a=startActivitySync(Intent(Intent.ACTION_MAIN).setClassName("pl.silentgallery.beta1","pl.silentgallery.test.Main").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
   step("Odblokuj"){
    views().filterIsInstance<EditText>().first().setText("nowa-fraza-test-2026")
    press("Odblokuj")
   }
   step("SG-A.jpg");step("SG-B.jpg")
   step("Wszystkie zdjęcia"){check(views().filterIsInstance<TextView>().any{it.text.contains("Import zachowuje oryginały.")})}
   val name="Pick"+SystemClock.elapsedRealtime()+".jpg"
   val uri=make(name)
   val cr=a.contentResolver
   try{
    val sha=cr.openInputStream(uri)!!.use{digest(it.readBytes())}
    report("SOURCE $name $sha")
    uiAutomation.serviceInfo=uiAutomation.serviceInfo.apply{
     flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
    }
    step("＋  Dodaj pliki"){press("＋  Dodaj pliki")}
    waitFor("system picker opened"){docs().isNotEmpty()}
    check(uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
    waitFor("cancelled, no photo added"){returned() && ui{views().any{it is TextView && it.text.toString()=="SG-A.jpg"} && views().none{it is TextView && it.text.toString()==name}}}
    step("＋  Dodaj pliki"){press("＋  Dodaj pliki")}
    waitFor("selected own JPEG in DocumentsUI"){
     val row=docs().firstOrNull{
      val desc=it.contentDescription?.toString().orEmpty()
      it.text?.toString()==name || desc==name || desc.startsWith("$name,") || desc.startsWith("$name\n")
     } ?:return@waitFor false
     click(row)
    }
    var confirmed=false
    waitFor("returned to gallery"){
     if(returned())true
     else{
      if(!confirmed)docs().firstOrNull{it.className=="android.widget.Button" && it.text?.toString()?.lowercase(Locale.ROOT) in listOf("open","select","otwórz","wybierz")}?.let{confirmed=click(it)}
      false
     }
    }
    waitFor("new JPEG thumbnail"){
     ui{views().filterIsInstance<ImageView>().any{it.contentDescription==name && it.drawable is BitmapDrawable}}
    }
    check(cr.openInputStream(uri)!!.use{digest(it.readBytes())}==sha)
    report("PASS original retained byte for byte")
    step("Zablokuj"){press("Zablokuj")}
    step("Odblokuj")
    result.putString("result","PASS SG PICKER")
   }finally{
    check(cr.delete(uri,null,null)==1)
   }
   finish(-1,result)
  }catch(t:Throwable){result.putString("error",t.stackTraceToString());finish(1,result)}
 }
}
