package com.silentpocket.app.scan

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import com.silentpocket.app.data.newRecordId
import com.silentpocket.app.vault.VaultAction
import com.silentpocket.app.vault.VaultRepository
import com.silentpocket.app.vault.VaultUnreadable
import com.silentpocket.app.vault.normalizeName
import com.silentpocket.app.vault.sampleSize
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal data class ScanPage(val id: String, val size: Long)

internal data class ScanCrop(
    val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f,
    val contrast: Float = 1f
) {
    fun rectangle(width: Int, height: Int): RectF = RectF(
        left.coerceIn(0f, .45f) * width, top.coerceIn(0f, .45f) * height,
        (1f - right.coerceIn(0f, .45f)) * width, (1f - bottom.coerceIn(0f, .45f)) * height
    )
}

internal fun contrastValues(value: Float): FloatArray {
    val strength = value.coerceIn(.6f, 2f)
    val adjust = (1f - strength) * 127.5f
    return floatArrayOf(
        strength, 0f, 0f, 0f, adjust,
        0f, strength, 0f, 0f, adjust,
        0f, 0f, strength, 0f, adjust,
        0f, 0f, 0f, 1f, 0f
    )
}

internal object ScanImages {
    fun decode(bytes: ByteArray, angle: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw VaultUnreadable()
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 1840)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw VaultUnreadable()
        val oriented = rotate(bitmap, angle)
        if (oriented !== bitmap) bitmap.recycle()
        return oriented
    }

    fun rotate(bitmap: Bitmap, angle: Int): Bitmap {
        if (angle % 360 == 0) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
            Matrix().apply { setRotate(angle.toFloat()) }, true)
    }

    fun render(bitmap: Bitmap, crop: ScanCrop): Bitmap {
        val area = crop.rectangle(bitmap.width, bitmap.height)
        val width = area.width().toInt().coerceAtLeast(1)
        val height = area.height().toInt().coerceAtLeast(1)
        val output = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(contrastValues(crop.contrast)))
        }
        Canvas(output).drawBitmap(bitmap, -area.left, -area.top, paint)
        return output
    }
}

internal class ScanRepository(private val vault: VaultRepository) {
    suspend fun stage(token: Long, image: Bitmap, crop: ScanCrop): ScanPage {
        val id = newRecordId()
        try {
            return vault.write(token) { key, tick ->
                val processed = ScanImages.render(image, crop)
                try {
                    val size = vault.scanPages.write(id, key, tick) { encrypted ->
                        if (!processed.compress(Bitmap.CompressFormat.JPEG, 88, encrypted)) {
                            throw IOException("Cannot encode scan page")
                        }
                    }
                    ScanPage(id, size)
                } finally {
                    processed.recycle()
                }
            }
        } catch (failure: Throwable) {
            discard(listOf(id))
            throw failure
        }
    }

    suspend fun pdf(
        token: Long, title: String, pages: List<ScanPage>, parent: String?, progress: (Int, Int) -> Unit
    ) {
        if (pages.isEmpty() || pages.size > MAX_PAGES) throw VaultAction()
        val titleWithExtension = if (title.endsWith(".pdf", ignoreCase = true)) title else "$title.pdf"
        val name = normalizeName(titleWithExtension, "scan.pdf")
        vault.createGenerated(token, name, "application/pdf", parent) { key, tick, encrypted ->
            val document = PdfDocument()
            try {
                for ((index, entry) in pages.withIndex()) {
                    tick()
                    progress(index + 1, pages.size)
                    val bitmap = vault.scanPages.openVerified(entry.id, key, entry.size, tick).use {
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeStream(it.stream(), null, options)
                        options.inJustDecodeBounds = false
                        options.inSampleSize = sampleSize(options.outWidth, options.outHeight, 1600)
                        options.inPreferredConfig = Bitmap.Config.RGB_565
                        BitmapFactory.decodeStream(it.stream(), null, options) ?: throw VaultUnreadable()
                    }
                    val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                    try {
                        val scale = minOf(555f / bitmap.width, 802f / bitmap.height)
                        val width = bitmap.width * scale
                        val height = bitmap.height * scale
                        val x = (595f - width) / 2
                        val y = (842f - height) / 2
                        page.canvas.drawBitmap(bitmap, null, RectF(x, y, x + width, y + height),
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    } finally {
                        document.finishPage(page)
                    }

                }
                tick()
                document.writeTo(encrypted)
            } finally {
                document.close()
            }
        }
    }

    suspend fun discard(ids: Collection<String>) = withContext(NonCancellable + Dispatchers.IO) {
        ids.forEach(vault.scanPages::erase)
    }

    companion object {
        const val MAX_PAGES = 12
    }
}
