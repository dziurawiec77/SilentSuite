package pl.silentnote

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.random.Random

class BookTest {
    private val password = "synthetic-demo-1234".toCharArray()

    @Test fun backupFrom110() {
        // Generated once by unmodified 1.1.0, bcprov 1.84, synthetic data.
        val encrypted=Base64.getDecoder().decode("U05PVAAAAAEAAEwAAAAAAgAAAAGnWdkkrwLHOC4yJYQc5SnRlz7LYDw1PMj8iXhiaoQ8aSNSzYl+AXZjFRzyd8yEBys88aKxQD6USMBdHguM2ERPDyri2omeh9/JbR4IIxLqCzEO0VNtW+sMlAgGAr2TEPjz8lJDzJUWhAEvqQqQX7uwAyCZxUGWfJ6VB/cCJ9M8KWEbztvhVirEZi3kcXeLajJfYO8QRR+fOB5pXX0SO0jgF3bWJp6V2Uwps1olTml6KlZJN7gAqTtLxQHpQ+/16AVU")
        val expected=Book(listOf(Note("Próba 1.1","Zażółć\n🌳","Moje",pinned=true,date=1710000000000L),
            Note("Kosz",trash=true)),22,120)
        val (key,value)=Vault.open(password,encrypted)
        key.use {
            assertEquals(expected,value)
            val (key2,read)=Vault.open(password,it.seal(value))
            key2.close()
            assertEquals(expected,read)
        }
    }

    @Test fun olderSupplementaryPasswordStillOpens() {
        // Older versions accepted 16 UTF-16 units even for only eight code points.
        val old="🌊".repeat(8).toCharArray()
        val bytes=Base64.getDecoder().decode("U05PVAAAAAEAAEwAAAAAAgAAAAG6JWhiURp4iS9qWFqKTqAGviNcrTv0HfBzB4Jxy/tnB4SmqFp7ECOwtQaTR6dZ1KGbYWwWysu1rL6mheeeI4NFDnuvzPLDaFpLkP54zASTUPRfDDcDFQ9lt5IXNNJpIQr8r11xA8Qc4AVb+35Y4M7UVU0FEiWMbqctrktKwBkloFNgbPNJypXV5h8H1ln5Wvqhzxe4mF8B7J/JDTHNbthc6DzxwWXEoD7xCmmtoyVwUcUltrj7")
        assertFalse(validNewPassword(old))
        val (key,book)=Vault.open(old,bytes)
        key.close()
        assertEquals("Łódź",book.notes.first().title)
        assertTrue(book.notes.last().trash)
    }

    @Test fun capacityCountsTrashAndMetadata() {
        val n=Note("ł","🌞","K",trash=true)
        val b=Book(listOf(n))
        assertEquals(22+2+4+1,n.encodedSize())
        assertEquals(MAX_BOOK_BYTES-12,b.capacityFor(0))
        assertEquals(MAX_BOOK_BYTES-12-n.encodedSize(),b.capacityFor(-1))
        assertEquals(0,Book(List(MAX_NOTES){n}).capacityFor(-1))
    }

    @Test fun exactLimitAndOneByteTooMany() {
        val full=Note(body="x".repeat(MAX_BODY))
        val rest=MAX_BOOK_BYTES-BOOK_HEADER-15*full.encodedSize()-NOTE_HEADER
        val b=Book(List(15){full}+Note(body="y".repeat(rest)))
        assertEquals(MAX_BOOK_BYTES,b.encodedSize())
        assertEquals(0,b.capacityFor(-1))
        assertEquals(b,Book.decode(b.encode()))
        val file=Vault.create(password).use { it.seal(b) }
        assertEquals(LIMIT,file.size)
        val (session,decoded)=Vault.open(password,file)
        session.close()
        assertEquals(b,decoded)
        val tooBig=b.copy(notes=b.notes.dropLast(1)+b.notes.last().copy(title="x"))
        assertThrows(IllegalArgumentException::class.java){tooBig.encode()}
        assertThrows(IllegalArgumentException::class.java){Book.decode(ByteArray(MAX_BOOK_BYTES+1))}
    }

