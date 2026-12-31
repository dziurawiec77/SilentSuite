package com.silentpocket.app.vault

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One disposable isolated process per document. No Room, Keystore or storage path. */
class PdfService : Service() {
    private var pdf: PdfRenderer? = null
    private val watchdog = Executors.newSingleThreadScheduledExecutor()

    // Native PdfRenderer may never return. An isolated process can terminate itself;
    // a coroutine timeout alone cannot stop a synchronous Binder transaction.
    private fun <T> bounded(action: () -> T): T {
        val timer = watchdog.schedule({ android.os.Process.killProcess(android.os.Process.myPid()) },
            10, TimeUnit.SECONDS)
        try { return action() } finally { timer.cancel(false) }
    }

    private val binder = object : IPageRenderer.Stub() {
        override fun open(document: ParcelFileDescriptor): Int = bounded {
            synchronized(this@PdfService) {
                try {
                    check(pdf == null)
                    val opened = PdfRenderer(document)
                    pdf = opened
                    opened.pageCount
                } catch (_: Exception) {
                    document.close()
                    0
                }
            }
        }

        override fun render(index: Int): Bitmap = bounded {
            synchronized(this@PdfService) {
                val current = checkNotNull(pdf)
                require(index in 0 until current.pageCount)
                current.openPage(index).use { page ->
                    require(page.width > 0 && page.height > 0)
                    val scale = 1600f / maxOf(page.width, page.height)
                    val result = createBitmap((page.width * scale).toInt().coerceIn(1, 1600),
                        (page.height * scale).toInt().coerceIn(1, 1600), Bitmap.Config.ARGB_8888)
                    try {
                        result.eraseColor(Color.WHITE)
                        page.render(result, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        result.asShared()
                    } finally {
                        result.recycle()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        // Do not wait on a monitor held by a blocked native call on the service main
        // thread. This service is isolated and exclusive to one document.
        android.os.Process.killProcess(android.os.Process.myPid())
        super.onDestroy()
    }
}

internal class PdfConnection(private val context: Context) : ServiceConnection, Closeable {
    private val ready = CompletableDeferred<IPageRenderer>()
    private val bindingLock = Any()
    private val closed = AtomicBoolean(false)
    private val bound = AtomicBoolean(false)
    private val calls = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "silentpocket-pdf-call").apply { isDaemon = true }
    }
    private lateinit var renderer: IPageRenderer

    suspend fun open(descriptor: ParcelFileDescriptor): Int = try {
        val name = "doc" + UUID.randomUUID().toString().replace("-", "")
        synchronized(bindingLock) {
            if (closed.get() || !context.bindIsolatedService(Intent(context, PdfService::class.java),
                    Context.BIND_AUTO_CREATE, name, context.mainExecutor, this)) throw VaultUnreadable()
            bound.set(true)
        }
        renderer = withTimeout(8_000) { ready.await() }
        // Keep the worker's own fd valid until the Binder transaction finishes.
        val duplicate = ParcelFileDescriptor.dup(descriptor.fileDescriptor)
        val pages = call(disposeBeforeRun = { duplicate.close() }) {
            duplicate.use { renderer.open(it) }
        }
        if (pages <= 0) throw VaultUnreadable()
        pages
    } catch (failure: Throwable) {
        close()
        throw failure
    }

    suspend fun render(index: Int): Bitmap = try {
        call(disposeResult = { it: Bitmap -> it.recycle() }) {
            renderer.render(index) ?: throw VaultUnreadable()
        }
    } catch (failure: Throwable) {
        close()
        throw failure
    }

    private suspend fun <T> call(
        disposeBeforeRun: () -> Unit = {},
        disposeResult: (T) -> Unit = {},
        action: () -> T
    ): T = withTimeout(12_000) {
        suspendCancellableCoroutine { continuation ->
            if (closed.get()) {
                disposeBeforeRun()
                continuation.resumeWithException(VaultUnreadable())
                return@suspendCancellableCoroutine
            }
            try {
                calls.execute {
                    if (!continuation.isActive) {
                        disposeBeforeRun()
                        return@execute
                    }
                    try {
                        val value = action()
                        continuation.resume(value) { _, undelivered, _ -> disposeResult(undelivered) }
                    } catch (failure: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(failure)
                    }
                }
            } catch (failure: Exception) {
                disposeBeforeRun()
                continuation.resumeWithException(failure)
            }
        }
    }

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        ready.complete(IPageRenderer.Stub.asInterface(service))
    }

    override fun onServiceDisconnected(name: ComponentName) {
        ready.completeExceptionally(VaultUnreadable())
        close()
    }

    override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
    override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        ready.cancel()
        synchronized(bindingLock) {
            if (bound.compareAndSet(true, false)) {
                try { context.unbindService(this) } catch (_: IllegalArgumentException) { }
            }
        }
        // Tasks already queued run solely to release their descriptors. The isolated
        // service watchdog also bounds a call still blocked in native Binder code.
        calls.shutdown()
    }
}
