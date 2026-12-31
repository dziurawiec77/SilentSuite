package pl.silentnote

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33,35,36],qualifiers="pl-rPL-w360dp-h720dp")
@LooperMode(LooperMode.Mode.PAUSED)
class UiTest {
    private lateinit var controller:ActivityController<MainActivity>
    private val app get()=controller.get()
    private val store get()=Store(app.noBackupFilesDir)
    private val loop get()=shadowOf(Looper.getMainLooper())
    private val pass="synthetic-demo-1234"
    private val next="different-demo-1234"
    private val uri=Uri.parse("content://tests.fixture/synthetic.snote")

    private fun find(view:View,predicate:(View)->Boolean):View? {
        if(view.visibility!=View.VISIBLE) return null
        if(predicate(view)) return view
        if(view is ViewGroup) for(i in 0 until view.childCount) {
            val result=find(view.getChildAt(i),predicate)
            if(result!=null) return result
        }
        return null
    }
    private fun view(text:String)=find(app.window.decorView) {
        (it is TextView && it.text.toString()==text) || it.contentDescription?.toString()==text
    }
    private fun await(text:String) {
        val deadline=System.nanoTime()+30_000_000_000L
        while(System.nanoTime()<deadline) {
            loop.idle()
            if(view(text)!=null) return
            Thread.sleep(8)
        }
        fail("Missing view: $text")
    }
    private fun fill(hint:String,value:String) {
        val field=find(app.window.decorView) { it is EditText && it.hint.toString()==hint } as EditText
        assertTrue(field.isEnabled)
        assertFalse(field.isSaveEnabled)
        field.text.replace(0,field.length(),value)
        assertEquals(value,field.text.toString())
    }
    private fun press(name:String) {
        await(name)
        app.onUserInteraction()
        var v=checkNotNull(view(name))
        while(!v.isClickable) v=v.parent as View
        assertTrue("Inactive control $name", v.isAttachedToWindow && v.isEnabled)
        if(v is android.widget.CheckBox) {
            val wasChecked=v.isChecked
            v.performClick()
            assertNotEquals(wasChecked,v.isChecked)
        } else assertTrue("Cannot click $name",v.performClick())
    }
    private fun advance(ms:Long) { loop.idleFor(Duration.ofMillis(ms)) }
    private fun create() {
        fill("Hasło główne",pass)
        fill("Powtórz hasło",pass)
        press("Utwórz notes")
        await("Notatki")
    }
    private fun unlock(p:String=pass) {
        await("Odblokuj")
        fill("Hasło główne",p)
        press("Odblokuj")
    }
    private fun read(p:String=pass):Book {
        val (vault,book)=Vault.open(p.toCharArray(),store.read())
        vault.close()
        return book
    }
    private fun picker(button:String,action:String) {
        press(button)
        val launched=shadowOf(app).nextStartedActivityForResult
        assertEquals(action,launched.intent.action)
        controller.pause()
        shadowOf(app).receiveResult(launched.intent,Activity.RESULT_OK,Intent().setData(uri))
        controller.resume().visible()
    }

    @Before fun start() {
        controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        await("Utwórz notes")
    }
    @After fun finish() { controller.pause().stop().destroy(); loop.idle() }

    @Test fun existingNotebookRemainsPasswordProtectedWithoutOptIn() {
        val existing=Book(listOf(Note("Istniejąca notatka","Zachowana treść","Folder",true)),22,120)
        val bytes=Vault.create(pass.toCharArray()).use { it.seal(existing) }
        store.commit(bytes)
        controller.pause().stop()
        controller.restart().start().resume().visible()
        await("Odblokuj")
        assertNull(view("Odblokuj biometrycznie"))
        unlock()
        await("Istniejąca notatka")
        assertArrayEquals(bytes,store.read())
        press("Ustawienia i kopie")
        await("Biometria wyłączona.")
        assertFalse(File(app.noBackupFilesDir,"biometric.bin").exists())
        press("Zablokuj")
        await("Odblokuj")
        unlock()
        await("Istniejąca notatka")
        assertEquals(existing,read())
    }

