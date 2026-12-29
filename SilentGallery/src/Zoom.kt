package pl.silentgallery.test

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.ImageView
import kotlin.math.*

class Zoom(ctx:Context,val move:(Int)->Unit,val toggle:()->Unit):ImageView(ctx){
 private var zoom=1f
 private var dx=0f
 private var dy=0f
 private var lastX=0f
 private var lastY=0f
 private var sx=0f
 private var sy=0f
 private var multiple=false
 private val density=resources.displayMetrics.density
 init { scaleType=ScaleType.MATRIX;isClickable=true }
 private fun render(){
  val d=drawable?:return
  val w=d.intrinsicWidth.toFloat();val h=d.intrinsicHeight.toFloat()
  if(w<=0||h<=0||width==0||height==0)return
  val scale=min(width/w,height/h)*zoom
  val mx=max(0f,(w*scale-width)/2);val my=max(0f,(h*scale-height)/2)
  dx=dx.coerceIn(-mx,mx);dy=dy.coerceIn(-my,my)
  imageMatrix=Matrix().apply{setScale(scale,scale);postTranslate((width-w*scale)/2+dx,(height-h*scale)/2+dy)}
 }
 override fun setImageBitmap(b:Bitmap?){super.setImageBitmap(b);render()}
 override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){super.onSizeChanged(w,h,ow,oh);render()}
 private fun scaleAt(factor:Float,x:Float,y:Float){
  val z=(zoom*factor).coerceIn(1f,6f)
  dx+=(x-width/2f-dx)*(1-z/zoom);dy+=(y-height/2f-dy)*(1-z/zoom)
  zoom=z;render()
 }
 private val pinch=ScaleGestureDetector(ctx,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
  override fun onScale(d:ScaleGestureDetector):Boolean{scaleAt(d.scaleFactor,d.focusX,d.focusY);return true}
 }).apply{isQuickScaleEnabled=false}
 private val taps=GestureDetector(ctx,object:GestureDetector.SimpleOnGestureListener(){
  override fun onDown(e:MotionEvent)=true
  override fun onDoubleTap(e:MotionEvent):Boolean{scaleAt(if(zoom>1f)1f/zoom else 2.5f,e.x,e.y);return true}
  override fun onSingleTapConfirmed(e:MotionEvent):Boolean=performClick()
 })
 override fun performClick():Boolean{super.performClick();toggle();return true}
 override fun onTouchEvent(e:MotionEvent):Boolean{
  pinch.onTouchEvent(e);taps.onTouchEvent(e)
  when(e.actionMasked){
   MotionEvent.ACTION_DOWN->{multiple=false;sx=e.x;sy=e.y}
   MotionEvent.ACTION_POINTER_DOWN->multiple=true
   MotionEvent.ACTION_POINTER_UP->{
    val k=if(e.actionIndex==0)1 else 0
    lastX=e.getX(k);lastY=e.getY(k);return true
   }
   MotionEvent.ACTION_MOVE->if(zoom>1f&&e.pointerCount==1){dx+=e.x-lastX;dy+=e.y-lastY;render()}
   MotionEvent.ACTION_UP->if(!multiple&&zoom==1f){
    val step=direction(e.x-sx,e.y-sy,(42*density).toInt())
    if(step!=0)move(step)
   }
  }
  lastX=e.x;lastY=e.y;return true
 }
}
