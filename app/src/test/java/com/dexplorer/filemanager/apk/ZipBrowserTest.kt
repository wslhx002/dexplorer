package com.dexplorer.filemanager.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipBrowserTest {
    @get:Rule val temp = TemporaryFolder()

    private fun archive(): File = temp.newFile("sample.zip").apply {
        ZipOutputStream(outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("assets/"))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("assets/note.txt"))
            zip.write("offline".toByteArray())
            zip.closeEntry()
        }
    }

    @Test fun `lists and reads a text entry`() {
        val file = archive()
        val entries = ZipBrowser.listEntries(file)
        assertEquals(2, entries.size)
        assertEquals("offline", ZipBrowser.readTextEntry(file, "assets/note.txt"))
    }

    @Test fun `extracts nested entry without overwriting archive`() {
        val file = archive()
        val output = ZipBrowser.extractEntry(file, "assets/note.txt", temp.newFolder("output"))
        assertEquals("offline", output.readText())
    }

    @Test fun `single entry extraction never overwrites existing content`() {
        val file = archive()
        val outputDir = temp.newFolder("output")
        File(outputDir, "assets").mkdirs()
        File(outputDir, "assets/note.txt").writeText("keep")
        val output = ZipBrowser.extractEntry(file, "assets/note.txt", outputDir)
        assertEquals("offline", output.readText())
        assertEquals("keep", File(outputDir, "assets/note.txt").readText())
    }

    @Test fun `rejects entries outside output directory`() {
        val file = temp.newFile("unsafe.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../escape.txt"))
            zip.write("no".toByteArray())
            zip.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) { ZipBrowser.extractEntry(file, "../escape.txt", temp.newFolder("output")) }
    }

    @Test fun `text preview is size bounded`() {
        val file = archive()
        assertThrows(IllegalArgumentException::class.java) { ZipBrowser.readTextEntry(file, "assets/note.txt", maxBytes = 2) }
    }
}