    @Test fun inputBudgetAndSurrogatePairs() {
        assertFalse(fitsChange(3,"🌞",0,2,"",0,0))
        assertTrue(fitsChange(4,"🌞",0,2,"",0,0))
        assertTrue(fitsChange(0,"ł",0,1,"🌞",0,2))
        assertTrue(fitsChange(0,"",0,0,"中",0,1))
        assertFalse(fitsChange(0,"",0,0,"🌞",1,2))
        assertFalse(fitsChange(40,"\uD800",0,1,"",0,0))
        assertThrows(IllegalArgumentException::class.java){Book(listOf(Note("\uDC00"))).encode()}
    }

    @Test fun randomizedUtf8ByteCounts() {
        val rng=Random(20261228)
        val symbols=listOf("A","ą","Ź","\n","💚","\u0000","旗","\u007f","\u0080","\u07FF","\u0800","\uFFFF")
        repeat(500) {
            fun text()=buildString { repeat(rng.nextInt(0,100)) { append(symbols.random(rng)) } }
            val n=Note(text(),text(),text().takeIf { it.length<=128 } ?: "",rng.nextBoolean(),rng.nextBoolean(),rng.nextLong())
            val b=Book(listOf(n))
            assertEquals(n.body.toByteArray().size,utf8Size(n.body))
            assertEquals(b.encodedSize(),b.encode().size)
            assertEquals(b,Book.decode(b.encode()))
        }
    }

    @Test fun invalidSettingsAndCounts() {
        for (pair in listOf(14 to 15,32 to 600)) {
            val b=Book(size=pair.first,timeout=pair.second)
            assertEquals(b,Book.decode(b.encode()))
        }
        for (n in listOf(13,33)) assertThrows(IllegalArgumentException::class.java){Book(size=n).encode()}
        for (t in listOf(14,601)) assertThrows(IllegalArgumentException::class.java){Book(timeout=t).encode()}
        for (n in listOf(-1,2049,Int.MAX_VALUE)) {
            val raw=ByteBuffer.wrap(Book().encode()).putInt(8,n).array()
            assertThrows(IllegalArgumentException::class.java){Book.decode(raw)}
        }
    }

    @Test fun malformedRecordsRejected() {
        val raw=Book(listOf(Note("a"))).encode()
        fun invalid(b:ByteArray) { assertTrue(runCatching{ Book.decode(b) }.isFailure) }
        for (i in raw.indices) invalid(raw.copyOf(i))
        invalid(raw.clone().apply { this[16]=0xFF.toByte() })
        invalid(raw.clone().apply { this[lastIndex]=2 })
        invalid(raw.clone().apply { this[lastIndex-1]=(-1).toByte() })
        invalid(ByteBuffer.wrap(raw.clone()).putInt(12,-1).array())
        invalid(ByteBuffer.wrap(raw.clone()).putInt(12,Int.MAX_VALUE).array())
    }

    @Test fun streamsCloseEvenOnFailure() {
        val input=object:ByteArrayInputStream(ByteArray(LIMIT+1)) {
            var closed=false
            override fun close(){ closed=true; super.close() }
        }
        assertThrows(IllegalArgumentException::class.java){bounded(input)}
        assertTrue(input.closed)
        val stuck=object:InputStream() {
            override fun read():Int=0
            override fun read(b:ByteArray,off:Int,len:Int):Int=0
        }
        assertThrows(IllegalArgumentException::class.java){bounded(stuck)}
        assertEquals(LIMIT,bounded(ByteArray(LIMIT).inputStream()).size)
    }

    @Test fun pinAndSortWithinFilter() {
        val b=Book(listOf(Note("b",pinned=true,date=5),Note("a",date=9),Note("c",date=10),
            Note("d",pinned=true,trash=true,date=20)))
        assertEquals(listOf(0,2,1),b.filter(false,null,"",false))
        assertEquals(listOf(0,1,2),b.filter(false,null,"",true))
        assertEquals(listOf(3),b.filter(true,null,"D",false))
    }

    @Test fun newPasswordCountsCodePoints() {
        assertFalse(validNewPassword("🔐".repeat(8).toCharArray()))
        assertFalse(validNewPassword("a".repeat(15).toCharArray()))
        assertTrue(validNewPassword("🔐".repeat(16).toCharArray()))
        assertTrue(validNewPassword("a".repeat(256).toCharArray()))
        assertFalse(validNewPassword("a".repeat(257).toCharArray()))
    }
}