    @Test fun gateEditPinSearchTrashRestoreAndDelete() {
        assertTrue(app.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0)
        press("Zmień motyw")
        fill("Hasło główne","krótkie")
        fill("Powtórz hasło","krótkie")
        press("Utwórz notes")
        await("Sprawdź długość i zgodność haseł.")
        assertFalse(store.exists())
        create()
        press("Nowa notatka")
        fill("Tytuł","Raport")
        fill("Zacznij pisać…","Zażółć 🌲")
        fill("Folder lub nowa nazwa","Praca")
        press("Przypnij na górze")
        advance(500)
        await("Zapisano")
        assertTrue(read().notes.single().pinned)
        press("Zapisz i wróć")
        fill("Szukaj w notatkach","brak")
        advance(200)
        await("Brak wyników. Spróbuj krótszej frazy.")
        fill("Szukaj w notatkach","ZAŻÓŁĆ")
        advance(200)
        await("Raport")
        press("Najnowsze")
        press("Raport")
        press("Przenieś do kosza")
        await("Tu pojawią się Twoje notatki.")
        press("Kosz"); press("Raport"); press("Przywróć")
        await("Kosz jest pusty.")
        press("Wstecz"); press("Raport"); press("Przenieś do kosza")
        await("Tu pojawią się Twoje notatki.")
        press("Kosz"); press("Raport"); press("Usuń na stałe"); press("Anuluj")
        assertTrue(read().notes.single().trash)
        press("Raport"); press("Usuń na stałe"); press("Tak, usuń")
        await("Kosz jest pusty.")
        assertTrue(read().notes.isEmpty())
    }

    @Test fun lockOnBackgroundAndTimeoutPreservesEdit() {
        create()
        press("Nowa notatka")
        fill("Tytuł","Szkic")
        controller.pause().stop()
        assertNull(view("Szkic"))
        controller.restart().start().resume().visible()
        unlock()
        await("Szkic")
        advance(59000)
        assertNotNull(view("Szkic"))
        advance(1100)
        await("Odblokuj")
        assertNull(view("Szkic"))
        assertEquals("Szkic",read().notes.single().title)
    }

    @Test fun settingsAndPasswordChange() {
        create()
        press("Ustawienia i kopie")
        val info=app.packageManager.getPackageInfo(app.packageName,android.content.pm.PackageManager.PackageInfoFlags.of(0))
        assertNotNull(view("SilentNote ${info.versionName}"))
        press("Tekst • 18 sp"); await("Tekst • 22 sp")
        press("Blokada po 60 s"); await("Blokada po 120 s")
        press("Zmień hasło")
        fill("Obecne hasło",pass)
        fill("Nowe hasło",next)
        fill("Powtórz nowe hasło",next)
        press("Zatwierdź zmianę"); await("Notatki")
        press("Zablokuj"); unlock()
        await("Nie udało się otworzyć lub zapisać notesu. Sprawdź hasło i plik.")
        unlock(next); await("Notatki")
        assertEquals(Book(size=22,timeout=120),read(next))
    }

