package pl.silentnote

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import java.io.File

/** Run only on a fresh install in a disposable emulator. Never clear existing data. */
class Probe: Instrumentation() {
    private lateinit var screen: Activity
    private var stage="startup"
    private val password="synthetic-demo-1234"
    private val title="Próba 1.2"
    private val body="Zażółć gęślą jaźń 🌿"

    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        start()
    }

    private fun stage(value:String) {
        stage=value
        sendStatus(1,Bundle().apply { putString("step",value) })
    }

    private fun <T> ui(task:()->T):T {
        var result:Result<T>?=null
        runOnMainSync { result=runCatching(task) }
        return checkNotNull(result).getOrThrow()
    }

    private fun find(view:View,test:(View)->Boolean):View? {
        if(view.visibility!=View.VISIBLE) return null
        if(test(view)) return view
        if(view is ViewGroup) for(i in 0 until view.childCount) {
            val child=find(view.getChildAt(i),test)
            if(child!=null) return child
        }
        return null
    }

    private fun named(name:String)=find(screen.window.decorView) {
        (it is TextView && it.text.toString()==name) || it.contentDescription?.toString()==name
    }

    private fun await(text:String) {
        val deadline=SystemClock.elapsedRealtime()+180000L
        while(SystemClock.elapsedRealtime()<deadline) {
            if(ui { named(text)!=null }) return
            SystemClock.sleep(120)
        }
        error("Missing screen")
    }

    private fun fill(hint:String,value:String)=ui {
        screen.onUserInteraction()
        val field=find(screen.window.decorView) { it is EditText && it.hint.toString()==hint } as EditText
        check(!field.isSaveEnabled && field.isEnabled)
        field.setText(value)
        check(field.text.toString()==value)
    }

    private fun tap(text:String)=ui {
        screen.onUserInteraction()
        var view=checkNotNull(named(text))
        while(!view.isClickable) view=view.parent as View
        check(view.isAttachedToWindow && view.isEnabled)
        if(view is android.widget.CheckBox) {
            val wasChecked=view.isChecked
            view.performClick()
            check(view.isChecked!=wasChecked)
        } else check(view.performClick())
    }

    override fun onStart() {
        val result=runCatching {
            val file=File(targetContext.noBackupFilesDir,"notes.bin")
            check(!file.exists())
            screen=startActivitySync(Intent(targetContext,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            stage("gate")
            await("Utwórz notes")
            ui { check(screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0) }
            tap("Zmień motyw")
            fill("Hasło główne","krótkie")
            fill("Powtórz hasło","krótkie")
            tap("Utwórz notes")
            await("Sprawdź długość i zgodność haseł.")
            check(!file.exists())
            stage("create")
            fill("Hasło główne",password)
            fill("Powtórz hasło",password)
            tap("Utwórz notes")
            await("Nowa notatka")
            stage("edit")
            tap("Nowa notatka")
            fill("Tytuł",title)
            fill("Zacznij pisać…",body)
            fill("Folder lub nowa nazwa","Test")
            tap("Przypnij na górze")
            tap("Zapisz i wróć")
            await("Notatki")
            await(title)
            check(file.length()>136 && !file.readBytes().decodeToString().contains(body))
            stage("search")
            fill("Szukaj w notatkach","brak-takiej-notatki")
            await("Brak wyników. Spróbuj krótszej frazy.")
            fill("Szukaj w notatkach","GĘŚLĄ")
            await(title)
            tap("Najnowsze")
            await(title)
            tap("Zablokuj")
            await("Odblokuj")
            ui { check(named(title)==null && named(body)==null) }
            stage("reopen")
            fill("Hasło główne",password)
            tap("Odblokuj")
            await(title)
            tap(title)
            await("Zapisz i wróć")
            ui { check(named(body) is EditText) }
            stage("trash")
            tap("Przenieś do kosza")
            await("Tu pojawią się Twoje notatki.")
            tap("Kosz")
            await(title)
            tap(title)
            tap("Przywróć")
            await("Kosz jest pusty.")
            tap("Wstecz")
            await(title)
            stage("settings")
            tap("Ustawienia i kopie")
            await("Biometria wyłączona.")
            check(!File(targetContext.noBackupFilesDir,"biometric.bin").exists())
            tap("Tekst • 18 sp")
            await("Tekst • 22 sp")
            tap("Blokada po 60 s")
            await("Blokada po 120 s")
            tap("Wróć")
            tap(title)
            fill("Zacznij pisać…",body+"!")
            stage("lock-during-edit")
            tap("Zablokuj")
            await("Odblokuj")
            ui { check(named(body+"!")==null) }
            val (key,reopened)=Vault.open(password.toCharArray(),file.readBytes())
            key.close()
            check(reopened.size==22 && reopened.timeout==120)
            val note=reopened.notes.single()
            check(note.title==title && note.pinned && note.body==body+"!" && !note.trash && note.folder=="Test")
            val tampered=file.readBytes()
            tampered[110]=(tampered[110].toInt() xor 1).toByte()
            check(runCatching { Vault.open(password.toCharArray(),tampered) }.isFailure)
            stage("complete")
        }
        if(::screen.isInitialized) ui { screen.finish() }
        finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply {
                putString("silentnote",if(result.isSuccess) "PASS" else "FAIL")
                putString("stage",stage)
                result.exceptionOrNull()?.let { putString("exception",it.javaClass.simpleName) }
            })
    }
}
