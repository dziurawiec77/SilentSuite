package com.silentpocket.app.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class SessionClosed : IllegalStateException()

/** The UI receives only an opaque generation number. */
internal class VaultSession {
    private val active = MutableStateFlow<Long?>(null)
    val opened = active.asStateFlow()

    private var generation = 0L
    private var key: ByteArray? = null

    @Synchronized
    fun ticket(): Long = generation

    @Synchronized
    fun open(ticket: Long, material: ByteArray): Boolean {
        require(material.size == AesGcm.KEY_BYTES)
        if (ticket != generation || key != null) return false
        key = material.copyOf()
        active.value = ++generation
        return true
    }

    @Synchronized
    fun copyKey(token: Long): ByteArray {
        if (active.value != token) throw SessionClosed()
        return key?.copyOf() ?: throw SessionClosed()
    }

    @Synchronized
    fun close(): Unit {
        key?.fill(0)
        key = null
        generation++
        active.value = null
    }
}
