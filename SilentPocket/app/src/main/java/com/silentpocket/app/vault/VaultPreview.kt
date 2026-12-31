package com.silentpocket.app.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal sealed interface VaultPreview : Closeable {
    class Image(val bitmap: Bitmap) : VaultPreview {
        override fun close() = Unit
    }

    class Pdf(
        private val renderer: PdfConnection,
        val pages: Int,
        private val source: VerifiedFile,
        private val worker: HandlerThread
    ) : VaultPreview {
        suspend fun page(number: Int): Bitmap {
            if (number !in 0 until pages) throw VaultAction()
            return renderer.render(number)
        }

        override fun close() {
            try {
                renderer.close()
            } finally {
                try {
                    source.close()
                } finally {
                    worker.quitSafely()
                }
            }
        }
    }
}

internal class VaultPreviewLoader(private val context: Context, private val vault: VaultRepository) {
    suspend fun show(token: Long, id: String, onPreview: suspend (VaultPreview) -> Unit) {
        val scope = currentCoroutineContext()
        var opened: VaultPreview? = null
        try {
            val result = withContext(Dispatchers.IO) {
                val (item, file) = vault.openVerified(token, id) { scope.ensureActive() }
                try {
                    val preview = when {
                        item.mime == "application/pdf" -> createPdf(file)
                        item.previewable -> file.use { VaultPreview.Image(decodeImage(it)) }
                        else -> throw VaultAction()
                    }
                    opened = preview
                    preview
                } catch (failure: Throwable) {
                    file.close()
                    throw failure
                }
            }
            onPreview(result)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
        }
    }

    private suspend fun createPdf(source: VerifiedFile): VaultPreview.Pdf {
        val service = context.getSystemService(StorageManager::class.java) ?: throw VaultUnreadable()
        val worker = HandlerThread("silentpocket-pdf-reads").apply { start() }
        val renderer = PdfConnection(context)
        try {
            val descriptor = service.openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,
                object : ProxyFileDescriptorCallback() {
                    override fun onGetSize(): Long = source.size

                    override fun onRead(offset: Long, size: Int, data: ByteArray): Int = try {
                        source.readAt(offset, data, 0, size)
                    } catch (failure: Exception) {
                        throw ErrnoException("read", OsConstants.EIO, failure)
                    }

                    override fun onRelease() {
                        try {
                            source.close()
                        } catch (_: IOException) {
                        }
                    }
                },
                Handler(worker.looper)
            )
            val pages = checkNotNull(descriptor).use { renderer.open(it) }
            return VaultPreview.Pdf(renderer, pages, source, worker)
        } catch (failure: Throwable) {
            try {
                renderer.close()
            } finally {
                worker.quitSafely()
            }
            throw failure
        }
    }

    private fun decodeImage(source: VerifiedFile): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(source.stream(), null, bounds)
        if (bounds.outWidth !in 1..65535 || bounds.outHeight !in 1..65535 ||
            bounds.outWidth.toLong() * bounds.outHeight > 120_000_000L ||
            bounds.outMimeType !in setOf("image/jpeg", "image/png", "image/webp")) throw VaultUnreadable()
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 2000)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeStream(source.stream(), null, options) ?: throw VaultUnreadable()
        val orientation = try {
            ExifInterface(source.stream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        if (matrix.isIdentity) return bitmap
        val corrected = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (corrected !== bitmap) bitmap.recycle()
        return corrected
    }
}

internal fun sampleSize(width: Int, height: Int, edge: Int): Int {
    var sample = 1
    while (maxOf(width, height) / sample > edge) sample *= 2
    return sample
}
