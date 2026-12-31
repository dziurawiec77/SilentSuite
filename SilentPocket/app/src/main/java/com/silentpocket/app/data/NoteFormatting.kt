package com.silentpocket.app.data

internal enum class NoteFormat(val marker: String, val inline: Boolean = false) {
    BOLD("**", true), ITALIC("_", true), HEADING("# "), LIST("- "), CHECKLIST("- [ ] ")
}

internal data class FormatEdit(val text: String, val start: Int, val end: Int)

internal object NoteFormatting {
    fun apply(text: String, start: Int, end: Int, style: NoteFormat): FormatEdit {
        val first = minOf(start, end).coerceIn(0, text.length)
        val last = maxOf(start, end).coerceIn(first, text.length)
        if (style.inline) {
            val selected = text.substring(first, last)
            val wrapped = style.marker + selected + style.marker
            return FormatEdit(text.replaceRange(first, last, wrapped),
                first + style.marker.length, last + style.marker.length)
        }
        val from = text.lastIndexOf('\n', first - 1) + 1
        val lastSelected = if (last > first && text[last - 1] == '\n') last - 1 else last
        val to = text.indexOf('\n', lastSelected).takeIf { it >= 0 } ?: text.length
        val selected = text.substring(from, to).split('\n')
        val replacement = selected.joinToString("\n") { line ->
            if (line.startsWith(style.marker)) line else style.marker + line
        }
        val cursor = from + replacement.length
        return FormatEdit(text.replaceRange(from, to, replacement), cursor, cursor)
    }

    fun toggle(text: String, lineIndex: Int): String {
        val lines = text.split('\n').toMutableList()
        val line = lines.getOrNull(lineIndex) ?: return text
        lines[lineIndex] = when {
            line.startsWith("- [ ] ") -> "- [x] " + line.drop(6)
            line.startsWith("- [x] ") -> "- [ ] " + line.drop(6)
            else -> return text
        }
        return lines.joinToString("\n")
    }
}
