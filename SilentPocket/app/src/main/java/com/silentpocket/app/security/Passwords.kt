package com.silentpocket.app.security

import java.security.SecureRandom

internal object Passwords {
    private val random = SecureRandom()
    const val ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789!#%+,-.:=?@_"

    fun generate(length: Int): String {
        require(length in 12..64)
        return buildString(length) {
            repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }
    }
}
