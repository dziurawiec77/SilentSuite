package pl.silentnote

/** Linear-time substring search. Reuse a single KMP prefix table across the book. */
internal class NoteQuery(text:String) {
    private val pattern=text.codePoints().map { fold(it) }.toArray()
    private val prefix=IntArray(pattern.size)

    init {
        var matched=0
        for(i in 1 until pattern.size) {
            while(matched>0 && pattern[i]!=pattern[matched]) matched=prefix[matched-1]
            if(pattern[i]==pattern[matched]) matched++
            prefix[i]=matched
        }
    }

    private fun fold(c:Int):Int = when(c) {
        in 65..90 -> c+32
        in 0..127 -> c
        else -> Character.toLowerCase(Character.toUpperCase(c))
    }

    fun matches(value:String):Boolean {
        if(pattern.isEmpty()) return true
        var matched=0
        var offset=0
        while(offset<value.length) {
            if((offset and 4095)==0 && Thread.currentThread().isInterrupted) return false
            val code=value.codePointAt(offset)
            offset+=Character.charCount(code)
            val folded=fold(code)
            while(matched>0 && folded!=pattern[matched]) matched=prefix[matched-1]
            if(folded==pattern[matched] && ++matched==pattern.size) return true
        }
        return false
    }
}
