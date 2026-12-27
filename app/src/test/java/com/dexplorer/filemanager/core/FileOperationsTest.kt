package com.dexplorer.filemanager.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileOperationsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `copy creates a non overwriting sibling`() {
        val source = temp.newFile("demo.txt").apply { writeText("local") }
        val destination = temp.newFolder("target")
        File(destination, "demo.txt").writeText("keep")
        val copied = FileOperations.copyRecursively(source, destination)
        assertEquals("demo (1).txt", copied.name)
        assertEquals("local", copied.readText())
        assertEquals("keep", File(destination, "demo.txt").readText())
    }

    @Test fun `zip round trip preserves directory structure`() {
        val source = temp.newFolder("source")
        File(source, "res").mkdirs()
        File(source, "res/config.json").writeText("{\"ok\":true}")
        File(source, "root.txt").writeText("root")
        val archive = FileOperations.zip(source, temp.root)
        val extracted = FileOperations.unzip(archive, temp.root)
        assertEquals("root", File(extracted, "source/root.txt").readText())
        assertEquals("{\"ok\":true}", File(extracted, "source/res/config.json").readText())
    }

    @Test fun `zip slip entry is rejected and partial output is removed`() {
        val archive = temp.newFile("bad.zip")
        ZipOutputStream(archive.outputStream()).use {
            it.putNextEntry(ZipEntry("../outside.txt"))
            it.write("blocked".toByteArray())
            it.closeEntry()
        }
        assertThrows(SecurityException::class.java) { FileOperations.unzip(archive, temp.root) }
        assertFalse(File(temp.root, "outside.txt").exists())
        assertFalse(File(temp.root, "bad_extracted").exists())
    }

    @Test fun `move removes the source after copying across trees`() {
        val source = temp.newFolder("source").resolve("nested")
        source.mkdirs()
        source.resolve("a.txt").writeText("A")
        val destination = temp.newFolder("destination")
        FileOperations.moveRecursively(source, destination)
        assertFalse(source.exists())
        assertEquals("A", File(destination, "nested/a.txt").readText())
    }

    @Test fun `moving into the same directory is a no op`() {
        val source = temp.newFile("same.txt").apply { writeText("same") }
        val result = FileOperations.moveRecursively(source, temp.root)
        assertEquals(source.absolutePath, result.absolutePath)
        assertEquals("same", source.readText())
    }

    @Test fun `sha256 matches known value`() {
        val source = temp.newFile("hash.txt").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", FileOperations.sha256(source))
    }
}