    @Test fun exportReadsBackBytes() {
        create()
        val snapshot=store.read()
        val written=ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri,written)
        shadowOf(app.contentResolver).registerInputStream(uri,snapshot.inputStream())
        press("Ustawienia i kopie")
        picker("Eksportuj .snote",Intent.ACTION_CREATE_DOCUMENT)
        assertEquals(0,written.size())
        unlock()
        press("Zapisz zaszyfrowaną kopię")
        await("Zapisano i sprawdzono kopię.")
        assertArrayEquals(snapshot,written.toByteArray())
    }

    @Test fun importIsVerifiedAndRequiresConfirmation() {
        create()
        val original=store.read()
        val other=Book(listOf(Note("Importuję")))
        val bytes=Vault.create(next.toCharArray()).use { it.seal(other) }
        press("Ustawienia i kopie")
        picker("Importuj .snote",Intent.ACTION_OPEN_DOCUMENT)
        unlock()
        await("Sprawdź kopię")
        shadowOf(app.contentResolver).registerInputStream(uri,bytes.inputStream())
        fill("Hasło kopii",pass); press("Sprawdź kopię")
        await("Błędne hasło lub kopia. Nie zmieniono notesu.")
        assertArrayEquals(original,store.read())
        shadowOf(app.contentResolver).registerInputStream(uri,bytes.inputStream())
        fill("Hasło kopii",next); press("Sprawdź kopię")
        await("Zastąpić cały notes?")
        assertArrayEquals(original,store.read())
        press("Potwierdzam przywrócenie")
        await("Importuję")
        assertArrayEquals(bytes,store.read())
        assertEquals(other,read(next))
    }

    @Test fun firstLaunchRestoreAndCancel() {
        val bytes=Vault.create(pass.toCharArray()).use { it.seal(Book(listOf(Note("Z kopii")))) }
        for(confirm in listOf(false,true)) {
            picker("Przywróć kopię",Intent.ACTION_OPEN_DOCUMENT)
            await("Sprawdź kopię")
            shadowOf(app.contentResolver).registerInputStream(uri,bytes.inputStream())
            fill("Hasło kopii",pass); press("Sprawdź kopię")
            await("Przywrócić notes?")
            assertFalse(store.exists())
            if(!confirm) {
                press("Anuluj"); await("Utwórz notes")
                assertFalse(store.exists())
            } else {
                press("Potwierdzam przywrócenie"); await("Z kopii")
                assertArrayEquals(bytes,store.read())
            }
        }
    }

    @Test fun failedWriteLeavesEditorOpen() {
        create()
        press("Nowa notatka")
        fill("Tytuł","Nie zgub")
        assertTrue(File(app.noBackupFilesDir,"notes.new").mkdir())
        press("Zapisz i wróć")
        await("Błąd zapisu. Zwolnij miejsce i ponów przed wyjściem.")
        assertTrue(view("Nie zgub") is EditText)
        assertEquals(Book(),read())
        press("Zapisz i wróć"); await("Notatki")
        assertEquals("Nie zgub",read().notes.single().title)
    }

    @Test fun fullNotebookBlocksOversizedReplacementWithoutLosingOldText() {
        val n=Note("Pełny","ł")
        val filler=Note(body="x".repeat(MAX_BODY),trash=true)
        val rest=MAX_BOOK_BYTES-BOOK_HEADER-15*filler.encodedSize()-NOTE_HEADER-n.encodedSize()
        val full=Book(listOf(n)+List(15){filler}+Note(body="y".repeat(rest),trash=true))
        val bytes=Vault.create(pass.toCharArray()).use { it.seal(full) }
        assertEquals(LIMIT,bytes.size)
        picker("Przywróć kopię",Intent.ACTION_OPEN_DOCUMENT)
        await("Sprawdź kopię")
        shadowOf(app.contentResolver).registerInputStream(uri,bytes.inputStream())
        fill("Hasło kopii",pass); press("Sprawdź kopię")
        press("Potwierdzam przywrócenie")
        press("Pełny")
        val editor=view("ł") as EditText
        editor.text.replace(0,editor.length(),"🌲")
        assertEquals("ł",editor.text.toString())
        editor.text.replace(0,editor.length(),"Ok")
        assertEquals("Ok",editor.text.toString())
        press("Zapisz i wróć")
        await("Notatki")
        assertEquals("Ok",read().notes.first().body)
    }

    @Test fun staleSearchAndPickerDoNotReopenAfterLock() {
        create()
        press("Nowa notatka")
        fill("Tytuł","Przypomnienie")
        press("Zapisz i wróć")
        await("Notatki")
        fill("Szukaj w notatkach","przyp")
        advance(151)
        press("Zablokuj")
        advance(600)
        await("Odblokuj")
        assertNull(view("Przypomnienie"))
        unlock()
        press("Ustawienia i kopie")
        picker("Importuj .snote",Intent.ACTION_OPEN_DOCUMENT)
        await("Odblokuj")
        controller.pause().stop()
        controller.restart().start().resume().visible()
        unlock()
        await("Przypomnienie")
        assertNull(view("Sprawdź kopię"))
    }
}
