package pl.silentnote

import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    private val dir=Files.createTempDirectory("snote-test").toFile()
    private val password="synthetic-demo-1234".toCharArray()
    private val first=Book(listOf(Note("Pierwsza")))
    private val last=Book(listOf(Note("Ostatnia")))
    private val jobs=ArrayDeque<Runnable>()
    private val events=ArrayDeque<Runnable>()
    private val delayed=ArrayDeque<Runnable>()
    private val clock=object:UiQueue {
        override fun post(job:Runnable,delayMs:Long) {
            when(delayMs) {
                0L -> events.addLast(job)
                450L -> delayed.addLast(job)
                else -> fail("Unexpected delay")
            }
        }
        override fun cancel(job:Runnable) { delayed.remove(job) }
    }
    private val model=NotebookModel(Store(dir),clock,Executor { jobs.addLast(it) })
    private val vault=Vault.create(password)
    init {
        model.store.commit(vault.seal(Book()))
        model.adopt(vault to Book())
    }
    private fun runDisk() { jobs.removeFirst().run() }
    private fun runUi() { events.removeFirst().run() }
    private fun tick() { delayed.removeFirst().run() }
    private fun onDisk():Book {
        val (key,value)=Vault.open(password,model.store.read())
        key.close()
        return value
    }
    private fun failNextWrite() { assertTrue(File(dir,"notes.new").mkdir()) }
    @After fun finish() { vault.close(); dir.deleteRecursively() }

    @Test fun debounceAndManualSaveJoin() {
        model.update(first)
        model.update(last)
        assertEquals(1,delayed.size)
        tick()
        var replies=0
        model.save { assertTrue(it); replies++ }
        assertEquals(1,jobs.size)
        runDisk(); runUi()
        assertEquals(1,replies)
        assertFalse(model.dirty)
        assertEquals(last,onDisk())
        model.save { assertTrue(it); replies++ }
        assertEquals(2,replies)
        assertTrue(jobs.isEmpty())
    }

    @Test fun staleSaveNeverCompletesNewerEdit() {
        model.update(first); tick(); runDisk()
        model.update(last)
        var saved=false
        model.save { saved=it }
        runUi()
        assertFalse(saved)
        assertTrue(model.dirty)
        runDisk(); runUi()
        assertTrue(saved)
        assertEquals(last,onDisk())
    }

    @Test fun failedSaveKeepsDraftAndRetryWorks() {
        model.update(first)
        failNextWrite()
        var result:Boolean?=null
        model.save { result=it }
        runDisk(); runUi()
        assertEquals(false,result)
        assertTrue(model.failure && model.dirty)
        assertEquals(first,model.book)
        assertEquals(Book(),onDisk())
        model.save { result=it }
        runDisk(); runUi()
        assertEquals(true,result)
        assertFalse(model.failure || model.dirty)
        assertEquals(first,onDisk())
    }

    @Test fun lockFlushesBeforeClosingAndCancelsNavigation() {
        model.update(first)
        model.save { fail("Detached screen received callback") }
        model.lock()
        assertFalse(model.unlocked)
        assertEquals(Book(),model.book)
        assertEquals(2,jobs.size)
        assertTrue(delayed.isEmpty())
        runDisk(); runDisk(); runUi()
        assertEquals(first,onDisk())
        assertThrows(IllegalStateException::class.java){vault.seal(first)}
        assertTrue(jobs.isEmpty())
    }

    @Test fun lockInsideDebounceSavesLatest() {
        model.update(first); tick()
        model.update(last); model.lock(); model.lock()
        while(jobs.isNotEmpty()) runDisk()
        while(events.isNotEmpty()) runUi()
        assertTrue(delayed.isEmpty())
        assertEquals(last,onDisk())
        assertFalse(model.failure)
    }

    @Test fun lockReportsDiskFailure() {
        model.update(first); tick()
        failNextWrite()
        model.lock()
        runDisk(); runDisk(); runUi()
        assertTrue(model.failure)
        assertEquals(Book(),onDisk())
    }

    @Test fun failedTransactionRollsBackAndDoesNotScheduleAnotherWrite() {
        val next=first.copy(size=26,timeout=120)
        failNextWrite()
        model.transact(next) { assertFalse(it) }
        runDisk(); runUi()
        assertEquals(Book(),onDisk())
        assertEquals(Book(),model.book)
        assertFalse(model.dirty)
        assertTrue(jobs.isEmpty() && delayed.isEmpty())
        model.transact(next) { assertTrue(it) }
        runDisk(); runUi()
        assertEquals(next,model.book)
        assertEquals(next,onDisk())
    }

    @Test fun ignoresLateResultAndClosesUnusedVault() {
        var discarded=false
        model.work({Vault.open(password,model.store.read())},{it.first.close();discarded=true}) {
            fail("Old session revived")
        }
        runDisk(); model.lock(); runUi(); runDisk()
        assertTrue(discarded)
        assertFalse(model.unlocked)
    }

    @Test fun invalidStorePathDoesNotLookEmpty() {
        val child=File(dir,"other")
        val other=Store(child)
        assertFalse(other.exists())
        assertTrue(File(child,"notes.bin").mkdirs())
        assertThrows(IllegalStateException::class.java){other.exists()}
    }
}
