import org.robolectric.*;
import org.robolectric.annotation.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import android.view.*;
import android.widget.*;
import android.os.*;
import java.util.*;
import com.silentsuite.silentmonitor.*;
import static com.silentsuite.silentmonitor.MetricsKt.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={33,35},manifest=Config.NONE)
public class MonTest{
 Main a;
 TextView find(View v,String name){
 if(v instanceof TextView t && t.getText().toString().contains(name))return t;
 if(v instanceof ViewGroup g)for(int j=0;j<g.getChildCount();j++){TextView t=find(g.getChildAt(j),name);if(t!=null)return t;}
 return null;
 }
 TextView get(String title){
 for(int j=0;j<100;j++){Shadows.shadowOf(Looper.getMainLooper()).idle();TextView t=find(a.getWindow().getDecorView(),title);if(t!=null)return t;SystemClock.sleep(10);try{Thread.sleep(20);}catch(Exception e){}}
 throw new AssertionError(title);
 }
 @Test public void units(){
 assertNull(ma(Long.MIN_VALUE));assertNull(volts(0));assertNull(deg(null));assertNull(watts(null,4.1));
 assertEquals(37.2,deg(372),0.01);assertEquals(-1.2,watts(ma(-300000L),volts(4000)),0.001);assertTrue(gib(1073741824L).contains("1,00"));
 }
 @Test public void damagedHistory()throws Exception{
  var ctx=RuntimeEnvironment.getApplication();
  var file=new java.io.File(ctx.getFilesDir(),"history-audit.csv");
  String raw="100;75;37.2;50;-1.2\n101;80\nX;1;2;3;4\n102;NA;NA;NA;NA";
  java.nio.file.Files.writeString(file.toPath(),raw);
  var history=new History(file);var result=history.read();
  assertEquals(2,result.getDamaged());assertEquals(2,result.getPoints().size());
  assertNull(result.getPoints().get(1).getValues().get(3));
  history.append(List.of(new Point(103,List.of(1.0,2.0,3.0,4.0))));
  assertEquals(3,history.read().getPoints().size());
  assertTrue(history.hasRecovery());
  assertEquals(raw,java.nio.file.Files.readString(new java.io.File(file.getPath()+".damaged").toPath()));
  assertTrue(history.clear());assertEquals(0,history.read().getPoints().size());
 }
 @Test public void cancelExportDoesNotPersist()throws Exception{
  var c=Robolectric.buildActivity(Main.class).setup();a=c.get();
  var save=Main.class.getDeclaredMethod("save",String.class,String.class);save.setAccessible(true);
  save.invoke(a,"very private metric","txt");
  var result=Main.class.getDeclaredMethod("onActivityResult",int.class,int.class,android.content.Intent.class);result.setAccessible(true);
  result.invoke(a,41,android.app.Activity.RESULT_CANCELED,null);
  var report=Main.class.getDeclaredField("report");report.setAccessible(true);
  assertEquals("",report.get(a));
  var state=new Bundle();var stateMethod=Main.class.getDeclaredMethod("onSaveInstanceState",Bundle.class);stateMethod.setAccessible(true);stateMethod.invoke(a,state);assertFalse(state.containsKey("report"));
  c.pause().stop().destroy();
 }
 @Test public void screens(){
 var c=Robolectric.buildActivity(Main.class).setup();a=c.get();
 get("SilentMonitor");get("Pamięć RAM");get("Pauza").performClick();get("Wznów");get("Odśwież").performClick();get("Wznów").performClick();
 a.select(2);get("Przebieg pomiarów");get("Napięcie");a.select(1);get("Sprzęt i system");
 a.select(3);get("Czujniki").performClick();get("Wykryte");a.onBackPressed();get("Podgląd raportu").performClick();get("Zapisz TXT");
 assertFalse(sample(a).report().contains("Lokalne adresy"));
 a.settings();get("Motyw").performClick();get("Jasny").performClick();get("Ciemny").performClick();get("AMOLED");
 a.select(3);get("Kolory ekranu").performClick();get("Wyjdź").performClick();get("Dotyk i multitouch").performClick();get("Wyjdź").performClick();
 c.pause().stop().destroy();
 }
}
