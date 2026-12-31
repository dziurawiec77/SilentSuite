package com.silentpocket.app.security

internal data class RetryWindow(val attempts: Int = 0, val recordedAt: Long = 0, val boot: Int = -1) {
    private val delayMillis: Long
        get() = if (attempts < 3) 0 else (2_000L shl (attempts - 3).coerceIn(0, 8))
            .coerceAtMost(300_000L)

    fun onBoot(now: Long, bootCount: Int): RetryWindow {
        if (attempts == 0) return this
        return if (boot != bootCount || now < recordedAt) copy(recordedAt = now, boot = bootCount)
        else this
    }

    fun remaining(now: Long): Long = (delayMillis - (now - recordedAt)).coerceAtLeast(0)

    fun begin(now: Long, bootCount: Int): RetryWindow =
        RetryWindow((attempts + 1).coerceAtMost(11), now, bootCount)
}
