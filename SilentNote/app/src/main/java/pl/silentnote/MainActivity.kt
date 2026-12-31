package pl.silentnote

import android.app.Activity
import android.content.*
import android.graphics.Color
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import javax.crypto.Cipher
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.pm.PackageManager
import android.text.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.Future

class MainActivity:Activity() {
    private val main=Handler(Looper.getMainLooper())
    private var searchJob:Runnable?=null
    private val finder=Executors.newSingleThreadExecutor()
    private var searchTask:Future<*>?=null
    private var searchToken=0L
    private fun cancelSearch() {
        searchJob?.let { main.removeCallbacks(it) }
        searchTask?.cancel(true)
        searchTask=null
        searchToken++
    }
    private lateinit var model:NotebookModel
    private lateinit var panel:LinearLayout
    private lateinit var status:TextView
    private var back:()->Unit={ finish() }
    private var busy=false
    private val biometric by lazy { BiometricAccess(this) }
    private var foreground=false
    private var bioSignal:CancellationSignal?=null
    private fun cancelBiometric() {
        val old=bioSignal
        bioSignal=null // invalidate callback before cancelling
        old?.cancel()
    }
    private var pending:Pair<Int,Uri>?=null
    private var candidate:Pair<Vault,Book>?=null
    private var encrypted:ByteArray?=null
    private var alpha=false
    private var bin=false
    private var folder:String?=null
    private val timeout=Runnable { lock() }
    private val screen=object:BroadcastReceiver() {
        override fun onReceive(c:Context,i:Intent) { lock() }
    }
    private val book get()=model.book
    private fun dp(i:Int)=(resources.displayMetrics.density*i).toInt()
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setRecentsScreenshotEnabled(false)
        model=NotebookModel(Store(noBackupFilesDir),object:UiQueue {
            override fun post(job:Runnable,delayMs:Long) { main.postDelayed(job,delayMs) }
            override fun cancel(job:Runnable) { main.removeCallbacks(job) }
        })
        setContentView(R.layout.main)
        paint()
        if(android.os.Build.VERSION.SDK_INT<35) window.setDecorFitsSystemWindows(false)
        panel=findViewById(R.id.panel)
        panel.setOnApplyWindowInsetsListener { v,w ->
            val x=w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            val margin=maxOf(dp(16),(resources.displayMetrics.widthPixels-dp(680))/2)
            (v.parent as ScrollView).setPadding(x.left+margin,x.top+dp(10),x.right+margin,x.bottom+dp(10))
            v.setPadding(0,0,0,dp(14))
            w
        }
        registerReceiver(screen,IntentFilter(Intent.ACTION_SCREEN_OFF),RECEIVER_NOT_EXPORTED)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { if(!busy) back() }
        lock()
    }
    override fun onUserInteraction() { super.onUserInteraction(); resetTimer() }
    private fun resetTimer() {
        main.removeCallbacks(timeout)
        if(model.unlocked || candidate!=null || (0 until panel.childCount).any {
                val field=panel.getChildAt(it)
                field is EditText && field.length()>0
            }) main.postDelayed(timeout,book.timeout*1000L)
    }
    override fun onResume() { super.onResume(); foreground=true }
    override fun onPause() { foreground=false; lock(); super.onPause() }
    override fun onDestroy() {
        foreground=false
        cancelBiometric()
        unregisterReceiver(screen)
        cancelSearch()
        finder.shutdownNow()
        model.lock()
        main.removeCallbacks(timeout)
        super.onDestroy()
    }
    private fun lock(afterPick:Pair<Int,Uri>?=null) {
        cancelBiometric()
        pending=afterPick
        cancelSearch()
        searchJob=null
        window.insetsController?.hide(WindowInsets.Type.ime())
        panel.removeAllViews()
        model.notify={}
        model.lock()
        candidate?.first?.close()
        candidate=null
        encrypted=null
        folder=null
        bin=false
        busy=true
        resetTimer()
        back={ finish() }
        label("SilentNote")
        model.work({model.store.exists()}) { result ->
            busy=false
            result.onSuccess { exists ->
                if(!exists && pending?.first==2) transfer()
                else {
                    if(!exists) pending=null
                    gate(exists)
                }
            }.onFailure { pending=null; label("Błąd odczytu. Zamknij aplikację.") }
        }
    }
    private val prefs by lazy { getSharedPreferences("appearance",MODE_PRIVATE) }
    private var dark=true
    private val ink get()=color("#202F2C","#ECF3EE")
    private val muted get()=color("#53635D","#A9BDB6")
    private val paper get()=color("#EEECE3","#121B1C")
    private val card get()=color("#FAF8F1","#1E2B2C")
    private val accent get()=color("#126354","#8DDFC6")
    private val tint get()=color("#D5E7DC","#263E3A")
    private val danger get()=color("#A13132","#FFB4AC")
    private fun color(light:String,night:String)=Color.parseColor(if(dark) night else light)
    private fun paint() {
        dark=prefs.getBoolean("dark",true)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(paper))
        val mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if(dark) 0 else mask,mask)
        if(android.os.Build.VERSION.SDK_INT<35) {
            window.statusBarColor=paper
            window.navigationBarColor=paper
        }
    }
    private fun toggle() {
        prefs.edit().putBoolean("dark",!dark).apply()
        paint()
    }
    private fun shape(fill:Int,r:Int=16)=GradientDrawable().apply {
        setColor(fill)
        cornerRadius=dp(r).toFloat()
    }
    private fun ripple(fill:Int)=android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x3075BAAC),shape(fill),null)
    private fun row(parent:LinearLayout=panel,vertical:Boolean=false)=LinearLayout(this).apply {
        orientation=if(vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity=Gravity.CENTER_VERTICAL
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
    }
    private fun <T:TextView> add(v:T,parent:LinearLayout=panel,tile:Boolean=false):T {
        v.isSaveEnabled=false
        v.importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        v.setTextColor(ink)
        v.textSize=16f
        v.setPadding(dp(4),dp(4),dp(4),dp(4))
        if(tile) {
            v.background=shape(card)
            v.minHeight=dp(54)
            v.setPadding(dp(16),dp(13),dp(16),dp(13))
        }
        val inline=parent.orientation==LinearLayout.HORIZONTAL
        parent.addView(v,LinearLayout.LayoutParams(if(inline) 0 else -1,-2,if(inline) 1f else 0f).apply {
            if(!inline) bottomMargin=dp(10) else if(parent.childCount>0) marginStart=dp(8)
        })
        return v
    }
    private fun label(s:String,parent:LinearLayout=panel)=add(TextView(this),parent).apply {
        text=s
        setTextColor(muted)
        setLineSpacing(dp(2).toFloat(),1f)
    }
    private fun section(s:String)=label(s).apply {
        textSize=14f
        setTextColor(accent)
        setTypeface(null,android.graphics.Typeface.BOLD)
        setPadding(dp(4),dp(14),0,0)
    }
    private fun icon(id:Int,tone:Int=accent)=getDrawable(id)!!.mutate().apply { setTint(tone) }
    private fun tool(parent:LinearLayout,id:Int,name:String,action:()->Unit)=ImageButton(this).apply {
        contentDescription=name
        background=ripple(Color.TRANSPARENT)
        setImageDrawable(icon(id))
        parent.addView(this,LinearLayout.LayoutParams(dp(48),dp(48)))
        setOnClickListener { if(isAttachedToWindow && (!busy || id==R.drawable.ic_lock)) action() }
    }
    private fun button(s:String,parent:LinearLayout=panel,primary:Boolean=false,id:Int=0,action:()->Unit)=
        add(Button(this),parent,true).apply {
            isAllCaps=false
            text=s
            stateListAnimator=null
            elevation=0f
            letterSpacing=0f
            minWidth=0
            setMinWidth(0)
            minHeight=dp(50)
            val tone=if(primary) paper else accent
            setTextColor(tone)
            background=ripple(if(primary) accent else card)
            if(id!=0) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon(id,tone),null,null,null)
                compoundDrawablePadding=dp(6)
            }
            setOnClickListener { if(isAttachedToWindow && !busy) action() }
        }
    private fun field(h:String,value:String="",limit:Int=256,password:Boolean=false,multi:Boolean=false)=
        add(if(password) layoutInflater.inflate(R.layout.secret,panel,false) as EditText
            else EditText(this),tile=true).apply {
            hint=h
            setHintTextColor(muted)
            textSize=18f
            isSingleLine=!multi
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                (if(password) InputType.TYPE_TEXT_VARIATION_PASSWORD else 0) or
                (if(multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters=arrayOf(InputFilter { source,start,end,dest,from,to ->
                if(dest.length-(to-from)+(end-start)>limit) {
                    Toast.makeText(this@MainActivity,"Limit pola: $limit. Skróć wpisywany tekst.",Toast.LENGTH_SHORT).show()
                    dest.subSequence(from,to)
                } else if(!fitsChange(Int.MAX_VALUE,source,start,end,dest,from,to)) {
                    dest.subSequence(from,to)
                } else null
            })
            textCursorDrawable=shape(accent,1).apply { setSize(dp(2),dp(24)) }
            highlightColor=(accent and 0xffffff) or 0x44000000
            setText(value)
            watch { resetTimer() }
        }
    private fun EditText.secret()=CharArray(length()).also { text.getChars(0,length(),it,0); text.clear() }
    private fun EditText.watch(change:()->Unit) {
        addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) {}
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) {}
            override fun afterTextChanged(s:Editable?) { if(isAttachedToWindow) change() }
        })
    }
    private fun showStatus(s:String) {
        status.text=s
        status.visibility=if(s.isEmpty()) View.GONE else View.VISIBLE
        status.setTextColor(if(model.failure || s.startsWith("Błąd") || s.startsWith("Nie ") || s.startsWith("Błęd") || s.startsWith("Sprawdź")) danger else muted)
    }
    private fun page(title:String,home:Boolean=false,go:()->Unit={ lock() }) {
        cancelSearch()
        searchJob=null
        window.insetsController?.hide(WindowInsets.Type.ime())
        panel.removeAllViews()
        (panel.parent as ScrollView).scrollTo(0,0)
        back=go
        val head=row()
        if(!home) tool(head,R.drawable.ic_back,"Wstecz",go)
        label(title,head).apply {
            textSize=if(home) 29f else 21f
            setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL))
            setTextColor(ink)
        }
        if(home && model.unlocked) {
            tool(head,R.drawable.ic_bin,"Kosz") { bin=true; folder=null; list() }
            tool(head,R.drawable.ic_settings,"Ustawienia i kopie") { settings() }
        }
        if(model.unlocked) tool(head,R.drawable.ic_lock,"Zablokuj") { lock() }
        status=label("").apply { accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE; textSize=14f }
        showStatus(if(model.failure) "Błąd ostatniego zapisu. Sprawdź ostatnie zmiany." else "")
        model.notify=::showStatus
    }
    private fun error(s:String) { showStatus(s); (panel.parent as ScrollView).scrollTo(0,0) }
    private fun gate(existing:Boolean) {
        page("SilentNote",true) { finish() }
        val head=panel.getChildAt(0) as LinearLayout
        tool(head,if(dark) R.drawable.ic_sun else R.drawable.ic_moon,"Zmień motyw") { toggle(); gate(existing) }
        panel.addView(ImageView(this).apply { setImageResource(R.drawable.mark); contentDescription="Zamknięty notes" },
            LinearLayout.LayoutParams(-1,dp(72)).apply { topMargin=dp(if(existing) 56 else 12); bottomMargin=dp(16) })
        label(if(existing) "Odblokuj notes" else "Twój prywatny notes").apply {
            textSize=24f; setTextColor(ink); gravity=Gravity.CENTER; setTypeface(null,android.graphics.Typeface.BOLD)
        }
        if(!existing) label("Wybierz hasło od 16 do 256 znaków. Nie można go odzyskać. Przed odinstalowaniem zapisz kopię notesu.")
        val pass=field("Hasło główne",password=true)
        val confirm=if(existing) null else field("Powtórz hasło",password=true)
        val enter=button(if(existing) "Odblokuj" else "Utwórz notes",primary=true) {
            val p=pass.secret()
            val c=confirm?.secret()
            val ok=c==null || (validNewPassword(p) && p.contentEquals(c))
            c?.fill(' ')
            if(!ok) { p.fill(' '); error("Sprawdź długość i zgodność haseł."); return@button }
            connect(p) {
                if(existing) Vault.open(p,model.store.read())
                else {
                    check(!model.store.exists())
                    fresh(p,Book())
                }
            }
        }
        (confirm?:pass).setOnEditorActionListener { _,action,_ ->
            if(action==EditorInfo.IME_ACTION_DONE) { enter.performClick(); true } else false
        }
        if(existing && biometric.configured()) {
            if(biometric.available()) button("Odblokuj biometrycznie",id=R.drawable.ic_lock) {
                pass.text.clear()
                unlockBiometric()
            } else label("Biometria niedostępna. Użyj hasła głównego.")
        }
        if(!existing) {
            cloud()
            button("Przywróć kopię") { pick(2) }
        }
    }

    /** The system prompt must authorize the actual per-operation cipher.
     * Late callbacks after screen-off, lock, backgrounding or destruction are ignored. */
    private fun promptBiometric(cipher:Cipher,title:String,success:(Cipher)->Unit) {
        if(!foreground) { busy=false; return }
        cancelBiometric()
        val signal=CancellationSignal()
        bioSignal=signal
        window.insetsController?.hide(WindowInsets.Type.ime())
        val callbacks=object:BiometricPrompt.AuthenticationCallback() {
            private fun active()=foreground && bioSignal===signal && !signal.isCanceled
            override fun onAuthenticationError(code:Int,message:CharSequence) {
                if(!active()) return
                bioSignal=null
                busy=false
                error("Nie ukończono biometrii. Użyj hasła głównego lub spróbuj ponownie.")
            }
            override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult) {
                if(!active()) return
                bioSignal=null
                val authorised=result.cryptoObject?.cipher
                if(authorised==null || authorised!==cipher ||
                    result.authenticationType!=BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC) {
                    busy=false
                    error("Nie potwierdzono operacji biometrycznej. Użyj hasła.")
                    return
                }
                success(authorised)
            }
        }
        try {
            BiometricPrompt.Builder(this)
                .setTitle(title)
                .setSubtitle("SilentNote • użyj biometrii urządzenia")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setConfirmationRequired(true)
                .setNegativeButton("Anuluj",mainExecutor) { _,_ ->
                    if(bioSignal===signal) {
                        cancelBiometric()
                        busy=false
                        showStatus("Anulowano. Hasło nadal działa.")
                    }
                }
                .build().authenticate(BiometricPrompt.CryptoObject(cipher),signal,mainExecutor,callbacks)
        } catch(e:Exception) {
            if(bioSignal===signal) {
                cancelBiometric()
                busy=false
                error("Biometria niedostępna. Użyj hasła głównego.")
            }
        }
    }
    private fun unlockBiometric() {
        busy=true
        showStatus("Sprawdzanie biometrii…")
        model.work({ biometric.prepareUnlock(model.store.read()) }) { prepared ->
            prepared.onFailure {
                busy=false
                error("Biometria niedostępna lub zmieniona. Użyj hasła i skonfiguruj ją ponownie w ustawieniach.")
            }
            prepared.onSuccess { attempt ->
                promptBiometric(attempt.cipher,"Odblokuj notes") { cipher ->
                    model.work({ Vault.openWithBiometrics(model.store.read(),attempt.record,cipher) },
                        { it.first.close() }) { result ->
                        busy=false
                        result.onSuccess {
                            adopt(it)
                            if(pending!=null) transfer() else list()
                        }.onFailure { error("Nie udało się otworzyć notesu biometrycznie. Użyj hasła.") }
                    }
                }
            }
        }
    }
    private fun biometricSettings() {
        val configured=biometric.configured()
        val available=biometric.available()
        label(if(configured) "Biometria skonfigurowana na tym urządzeniu." else "Biometria wyłączona.")
        if(!available) label("Wymagana jest silna biometria zarejestrowana w ustawieniach Androida.")
        if(available) button(if(configured) "Skonfiguruj biometrię ponownie" else "Włącz biometrię") {
            page("Odblokowanie biometryczne") { settings() }
            label("Potwierdź obecne hasło notesu, a następnie biometrię w oknie Androida. Hasło pozostaje niezbędne do kopii zapasowych.")
            if(configured) label("Ponowna konfiguracja zastąpi wcześniejszy dostęp biometryczny.")
            val pass=field("Obecne hasło",password=true)
            button("Potwierdź hasło i włącz",primary=true) {
                val p=pass.secret()
                busy=true
                showStatus("Sprawdzanie hasła…")
                model.work({
                    try { Vault.open(p,model.store.read()).first.close() }
                    finally { p.fill(' ') }
                    biometric.prepareEnrollment()
                }) { result ->
                    result.onFailure {
                        busy=false
                        error("Nie udało się skonfigurować biometrii. Sprawdź hasło i ustawienia Androida.")
                    }
                    result.onSuccess { cipher ->
                        promptBiometric(cipher,"Włącz odblokowanie biometryczne") { authorised ->
                            model.finishBiometricEnrollment(biometric,authorised) { saved ->
                                busy=false
                                if(saved.isSuccess) {
                                    settings()
                                    showStatus("Biometria włączona. Zachowaj hasło główne.")
                                } else error("Nie udało się włączyć biometrii. Hasło nadal działa.")
                            }
                        }
                    }
                }
            }
            button("Wróć") { settings() }
        }
        if(configured) button("Wyłącz biometrię") {
            busy=true
            model.work({ biometric.disable() }) {
                busy=false
                settings()
                if(it.isSuccess) showStatus("Biometria wyłączona. Hasło nadal działa.")
                else error("Nie potwierdzono usunięcia klucza biometrycznego. Użyj hasła.")
            }
        }
    }
    private fun fresh(p:CharArray,b:Book):Pair<Vault,Book> {
        val key=Vault.create(p)
        try { biometric.disable(); model.store.commit(key.seal(b)) }
        catch(e:Throwable) { key.close(); throw e }
        return key to b
    }
    private fun connect(p:CharArray,task:()->Pair<Vault,Book>) {
        busy=true
        error("Otwieranie…")
        model.work({ try { task() } finally { p.fill(' ') } },{ it.first.close() }) {
            busy=false
            it.onSuccess { pair ->
                adopt(pair)
                if(pending!=null) transfer() else list()
            }.onFailure { error("Nie udało się otworzyć lub zapisać notesu. Sprawdź hasło i plik.") }
        }
    }
    private fun adopt(pair:Pair<Vault,Book>) {
        model.adopt(pair)
        resetTimer()
    }
    private fun folderButtons(parent:LinearLayout,folders:List<String>,select:(String)->Unit) {
        var offset=0
        fun next() {
            val end=minOf(offset+40,folders.size)
            while(offset<end) {
                val name=folders[offset++]
                button(name.ifEmpty { "Bez folderu" },parent) { select(name) }
            }
            if(offset<folders.size) button("Pokaż kolejne foldery",parent) {
                parent.removeViewAt(parent.childCount-1)
                next()
            }
        }
        next()
    }
    private fun list() {
        page(if(bin) "Kosz" else "Notatki",!bin) {
            if(bin) { bin=false; folder=null; list() } else lock()
        }
        val q=field("Szukaj w notatkach").apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon(R.drawable.ic_search,muted),null,null,null)
            compoundDrawablePadding=dp(10)
        }
        val bar=row()
        button(folder?.ifEmpty { "Bez folderu" }?:"Wszystkie",bar,id=R.drawable.ic_folder) {
            page("Foldery") { list() }
            button("Wszystkie") { folder=null; list() }
            val folders=book.notes.filter { it.trash==bin }.map { it.folder }.distinct().sorted()
            folderButtons(panel,folders) { folder=it; list() }
        }.apply { maxLines=1; ellipsize=TextUtils.TruncateAt.END; background=ripple(tint) }
        val sort=button(if(alpha) "Tytuł A–Z" else "Najnowsze",bar) {}
        if(!bin) button("Nowa notatka",primary=true,id=R.drawable.ic_plus) {
            if(book.notes.size<MAX_NOTES) edit(-1) else error("Limit 2048 notatek. Opróżnij kosz.")
        }
        val rows=row(vertical=true)
        val date=java.text.SimpleDateFormat("d MMM yyyy",java.util.Locale.forLanguageTag("pl-PL"))
        fun render(matches:List<Int>) {
            rows.removeAllViews()
            if(matches.isEmpty()) {
                label(when {
                    q.length()>0 -> "Brak wyników. Spróbuj krótszej frazy."
                    bin -> "Kosz jest pusty."
                    folder!=null -> "Ten folder jest pusty."
                    else -> "Tu pojawią się Twoje notatki."
                },rows).apply { gravity=Gravity.CENTER; setPadding(0,dp(36),0,0) }
            }
            var offset=0
            fun more() {
                val end=minOf(offset+40,matches.size)
                while(offset<end) {
                    val i=matches[offset++]
                    val n=book.notes[i]
                    val tile=row(rows,true).apply {
                        background=ripple(card)
                        setPadding(dp(14),dp(12),dp(14),dp(4))
                        isFocusable=true
                        setOnClickListener { if(isAttachedToWindow && !busy) { if(bin) trash(i) else edit(i) } }
                    }
                    label(n.title.ifBlank { "Bez tytułu" },tile).apply {
                        textSize=maxOf(19,book.size).toFloat()
                        setTypeface(null,android.graphics.Typeface.BOLD); setTextColor(ink)
                        maxLines=2; ellipsize=TextUtils.TruncateAt.END
                        if(n.pinned) {
                            setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,icon(R.drawable.ic_pin),null)
                            contentDescription="Przypięta, "+text
                        }
                        (layoutParams as LinearLayout.LayoutParams).bottomMargin=0
                    }
                    if(n.body.isNotBlank()) label(n.body.take(220).replace('\n',' ').trim(),tile).apply {
                        maxLines=2; ellipsize=TextUtils.TruncateAt.END
                        textSize=maxOf(16,book.size-2).toFloat()
                        (layoutParams as LinearLayout.LayoutParams).bottomMargin=dp(4)
                    }
                    label(date.format(java.util.Date(n.date))+if(n.folder.isBlank()) "" else "   ·   "+n.folder,tile).apply {
                        textSize=14f; setTextColor(accent); maxLines=1; ellipsize=TextUtils.TruncateAt.END
                    }
                }
                if(offset<matches.size) button("Pokaż kolejne",rows) { rows.removeViewAt(rows.childCount-1); more() }
            }
            more()
        }
        fun refresh() {
            cancelSearch()
            val text=q.text.toString()
            if(text.isEmpty()) {
                render(book.filter(bin,folder,text,alpha))
                return
            }
            val snapshot=book
            val deleted=bin
            val group=folder
            val byTitle=alpha
            val token=searchToken
            searchTask=finder.submit {
                val hits=snapshot.filter(deleted,group,text,byTitle)
                if(!Thread.currentThread().isInterrupted) main.post {
                    if(token==searchToken && q.isAttachedToWindow) render(hits)
                }
            }
        }
        sort.setOnClickListener {
            if(sort.isAttachedToWindow && !busy) {
                alpha=!alpha
                sort.text=if(alpha) "Tytuł A–Z" else "Najnowsze"
                refresh()
            }
        }
        val search=Runnable { if(q.isAttachedToWindow) refresh() }
        searchJob=search
        q.watch {
            cancelSearch()
            main.postDelayed(search,150)
        }
        refresh()
    }
    private fun setSaving(active:Boolean) {
        busy=active
        if(active) panel.findFocus()?.clearFocus()
        for(i in 0 until panel.childCount) {
            val control=panel.getChildAt(i)
            if(control is EditText || control is CheckBox) control.isEnabled=!active
        }
    }
    private fun saved(go:()->Unit) {
        if(!model.dirty) { go(); return }
        setSaving(true)
        model.save { ok ->
            setSaving(false)
            if(ok) go() else error("Błąd zapisu. Zwolnij miejsce i ponów przed wyjściem.")
        }
    }
    private fun applyBook(next:Book,go:()->Unit) {
        setSaving(true)
        showStatus("Zapisywanie…")
        model.transact(next) { ok ->
            setSaving(false)
            if(ok) { resetTimer(); go() }
            else error("Błąd zapisu. Nie wprowadzono zmiany. Zwolnij miejsce i ponów.")
        }
    }
    private fun edit(index:Int) {
        var i=index
        val n=book.notes.getOrNull(i)?:Note(folder=folder?:"")
        val capacity=book.capacityFor(i)
        var free=capacity-n.encodedSize()
        if(free<0) { error("Brak miejsca w notesie. Skróć wpisy lub opróżnij kosz."); return }
        page(if(i<0) "Nowa notatka" else "Notatka") { saved { list() } }
        val title=field("Tytuł",n.title,MAX_TITLE).apply { textSize=maxOf(23,book.size).toFloat(); setTypeface(null,android.graphics.Typeface.BOLD) }
        val body=field("Zacznij pisać…",n.body,MAX_BODY,multi=true).apply {
            minLines=7; gravity=Gravity.TOP or Gravity.START; textSize=book.size.toFloat()
            setLineSpacing(dp(3).toFloat(),1.08f)
        }
        val count=label("").apply { textSize=14f; gravity=Gravity.END }
        val group=field("Folder lub nowa nazwa",n.folder,MAX_FOLDER)
        var chooser:LinearLayout?=null
        val folders=book.notes.filter { !it.trash }.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
        if(folders.isNotEmpty()) button("Wybierz folder",id=R.drawable.ic_folder) {
            if(chooser!=null) { panel.removeView(chooser); chooser=null; return@button }
            val choices=row(vertical=true)
            chooser=choices
            panel.removeView(choices)
            panel.addView(choices,panel.indexOfChild(group)+2)
            folderButtons(choices,listOf("")+folders) { name ->
                if(utf8Size(name)-utf8Size(group.text)>free) {
                    error("Brak miejsca w notesie na tę nazwę folderu.")
                } else group.text.replace(0,group.length(),name)
                panel.removeView(choices)
                chooser=null
            }
        }
        val pin=add(CheckBox(this)).apply {
            setText(R.string.pin); isChecked=n.pinned; minHeight=dp(48)
            buttonTintList=android.content.res.ColorStateList.valueOf(accent)
        }
        model.notify={ if(model.failure && it.startsWith("Błąd")) error(it) else showStatus(it) }
        fun counter() { count.text=getString(R.string.character_count,Character.codePointCount(body.text,0,body.length())) }
        fun change() {
            counter()
            val items=book.notes.toMutableList()
            val item=Note(title.text.toString(),body.text.toString(),group.text.toString(),
                pin.isChecked,false,System.currentTimeMillis())
            free=capacity-item.encodedSize()
            if(i<0) { i=items.size; items.add(item) } else items[i]=item
            model.update(book.copy(notes=items))
        }
        counter()
        val budget=InputFilter { source,start,end,dest,from,to ->
            if(fitsChange(free,source,start,end,dest,from,to)) null else {
                Toast.makeText(this,"Limit 4 MiB. Skróć tekst lub opróżnij kosz.",Toast.LENGTH_LONG).show()
                dest.subSequence(from,to)
            }
        }
        listOf(title,body,group).forEach { field ->
            field.filters=field.filters+budget
            field.watch { change() }
        }
        pin.setOnCheckedChangeListener { button,_-> if(button.isAttachedToWindow) change() }
        button("Zapisz i wróć",primary=true) { saved { list() } }
        button("Przenieś do kosza") {
            saved {
                if(i<0) list() else {
                    val items=book.notes.toMutableList()
                    items[i]=items[i].copy(trash=true,date=System.currentTimeMillis())
                    applyBook(book.copy(notes=items)) { list() }
                }
            }
        }.setTextColor(danger)
    }
    private fun trash(i:Int) {
        page("Kosz") { list() }
        val n=book.notes[i]
        label(n.title)
        label("Usunięcie nie zmienia wcześniejszych kopii i nie gwarantuje wymazania pamięci flash.")
        fun applyChange(remove:Boolean) {
            val items=book.notes.toMutableList()
            if(remove) items.removeAt(i) else items[i]=n.copy(trash=false)
            applyBook(book.copy(notes=items)) { list() }
        }
        button("Przywróć") { applyChange(false) }
        button("Usuń na stałe") {
            page("Potwierdzić usunięcie?") { trash(i) }
            button("Tak, usuń") { applyChange(true) }
            button("Anuluj") { list() }
        }
        button("Wróć") { list() }
    }
    private fun settings() {
        page("Ustawienia") { list() }
        section("Wygląd")
        val modes=row()
        button("Ciemny",modes,dark,R.drawable.ic_moon) { if(!dark) { toggle(); settings() } }
        button("Jasny",modes,!dark,R.drawable.ic_sun) { if(dark) { toggle(); settings() } }
        label("Tak wygląda tekst notatki.").textSize=book.size.toFloat()
        button("Tekst • ${book.size} sp") {
            val size=when(book.size) { 18->22; 22->26; 26->14; else->18 }
            applyBook(book.copy(size=size)) { settings() }
        }
        section("Prywatność")
        button("Blokada po ${book.timeout} s") {
            val seconds=when(book.timeout) { 60->120; 120->300; 300->30; else->60 }
            applyBook(book.copy(timeout=seconds)) { settings() }
        }
        button("Zmień hasło") {
            page("Zmiana hasła") { settings() }
            label("Minimum 16 znaków. Starsze kopie nadal wymagają poprzedniego hasła.")
            val old=field("Obecne hasło",password=true)
            val one=field("Nowe hasło",password=true)
            val two=field("Powtórz nowe hasło",password=true)
            button("Zatwierdź zmianę") {
                val p=one.secret()
                val c=two.secret()
                val previous=old.secret()
                val valid=validNewPassword(p) && p.contentEquals(c)
                c.fill(' ')
                if(!valid) {
                    previous.fill(' '); p.fill(' '); error("Sprawdź długość i zgodność haseł.")
                } else connect(p) {
                    val pair=try { Vault.open(previous,model.store.read()) } finally { previous.fill(' ') }
                    pair.first.close()
                    fresh(p,pair.second)
                }
            }
        }
        section("Odblokowanie biometryczne")
        biometricSettings()
        section("Kopie zapasowe")
        cloud()
        button("Eksportuj .snote") { pick(1) }
        label("Przed importem wyeksportuj obecny notes. Przywracanie zastępuje cały notes wraz z hasłem.")
        button("Importuj .snote") { pick(2) }
        val info=packageManager.getPackageInfo(packageName,PackageManager.PackageInfoFlags.of(0L))
        label("SilentNote ${info.versionName}").gravity=Gravity.CENTER
        label(getString(R.string.app_author)).gravity=Gravity.CENTER
        button("Wróć") { list() }
    }
    private fun cloud() {
        label("Wybór chmury może wysłać zaszyfrowany plik do sieci. Do kopii offline wybierz pamięć lokalną lub USB. Po powrocie odblokuj notes.")
    }
    private fun pick(code:Int) {
        pending=null
        val intent=Intent(if(code==1) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type=if(code==1) "application/octet-stream" else "*/*"
        if(code==1) intent.putExtra(Intent.EXTRA_TITLE,"SilentNote_${LocalDate.now()}.snote")
        try { startActivityForResult(intent,code) } catch(e:ActivityNotFoundException) { lock(); Toast.makeText(this,"Brak wyboru plików.",Toast.LENGTH_LONG).show() }
        catch(e:SecurityException) { lock(); Toast.makeText(this,"System zablokował wybór pliku.",Toast.LENGTH_LONG).show() }
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        pending=null
        val uri=data?.data
        if(resultCode!=RESULT_OK || uri?.scheme!="content" || uri.authority.isNullOrBlank() || requestCode !in 1..2) { lock(); return }
        lock(requestCode to uri)
    }
    private fun transfer() {
        val (code,uri)=pending?:return
        pending=null
        if(code==1) {
            page("Eksport") { list() }
            button("Zapisz zaszyfrowaną kopię") {
                busy=true
                model.work({
                    val bytes=model.store.read()
                    checkNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                    require(bytes.contentEquals(bounded(checkNotNull(contentResolver.openInputStream(uri)))))
                }) {
                    busy=false
                    error(if(it.isSuccess) "Zapisano i sprawdzono kopię." else "Nie udało się potwierdzić kopii. Zachowaj poprzednią.")
                }
            }
            button("Wróć") { list() }
        } else {
            page("Przywracanie")
            val p=field("Hasło kopii",password=true)
            button("Sprawdź kopię") {
                busy=true
                val password=p.secret()
                model.work({
                    try {
                        val bytes=bounded(checkNotNull(contentResolver.openInputStream(uri)))
                        bytes to Vault.open(password,bytes)
                    } finally { password.fill(' ') }
                },{ it.second.first.close() }) { result ->
                    busy=false
                    result.onFailure { error("Błędne hasło lub kopia. Nie zmieniono notesu.") }
                    result.onSuccess {
                        encrypted=it.first
                        candidate=it.second
                        resetTimer()
                        confirmImport()
                    }
                }
            }
            button("Anuluj") { lock() }
        }
    }
    private fun confirmImport() {
        val existing=model.unlocked
        val imported=checkNotNull(candidate)
        val bytes=checkNotNull(encrypted)
        page(if(existing) "Zastąpić cały notes?" else "Przywrócić notes?")
        label("Zweryfikowana kopia • wpisy z koszem ${imported.second.notes.size}. Po przywróceniu używaj hasła kopii.")
        if(existing) button("Anuluj i wyeksportuj obecny notes") {
            imported.first.close()
            candidate=null
            encrypted=null
            pick(1)
        }
        button("Potwierdzam przywrócenie") {
            busy=true
            model.work({
                check(existing || !model.store.exists())
                // A restored snapshot may use the same header; revoke explicitly.
                biometric.disable()
                model.store.commit(bytes)
            }) {
                busy=false
                if(it.isSuccess) {
                    adopt(imported)
                    candidate=null
                    encrypted=null
                    list()
                } else error("Błąd zapisu. Nie przywrócono kopii.")
            }
        }
        button("Anuluj") { lock() }
    }
}
