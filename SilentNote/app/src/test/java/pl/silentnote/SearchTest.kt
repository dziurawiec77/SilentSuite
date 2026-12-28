package pl.silentnote

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SearchTest {
    @Test fun caseInsensitiveWithEmojiAndRepeatingPrefixes() {
        val notes=Book(listOf(Note("Łódź","🌺Inżynier"),Note("Konto","aaabaabaaaabac")))
        assertEquals(listOf(0),notes.filter(false,null,"łÓDŹ",false))
        assertEquals(listOf(0),notes.filter(false,null,"🌺INŻ",false))
        assertEquals(listOf(1),notes.filter(false,null,"AAABAC",false))
        assertEquals(emptyList<Int>(),notes.filter(false,null,"aaabad",false))
        assertTrue(NoteQuery("𐐀").matches("x𐐨y"))
    }

    @Test fun randomizedComparisonWithStringContains() {
        val random=Random(1701)
        val alphabet="abcAAaBbcĆęśŹźżŁłİıΣσςΣÉè+.-_"
        repeat(2500) {
            fun string(n:Int)=buildString { repeat(n){append(alphabet.random(random))} }
            val text=string(random.nextInt(0,200))
            val query=if(random.nextBoolean()) string(random.nextInt(12))
                else text.drop(random.nextInt(text.length+1)).take(random.nextInt(18)).uppercase()
            assertEquals(text.contains(query,true),NoteQuery(query).matches(text))
        }
    }

    @Test fun longNearMatchAcrossFullBook() {
        val notes=Book(List(15){Note(body="a".repeat(MAX_BODY))})
        assertEquals(emptyList<Int>(),notes.filter(false,null,"a".repeat(255)+"b",false))
        assertEquals(15,notes.filter(false,null,"A".repeat(256),false).size)
    }
}
