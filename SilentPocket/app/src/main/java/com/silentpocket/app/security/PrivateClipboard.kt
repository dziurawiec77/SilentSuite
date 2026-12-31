package com.silentpocket.app.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import java.util.UUID

/** Main thread. Retains a random marker only, never a copy of the user's text. */
internal class PrivateClipboard(context: Context) {
    private val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
    private val handler = Handler(Looper.getMainLooper())
    private var marker: String? = null
    private var deadline = 0L
    private val expiry = Runnable { clearExpired() }

    fun copy(text: String): Boolean {
        if (text.isEmpty()) return false
        val id = UUID.randomUUID().toString()
        val entry = ClipData.newPlainText("SilentPocket", text)
        entry.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
            putString(MARKER, id)
        }
        return try {
            clipboard.setPrimaryClip(entry)
            marker = id
            deadline = SystemClock.elapsedRealtime() + 30_000
            handler.removeCallbacks(expiry)
            handler.postDelayed(expiry, 30_000)
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    fun clearExpired(force: Boolean = false) {
        val expected = marker ?: return
        if (force) deadline = 0
        if (SystemClock.elapsedRealtime() < deadline) return
        try {
            val current = clipboard.primaryClipDescription ?: return
            if (current.extras?.getString(MARKER) == expected) clipboard.clearPrimaryClip()
            marker = null
            handler.removeCallbacks(expiry)
        } catch (_: RuntimeException) {
            // Access in background may be denied. Retry when the app regains focus.
        }
    }

    private companion object {
        const val MARKER = "com.silentpocket.app.CLIP_ID"
    }
}
