package com.silentpocket.app.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NotebookTest {
    @Test
    fun headerAndFolderCodecsPreservePrivateFields() {
        val header = NoteHeader("row", "Zażółć 📚", "Przykładowa treść", 123, 456,
            "folder", pinned = true, favorite = true, trashedAt = 789)
        val data = NotebookCodec.header(header)
        assertEquals(header, NotebookCodec.header("row", data))
        assertThrows(IOException::class.java) { NotebookCodec.header("row", data + byteArrayOf(0)) }
        val folder = Folder("a", "Sprawy prywatne", "b")
        assertEquals(folder, NotebookCodec.folder("a", NotebookCodec.folder(folder)))
    }

    @Test
    fun bodyUsesUtf8AndPreservesEmptyAndMultilineNotes() {
        val body = "Zażółć\n\n- [ ] 🌱\n"
        assertEquals(body, NotebookCodec.body(body.encodeToByteArray()))
        assertEquals("", NotebookCodec.body(ByteArray(0)))
        assertEquals("a", "a🌱b".takeText(2))
        assertEquals("a🌱", "a🌱b".takeText(3))
    }

    @Test
    fun folderPathTerminatesEvenWithInconsistentHierarchy() {
        val root = Folder("a", "A", null)
        val middle = Folder("b", "B", "a")
        val nested = Folder("c", "C", "b")
        assertEquals("A / B / C", nested.path(listOf(root, middle, nested)))
        val cycle = middle.copy(parentId = "c")
        assertEquals("C / B", cycle.path(listOf(cycle, nested)))
    }

    @Test
    fun formatsSelectionsAndTogglesOnlySelectedTask() {
        assertEquals(FormatEdit("**title**", 2, 7), NoteFormatting.apply("title", 0, 5, NoteFormat.BOLD))
        assertEquals("- one\n- two", NoteFormatting.apply("one\ntwo", 0, 7, NoteFormat.LIST).text)
        assertEquals("- [x] first\n- [ ] second", NoteFormatting.toggle("- [ ] first\n- [ ] second", 0))
        assertEquals("- [ ] first\n- [ ] second", NoteFormatting.toggle("- [x] first\n- [ ] second", 0))
    }
}
