import org.robolectric.*;
import org.robolectric.annotation.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import android.view.*;
import android.widget.*;
import android.os.*;
import android.app.*;
import java.util.*;
import pl.silentgallery.test.Main;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35,37})
public class Suite {
 Main a;
 org.robolectric.android.controller.ActivityController<Main> lifecycle;
 void launch(){
  lifecycle=Robolectric.buildActivity(Main.class).setup();
  a=lifecycle.get();
  assertEquals(37,a.getApplicationInfo().targetSdkVersion);
  assertEquals("pl.silentgallery.beta1",a.getPackageName());
  assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
 }
 @After public void close(){
  if(lifecycle!=null){lifecycle.pause().stop().destroy();lifecycle=null;}
 }
 void create()throws Exception{
  launch();fill("Testing-only-2026","Testing-only-2026");click("Utwórz");find("Zablokuj");
 }
 void result(int code,int result,android.content.Intent data)throws Exception{
  var m=Main.class.getDeclaredMethod("onActivityResult",int.class,int.class,android.content.Intent.class);
  m.setAccessible(true);m.invoke(a,code,result,data);
 }
 List<TextView> all(View v){
  List<TextView> l=new ArrayList<>();
  if(v instanceof TextView t)l.add(t);
  if(v instanceof ViewGroup g)for(int j=0;j<g.getChildCount();j++)l.addAll(all(g.getChildAt(j)));
  return l;
 }
 List<TextView> get(){return all(a.getWindow().getDecorView());}
 TextView find(String title)throws Exception{
  for(int n=0;n<900;n++){
   Shadows.shadowOf(Looper.getMainLooper()).idle();
   for(TextView t:get())if(title.contentEquals(t.getText()))return t;
   Thread.sleep(25);
  }
  throw new AssertionError(title+" missing "+get().stream().map(t->t.getText()).toList());
 }
 void click(String s)throws Exception{assertTrue(find(s).performClick());}
 void fill(String...args){int k=0;for(TextView v:get())if(v instanceof EditText)v.setText(args[k++]);}
 @Test public void notes()throws Exception{
  launch();
  String pass="Testing-only-2026";
  fill(pass,pass);click("Utwórz");click("Notatki");click("＋  Nowa notatka");
  fill("Próba","Łódź 123");click("Zapisz");click("Próba\nŁódź 123");
  fill("Próba","Zmiana");click("Zapisz");find("Próba\nZmiana");click("Zablokuj");
  fill(pass);click("Odblokuj");click("Notatki");click("Próba\nZmiana");click("Usuń notatkę");
  click("Tak, usuń");find("Tu pojawią się Twoje zaszyfrowane notatki.");click("Wszystkie zdjęcia");
  click("Sortuj  ·  Najnowszy import");click("Nazwa A–Z");find("Sortuj  ·  Nazwa A–Z");click("Ustawienia");
  click("Usuń oryginały po imporcie  ·  Nie");click("Usuń oryginały po imporcie  ·  Tak");
  find("Usuń oryginały po imporcie  ·  Nie");System.out.println("PASS API "+Build.VERSION.SDK_INT+" notes, unlock, sort, deletion preference");
 }
 void insertPhoto(String name)throws Exception{
  java.io.File file=new java.io.File(a.getNoBackupFilesDir(),"safe");
  java.lang.reflect.Field field=Main.class.getDeclaredField("vault");field.setAccessible(true);
  pl.silentgallery.test.Vault vault=(pl.silentgallery.test.Vault)field.get(a);
  pl.silentgallery.test.Item item=new pl.silentgallery.test.Item(UUID.randomUUID().toString(),name,"image/jpeg","","",false,10);
  try(var in=new java.io.FileInputStream("test.jpg")){vault.add(item,in,null,()->true);}
 }
 ImageView photo(View v){
  if(v instanceof ImageView iv && "A.jpg".contentEquals(String.valueOf(v.getContentDescription())))return iv;
  if(v instanceof ViewGroup g)for(int j=0;j<g.getChildCount();j++){ImageView iv=photo(g.getChildAt(j));if(iv!=null)return iv;}
  return null;
 }
 void gesture(ImageView img){
  long t=SystemClock.uptimeMillis();
  for(int j=0;j<3;j++){
   MotionEvent e=MotionEvent.obtain(t,t+30*j,new int[]{0,2,1}[j],380-160*j,250f,0);
   img.dispatchTouchEvent(e);e.recycle();
  }
 }
 @Test public void viewer()throws Exception{
  launch();
  String pass="Testing-only-2026";
  fill(pass,pass);click("Utwórz");find("Zablokuj");
  Provider media=Robolectric.setupContentProvider(Provider.class,"media");
  media.bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("test.jpg"));
  android.net.Uri u=android.net.Uri.parse("content://media/external/images/media/17");
  android.content.ClipData clip=android.content.ClipData.newRawUri("test",u);
  clip.addItem(new android.content.ClipData.Item(android.net.Uri.parse("content://media/external/images/media/18")));
  android.content.Intent data=new android.content.Intent();data.setClipData(clip);
  var m=Main.class.getDeclaredMethod("onActivityResult",int.class,int.class,android.content.Intent.class);
  m.setAccessible(true);m.invoke(a,1,Activity.RESULT_OK,data);
  find("A.jpg");find("B.jpg");click("Zablokuj");fill(pass);click("Odblokuj");
  find("A.jpg");
  TextView sort=get().stream().filter(v->v.getText().toString().startsWith("Sortuj")).findFirst().get();
  sort.performClick();click("Nazwa A–Z");
  ((View)photo(a.getWindow().getDecorView()).getParent()).performClick();
  find("1 / 2");ImageView img=photo(a.getWindow().getDecorView());
  img.layout(0,0,480,900);
  img.setImageBitmap(android.graphics.Bitmap.createBitmap(320,210,android.graphics.Bitmap.Config.ARGB_8888));
  pinch(img);gesture(img);find("2 / 2");click("Opcje");find("Informacje o zdjęciu");
  for(int j=0;j<90 && get().stream().noneMatch(v->v.getText().toString().contains("SGtest"));j++){
   Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(25);
  }
  assertTrue("EXIF model missing",get().stream().anyMatch(v->v.getText().toString().contains("SGtest")));
  assertTrue("image dimensions missing",get().stream().anyMatch(v->v.getText().toString().contains("320 × 210")));
  System.out.println("EXIF "+Build.VERSION.SDK_INT+" "+get().stream().map(t->t.getText()).toList());
  click("‹   Wróć");click("‹  Wróć");find("Zablokuj");
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" photo, pinch, swipe, info, return");
 }
 void pinch(ImageView img){
  long t=SystemClock.uptimeMillis();
  float[] initial=new float[9];img.getImageMatrix().getValues(initial);
  MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[2];
  for(int j=0;j<2;j++){props[j]=new MotionEvent.PointerProperties();props[j].id=j;props[j].toolType=1;}
  int k=0;
  for(int r:new int[]{55,55,100,150,196,90,40,40,40}){
   MotionEvent.PointerCoords[] pts=new MotionEvent.PointerCoords[2];
   for(int j=0;j<2;j++){pts[j]=new MotionEvent.PointerCoords();pts[j].x=220+(j==0?-r:r);pts[j].y=260;pts[j].pressure=1;pts[j].size=1;}
   MotionEvent e=MotionEvent.obtain(t,t+k*20,new int[]{0,261,2,2,2,2,2,262,1}[k],k==0||k==8?1:2,props,pts,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
   img.dispatchTouchEvent(e);e.recycle();
   float[] m=new float[9];img.getImageMatrix().getValues(m);
   if(k==4)assertTrue("zoom failed "+m[0]+" "+initial[0],m[0]>initial[0]);
   if(k==8)assertEquals(initial[0],m[0],0.001f);
   k++;
  }
 }
 public static class Provider extends android.content.ContentProvider{
  byte[] bytes; long declared; boolean truncate;
  public boolean onCreate(){return true;}
  public String getType(android.net.Uri u){return "image/jpeg";}
  public android.net.Uri insert(android.net.Uri u,android.content.ContentValues cv){throw new AssertionError();}
  public int update(android.net.Uri u,android.content.ContentValues cv,String s,String[] args){throw new AssertionError();}
  public int delete(android.net.Uri u,String s,String[] args){throw new AssertionError("direct deletion");}
  public android.database.Cursor query(android.net.Uri u,String[] cols,String s,String[] args,String order){
   android.database.MatrixCursor c=new android.database.MatrixCursor(cols);
   c.addRow(new Object[]{cols[0].equals("_display_name") ? (u.getLastPathSegment().equals("17")?"A.jpg":"B.jpg") : Long.valueOf(declared!=0?declared:bytes.length)});return c;
  }
  public ParcelFileDescriptor openFile(android.net.Uri u,String mode)throws java.io.FileNotFoundException{
   try{
    if(u.getPath().startsWith("/doc/")){
     var file=new java.io.File(getContext().getCacheDir(),u.getLastPathSegment());
     if(truncate && mode.equals("r"))try(var raw=new java.io.RandomAccessFile(file,"rw")){raw.setLength(3);}
     return ParcelFileDescriptor.open(file,ParcelFileDescriptor.parseMode(mode));
    }
    java.io.File f=new java.io.File(getContext().getCacheDir(),"mock.jpg");
    java.nio.file.Files.write(f.toPath(),bytes);
    return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
   }catch(Exception e){throw new RuntimeException(e);}
  }
 }
 @Test public void verification()throws Exception{
  launch();
  String pass="Testing-only-2026";fill(pass,pass);click("Utwórz");find("Zablokuj");
  insertPhoto("A.jpg");
  java.lang.reflect.Field field=Main.class.getDeclaredField("vault");field.setAccessible(true);
  pl.silentgallery.test.Vault vault=(pl.silentgallery.test.Vault)field.get(a);
  pl.silentgallery.test.Item item=vault.list().get(0);
  Provider media=Robolectric.setupContentProvider(Provider.class,"media");
  media.bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("test.jpg"));
  android.net.Uri u=android.net.Uri.parse("content://media/external/images/media/17");
  java.lang.reflect.Method method=Main.class.getDeclaredMethod("checkedMedia",pl.silentgallery.test.Vault.class,pl.silentgallery.test.Item.class,android.net.Uri.class);
  method.setAccessible(true);
  assertEquals(u,method.invoke(a,vault,item,u));
  media.bytes[21]++;
  assertNull(method.invoke(a,vault,item,u));
  media.bytes=new byte[0];
  assertNull(method.invoke(a,vault,item,u));
  media.bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("test.jpg"));
  for(String invalid:List.of("picker/17","external/images/media/0","external/audio/media/17","external/images/media/17?other=x","external/images/17"))
   assertNull(method.invoke(a,vault,item,android.net.Uri.parse("content://media/"+invalid)));
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" simulated media: identical, modified, empty, unsupported picker");
 }
 @Test public void password()throws Exception{
  launch();
  String old="Testing-only-2026",next="Nowe hasło 2026!";
  fill(old,old);click("Utwórz");find("Ustawienia");insertPhoto("A.jpg");
  click("Notatki");click("＋  Nowa notatka");fill("Próba","Łódź");click("Zapisz");find("Próba\nŁódź");
  click("Ustawienia");click("Zmień hasło");fill(old,next,next);click("Zapisz nowe hasło");
  find("Odblokuj");fill(next);click("Odblokuj");find("A.jpg");click("Notatki");find("Próba\nŁódź");System.out.println("PASS API "+Build.VERSION.SDK_INT+" password rotation with image and note");
 }
 @Test public void lockAndResume()throws Exception{
  launch();
  for(var v:get())if(v instanceof EditText){
   assertTrue(v.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod);
   assertFalse(v.isSaveEnabled());
  }
  fill("Testing-only-2026","Testing-only-2026");click("Utwórz");find("Zablokuj");
  click("Ustawienia");TextView stale=find("Zmień hasło");
  a.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF));
  find("Odblokuj");stale.performClick();find("Odblokuj");
  fill("Testing-only-2026");click("Odblokuj");find("Zablokuj");
  lifecycle.pause().stop();
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(61));
  lifecycle.restart().start().resume().visible();
  find("Odblokuj");
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" manifest, masking, screen-off, stale button, timeout");
 }
 @Test public void importFailure()throws Exception{
  create();
  Provider media=Robolectric.setupContentProvider(Provider.class,"media");
  media.bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("test.jpg"));
  media.declared=media.bytes.length+1;
  android.net.Uri u=android.net.Uri.parse("content://media/external/images/media/17");
  result(1,Activity.RESULT_OK,new android.content.Intent().setData(u));
  find("Zablokuj");assertFalse(get().stream().anyMatch(t->"A.jpg".contentEquals(t.getText())));
  media.declared=0;
  android.content.ClipData clip=android.content.ClipData.newRawUri("test",u);
  clip.addItem(new android.content.ClipData.Item(u));
  clip.addItem(new android.content.ClipData.Item(android.net.Uri.parse("file:///irrelevant")));
  var data=new android.content.Intent();data.setClipData(clip);
  result(1,Activity.RESULT_OK,data);
  find("A.jpg");assertEquals(1,get().stream().filter(t->"A.jpg".contentEquals(t.getText())).count());
  result(1,Activity.RESULT_CANCELED,data);find("A.jpg");
  assertEquals(1,get().stream().filter(t->"A.jpg".contentEquals(t.getText())).count());
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" size mismatch, duplicate selection, URI filtering, cancellation");
 }
 @Test public void documents()throws Exception{
  create();
  Provider media=Robolectric.setupContentProvider(Provider.class,"media");
  media.bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("test.jpg"));
  result(1,Activity.RESULT_OK,new android.content.Intent().setData(android.net.Uri.parse("content://media/external/images/media/17")));
  find("A.jpg");
  ((View)photo(a.getWindow().getDecorView()).getParent()).performClick();
  click("Opcje");click("Eksportuj bez szyfrowania");click("Wybierz miejsce");
  result(4,Activity.RESULT_OK,new android.content.Intent().setData(android.net.Uri.parse("content://media/doc/out")));
  find("Zablokuj");
  assertArrayEquals(media.bytes,java.nio.file.Files.readAllBytes(new java.io.File(a.getCacheDir(),"out").toPath()));
  click("Ustawienia");click("Zapisz kopię .sg");
  result(2,Activity.RESULT_OK,new android.content.Intent().setData(android.net.Uri.parse("content://media/doc/backup")));
  find("Zablokuj");
  var backup=new java.io.File(a.getCacheDir(),"backup");
  assertTrue(backup.length()>media.bytes.length);
  var f=new java.io.File(a.getNoBackupFilesDir(),"safe");
  close();assertTrue(f.renameTo(new java.io.File(f.getParent(),"previous")));
  launch();find("Utwórz");
  result(3,Activity.RESULT_OK,new android.content.Intent().setData(android.net.Uri.parse("content://media/doc/backup")));
  find("Odtwórz kopię");fill("Testing-only-2026");click("Odblokuj");find("A.jpg");
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" UI export JPEG exact bytes, backup and restore via mock provider");
 }
 @Test public void incompleteBackup()throws Exception{
  create();
  Provider media=Robolectric.setupContentProvider(Provider.class,"media");
  media.truncate=true;
  click("Ustawienia");click("Zapisz kopię .sg");
  result(2,Activity.RESULT_OK,new android.content.Intent().setData(android.net.Uri.parse("content://media/doc/partial")));
  find("Odblokuj");assertEquals(3,new java.io.File(a.getCacheDir(),"partial").length());
  fill("Testing-only-2026");click("Odblokuj");find("Zablokuj");
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" truncated provider write detected, original vault opens");
 }
 @Test @Config(sdk=33) @SuppressWarnings("deprecation") public void legacyBack33()throws Exception{
  create();click("Ustawienia");a.onBackPressed();find("Zablokuj");
  a.onBackPressed();find("Odblokuj");
  System.out.println("PASS API 33 legacy onBackPressed returns from settings then locks");
 }
 @Test public void paginatedNotes()throws Exception{
  create();
  var field=Main.class.getDeclaredField("vault");field.setAccessible(true);
  var vault=(pl.silentgallery.test.Vault)field.get(a);
  var list=new ArrayList<pl.silentgallery.test.Item>();
  for(int k=0;k<25;k++)list.add(new pl.silentgallery.test.Item(UUID.randomUUID().toString(),"N"+k,"note","","txt",false,k));
  vault.save(list,()->true);
  click("Zablokuj");fill("Testing-only-2026");click("Odblokuj");click("Notatki");
  find("Strona 1 z 2");find("N0\ntxt");click("Następna  ›");find("N24\ntxt");find("Strona 2 z 2");
  click("‹  Poprzednia");find("N0\ntxt");click("Wszystkie zdjęcia");find("Zablokuj");
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" note pagination 24 + 1");
 }
 @Test public void backAndInsets()throws Exception{
  // API 33 in Robolectric 4.18.1 drops this ApplicationInfo flag even though
  // it is present in the binary manifest. The run script checks it before launch.
  if(Build.VERSION.SDK_INT==33){
   var mode=org.robolectric.shadows.ShadowWindowOnBackInvokedDispatcher.class.getDeclaredMethod("setEnablePredictiveBack",boolean.class);
   mode.setAccessible(true);mode.invoke(null,true);
   var info=RuntimeEnvironment.getApplication().getApplicationInfo();
   info.getClass().getMethod("setEnableOnBackInvokedCallback",boolean.class).invoke(info,true);
   System.out.println("API 33 predictive test mirrors compiled enableOnBackInvokedCallback=true in ApplicationInfo");
  }
  create();click("Ustawienia");
  var dispatcher=a.getWindow().getDecorView().getViewRootImpl().getOnBackInvokedDispatcher();
  var top=dispatcher.getClass().getDeclaredMethod("getTopCallback");
  top.setAccessible(true);
  var callback=(android.window.OnBackInvokedCallback)top.invoke(dispatcher);
  assertNotNull(callback);callback.onBackInvoked();find("Zablokuj");
  var content=(ViewGroup)a.findViewById(android.R.id.content);
  var root=content.getChildAt(0);
  var insets=new WindowInsets.Builder()
   .setInsets(WindowInsets.Type.systemBars(),android.graphics.Insets.of(4,31,6,15))
   .setInsets(WindowInsets.Type.ime(),android.graphics.Insets.of(0,0,0,301)).build();
  root.dispatchApplyWindowInsets(insets);
  assertEquals(31,root.getPaddingTop());assertEquals(301,root.getPaddingBottom());
  callback.onBackInvoked();find("Odblokuj");
  System.out.println("PASS API "+Build.VERSION.SDK_INT+" back callback and keyboard/system bar insets");
 }
}
