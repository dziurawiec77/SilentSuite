package pl.silentnote

import java.util.concurrent.Executor
import java.util.concurrent.Executors

private val diskQueue = Executors.newSingleThreadExecutor()

interface UiQueue {
    fun post(job: Runnable, delayMs: Long = 0)
    fun cancel(job: Runnable)
}

/** All mutable state belongs to the UI thread. Disk operations run in FIFO order. */
class NotebookModel(val store: Store, private val ui: UiQueue, private val disk: Executor = diskQueue) {
    var book = Book()
        private set
    private var vault: Vault? = null
    val unlocked get() = vault != null
    private var epoch = 0L
    var failure = false
        private set
    var notify: (String) -> Unit = {}
    var dirty = false
        private set
    private class Write { var finalWrite = false }
    private var current: Write? = null
    private var waiting: ((Boolean) -> Unit)? = null
    private val later = Runnable { flush() }

    fun adopt(pair: Pair<Vault, Book>) {
        check(!dirty && current == null)
        epoch++
        vault?.close()
        vault = pair.first
        book = pair.second
        failure = false
    }

    fun update(next: Book) {
        check(unlocked)
        book = next
        dirty = true
        // A callback for an older snapshot must never complete this edit.
        current = null
        notify("Oczekuje na zapis")
        ui.cancel(later)
        ui.post(later, 450)
    }

    fun <T> work(task: () -> T, discard: (T) -> Unit = {}, done: (Result<T>) -> Unit) {
        val token = epoch
        disk.execute {
            val result = runCatching(task)
            ui.post(Runnable {
                if (token == epoch) done(result) else result.onSuccess(discard)
            })
        }
    }

    internal fun finishBiometricEnrollment(access:BiometricAccess,cipher:javax.crypto.Cipher,done:(Result<Unit>)->Unit) {
        val session=checkNotNull(vault)
        check(!dirty && current==null)
        work({ access.finishEnrollment(session,cipher,store.read()) },done=done)
    }

    // Settings, delete and restore start with a clean book. Only expose a committed change.
    fun transact(next: Book, done: (Boolean) -> Unit) {
        val session = checkNotNull(vault)
        check(!dirty)
        work({ store.commit(session.seal(next)) }) {
            if (it.isSuccess) book = next
            done(it.isSuccess)
        }
    }

    fun save(done: (Boolean) -> Unit) {
        check(waiting == null)
        if (!dirty) return done(true)
        waiting = done
        flush()
    }

    private fun flush() {
        ui.cancel(later)
        val session = vault ?: return
        if (!dirty || current != null) return
        val snapshot = book
        val write = Write()
        current = write
        notify("Zapisywanie…")
        disk.execute {
            val ok = runCatching { store.commit(session.seal(snapshot)) }.isSuccess
            ui.post(Runnable {
                if (current === write) {
                    current = null
                    dirty = !ok
                    failure = !ok
                    val callback = waiting
                    waiting = null
                    notify(if (ok) "Zapisano" else "Błąd zapisu. Zwolnij miejsce i ponów przed wyjściem.")
                    callback?.invoke(ok)
                } else if (write.finalWrite && !ok) {
                    failure = true
                    notify("Ostatnie zmiany nie zostały zapisane.")
                }
            })
        }
    }

    fun lock() {
        notify = {}
        waiting = null
        flush()
        current?.finalWrite = true
        current = null
        vault?.let { session -> disk.execute { session.close() } }
        epoch++
        vault = null
        book = Book()
        dirty = false
    }
}
