package pl.silentnote

import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import java.io.File

class VaultTest {
    private val p="test-only-zażółć123🌊".toCharArray()
    private val sample=Book(listOf(Note("Łódź","treść próbna 🌞","A",true),Note("X",trash=true)))
    private fun reject(f:()->Unit) { assertTrue(runCatching(f).isFailure) }
    @Test fun roundtrip() {
        Vault.create(p).use {
            val a=it.seal(sample)
            val b=it.seal(sample)
            assertFalse(a.contentEquals(b))
            assertFalse(a.decodeToString().contains("treść próbna"))
            val (key,book)=Vault.open(p,a)
            key.close()
            assertEquals(sample,book)
            reject { key.seal(book) }
        }
    }
    @Test fun invalidInput() {
        val a=Vault.create(p).use { it.seal(sample) }
        for(i in listOf(0,7,10,19,21,40,52,98,110,a.lastIndex)) {
            val bad=a.clone()
            bad[i]=(bad[i].toInt() xor 1).toByte()
            reject { Vault.open(p,bad) }
        }
        reject { Vault.open(p,a.copyOf(135)) }
        reject { bounded(ByteArray(LIMIT+1).inputStream()) }
        reject { Book(listOf(Note(body="a".repeat(1048577)))).encode() }
    }
    @Test fun interrupted() {
        val dir=Files.createTempDirectory("synthetic").toFile()
        try {
            val store=Store(dir)
            val old=Vault.create(p).use { it.seal(sample) }
            store.commit(old)
            repeat(3) { reject { Vault.open("wrong".toCharArray(),store.read()) } }
            File(dir,"notes.new").mkdir()
            reject { store.commit(old.reversedArray()) }
            assertArrayEquals(old,store.read())
            val next="another-password-123".toCharArray()
            store.commit(Vault.create(next).use { it.seal(sample) })
            reject { Vault.open(p,store.read()) }
            for((password,data) in listOf(p to old,next to store.read())) {
                val (k,b)=Vault.open(password,data)
                k.close()
                assertEquals(sample,b)
            }
        } finally { dir.deleteRecursively() }
    }
    @Test fun filters() {
        assertEquals(listOf(0),sample.filter(false,"A","TREŚĆ",true))
        assertEquals(listOf(1),sample.filter(true,null,"",false))
        assertEquals(emptyList<Int>(),sample.filter(false,null,"X",false))
    }
    @Test fun backupFrom04() {
        val bytes=java.util.Base64.getDecoder().decode("U05PVAAAAAEAAEwAAAAAAgAAAAGN0FaP0zZphvlBVcSq4Rs8KTHBioUZ/W4OKlYQ76lFOXaKk0AbQBKd+zQE54f0HhIJnRWrFD2z3ksR3OG1Jjfxk8J6/MJBlTnzRTqazReFOrJ/xzCFPBji2yKppW/dAh8mFvMn5v4ozl3AiU7WsROqZuuszoP4mJr5NHoQDaHKhG85VTcKSliH/GCVWloPaX7OhUz18+5GFhaZOM8sQWRyAI0qfsagekVac8TmpSVg7k6QjeH0uUpfDVbVxr8=")
        val (key,value)=Vault.open(p,bytes)
        key.use {
            assertEquals(sample,value)
            val reopened=Vault.open(p,it.seal(value))
            reopened.first.close()
            assertEquals(sample,reopened.second)
        }
    }
    @Test fun metadataAndDisk() {
        val dir=Files.createTempDirectory("synthetic").toFile()
        try {
            val b=Book(listOf(Note("Tytul-testowy","Tresc-testowa","Folder-testowy",true,true)),26,300)
            val store=Store(dir)
            Vault.create(p).use { store.commit(it.seal(b)) }
            assertEquals(listOf("notes.bin"),dir.list()!!.toList())
            val bytes=store.read()
            for(s in listOf("Tytul-testowy","Tresc-testowa","Folder-testowy",String(p)))
                assertFalse(bytes.decodeToString().contains(s))
            val (key,read)=Vault.open(p,bytes)
            key.close()
            assertEquals(b,read)
        } finally { dir.deleteRecursively() }
    }
    @Test fun limits() {
        reject { Book(List(2049){Note()}).encode() }
        reject { Book(listOf(Note("a".repeat(257)))).encode() }
        reject { Book(listOf(Note(folder="a".repeat(129)))).encode() }
        reject { Book(listOf(Note(body="a".repeat(262145)))).encode() }
        reject { Book.decode(sample.encode()+byteArrayOf(1)) }
        val b=Book(List(2048){Note("Łódź $it")})
        assertEquals(b,Book.decode(b.encode()))
    }
}
