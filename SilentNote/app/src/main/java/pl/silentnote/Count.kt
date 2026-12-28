package pl.silentnote

const val LIMIT = 4 * 1024 * 1024
// v1: 108 bytes up to the encrypted book, then a 16-byte authentication tag.
const val MAX_BOOK_BYTES = LIMIT - 124
const val MAX_NOTES = 2048
const val MAX_TITLE = 256
const val MAX_BODY = 262144
const val MAX_FOLDER = 128
const val BOOK_HEADER = 12
const val NOTE_HEADER = 22 // three lengths, timestamp, two flags

/** Count UTF-8 bytes without allocating a second copy of the note. */
fun utf8Size(value: CharSequence, from: Int = 0, to: Int = value.length): Int {
    var count = 0
    var i = from
    while (i < to) {
        val c = value[i++]
        count += when {
            c.code < 0x80 -> 1
            c.code < 0x800 -> 2
            c.isHighSurrogate() -> {
                require(i < to && value[i++].isLowSurrogate())
                4
            }
            c.isLowSurrogate() -> throw IllegalArgumentException("Invalid UTF-16")
            else -> 3
        }
    }
    return count
}

fun Note.encodedSize(): Int {
    require(title.length <= MAX_TITLE && body.length <= MAX_BODY && folder.length <= MAX_FOLDER)
    return NOTE_HEADER + utf8Size(title) + utf8Size(body) + utf8Size(folder)
}

fun Book.encodedSize(): Int {
    require(notes.size <= MAX_NOTES && size in 14..32 && timeout in 15..600)
    var total = BOOK_HEADER
    for (note in notes) {
        total += note.encodedSize()
        require(total <= MAX_BOOK_BYTES)
    }
    return total
}

/** Reserve space for every other note, including the trash. */
fun Book.capacityFor(index: Int): Int {
    require(index == -1 || index in notes.indices)
    if (index == -1 && notes.size >= MAX_NOTES) return 0
    return MAX_BOOK_BYTES - encodedSize() + (notes.getOrNull(index)?.encodedSize() ?: 0)
}

fun fitsChange(free: Int, source: CharSequence, start: Int, end: Int,
               dest: CharSequence, from: Int, to: Int): Boolean = try {
    utf8Size(source, start, end) - utf8Size(dest, from, to) <= free
} catch (_: IllegalArgumentException) {
    false // Partial surrogate pair, e.g. an IME attempting to split an emoji.
}

fun validNewPassword(value: CharArray): Boolean =
    value.size in 16..256 && Character.codePointCount(value, 0, value.size) >= 16
