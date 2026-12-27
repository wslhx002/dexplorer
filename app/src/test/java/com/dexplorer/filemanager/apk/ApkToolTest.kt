package com.dexplorer.filemanager.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ApkToolTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `packing removes stale signatures and unpack round trip keeps assets`() {
        val source = temp.newFolder("modified")
        File(source, "META-INF").mkdirs()
        File(source, "META-INF/OLD.SF").writeText("stale")
        File(source, "assets").mkdirs()
        File(source, "assets/config.txt").writeText("edited")
        File(source, "AndroidManifest.xml").writeBytes(byteArrayOf(3, 0, 8, 0))

        val packed = ApkTool.packDirectory(source, temp.root, "modified.apk")
        ZipFile(packed).use { zip ->
            assertNull(zip.getEntry("META-INF/OLD.SF"))
            assertEquals("edited", zip.getInputStream(zip.getEntry("assets/config.txt")).reader().readText())
        }

        val unpacked = ApkTool.unpackApk(packed, temp.newFolder("output"))
        assertEquals("edited", File(unpacked, "assets/config.txt").readText())
        assertTrue(File(unpacked, "AndroidManifest.xml").isFile)
        assertFalse(File(unpacked, "META-INF/OLD.SF").exists())
    }

    @Test fun `resources and native libraries are stored with Android compatible alignment`() {
        val source = temp.newFolder("aligned")
        File(source, "lib/arm64-v8a").mkdirs()
        File(source, "resources.arsc").writeBytes(ByteArray(13) { it.toByte() })
        File(source, "lib/arm64-v8a/liblocal.so").writeBytes(ByteArray(37) { (it * 3).toByte() })
        val packed = ApkTool.packDirectory(source, temp.root, "aligned.apk")
        val bytes = packed.readBytes()
        ZipFile(packed).use { zip ->
            val resources = zip.getEntry("resources.arsc")
            val native = zip.getEntry("lib/arm64-v8a/liblocal.so")
            assertEquals(ZipEntry.STORED, resources.method)
            assertEquals(ZipEntry.STORED, native.method)
            assertEquals(0L, dataOffset(bytes, resources.name) % 4)
            assertEquals(0L, dataOffset(bytes, native.name) % 4096)
            assertEquals(37, zip.getInputStream(native).readBytes().size)
        }
    }

    private fun dataOffset(bytes: ByteArray, name: String): Long {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (offset in bytes.size - 46 downTo 0) {
            if (buffer.getInt(offset) != 0x02014b50) continue
            val nameLength = buffer.getShort(offset + 28).toInt() and 0xffff
            if (String(bytes, offset + 46, nameLength, Charsets.UTF_8) != name) continue
            val local = buffer.getInt(offset + 42)
            val localName = buffer.getShort(local + 26).toInt() and 0xffff
            val localExtra = buffer.getShort(local + 28).toInt() and 0xffff
            return local.toLong() + 30 + localName + localExtra
        }
        throw AssertionError("Central directory entry not found: $name")
    }

    @Test fun `packing never overwrites an existing apk`() {
        val source = temp.newFolder("source")
        File(source, "assets.txt").writeText("one")
        File(temp.root, "app.apk").writeText("keep")
        val packed = ApkTool.packDirectory(source, temp.root, "app.apk")
        assertEquals("app_1.apk", packed.name)
        assertEquals("keep", File(temp.root, "app.apk").readText())
    }
}
