package com.ytdsedutech.app

import com.ytdsedutech.app.data.repository.DownloadFolder
import com.ytdsedutech.app.domain.model.DownloadItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

class DownloadFolderTest {
    @get:Rule val temporary = TemporaryFolder()
    private val item = DownloadItem("abc-1", "हिंदी नोट्स", "Study Notes", "notes.pdf")

    @Test fun savesListsAndRemoves() {
        val folder = DownloadFolder(File(temporary.root, "student-a"))
        assertEquals(emptyList<DownloadItem>(), folder.list())
        var received = 0L
        folder.save(item, ByteArray(200_000) { 7 }.inputStream()) { received = it }
        assertEquals(200_000L, received)
        assertEquals(200_000L, folder.fileOf(item.id).length())
        assertEquals(listOf(item), folder.list())
        assertEquals(emptyList<DownloadItem>(), DownloadFolder(File(temporary.root, "student-b")).list())
        folder.remove(item.id)
        assertEquals(emptyList<DownloadItem>(), folder.list())
        assertFalse(folder.fileOf(item.id).exists())
    }

    @Test fun brokenDownloadKeepsTheOldFile() {
        val folder = DownloadFolder(temporary.root)
        folder.save(item, "good".byteInputStream())
        val broken = object : InputStream() {
            private var sent = 0
            override fun read(): Int = if (sent++ < 10) 1 else throw IOException("connection lost")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b[off] = read().toByte()
                return 1
            }
        }
        assertThrows(IOException::class.java) { folder.save(item, broken) }
        assertEquals("good", folder.fileOf(item.id).readText())
        assertTrue(temporary.root.listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test fun rejectsIdsThatLeaveTheFolder() {
        val folder = DownloadFolder(temporary.root)
        listOf("../x", "a/b", "", "a.b").forEach {
            assertThrows(IllegalArgumentException::class.java) { folder.fileOf(it) }
        }
    }
}
