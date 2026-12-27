package com.dexplorer.filemanager.apk

import com.dexplorer.filemanager.core.FileOperations
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipFile

data class ZipEntryInfo(
    val name: String,
    val size: Long,
    val compressedSize: Long,
    val time: Long,
    val isDirectory: Boolean,
)

object ZipBrowser {
    fun listEntries(file: File): List<ZipEntryInfo> {
        requireReadableArchive(file)
        return ZipFile(file).use { archive ->
            val result = mutableListOf<ZipEntryInfo>()
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                result += ZipEntryInfo(
                    name = entry.name,
                    size = entry.size,
                    compressedSize = entry.compressedSize,
                    time = entry.time,
                    isDirectory = entry.isDirectory,
                )
            }
            result
        }
    }

    fun extractEntry(archive: File, entryName: String, destinationDir: File): File {
        requireReadableArchive(archive)
        ensureDirectory(destinationDir)
        ZipFile(archive).use { zip ->
            val entry = zip.getEntry(entryName)
                ?: throw NoSuchElementException("ZIP 条目不存在：$entryName")
            val safeOutput = safeEntryFile(destinationDir, entry.name)
            if (entry.isDirectory) {
                ensureDirectory(safeOutput)
                return safeOutput
            }
            val output = FileOperations.uniqueFile(safeOutput)
            output.parentFile?.let { ensureDirectory(it) }
            var completed = false
            try {
                zip.getInputStream(entry).use { input ->
                    BufferedOutputStream(FileOutputStream(output)).use { outputStream ->
                        input.copyTo(outputStream)
                    }
                }
                completed = true
                return output
            } finally {
                if (!completed) output.delete()
            }
        }
    }

    fun readTextEntry(archive: File, entryName: String, maxBytes: Int = 1048576): String {
        requireReadableArchive(archive)
        require(maxBytes >= 0) { "读取上限不能为负数" }
        return ZipFile(archive).use { zip ->
            val entry = zip.getEntry(entryName)
                ?: throw NoSuchElementException("ZIP 条目不存在：$entryName")
            require(!entry.isDirectory) { "不能读取目录条目：$entryName" }
            require(entry.size < 0 || entry.size <= maxBytes.toLong()) {
                "ZIP 条目超过读取上限：$entryName"
            }
            zip.getInputStream(entry).use { input ->
                String(readAtMost(input, maxBytes), Charsets.UTF_8)
            }
        }
    }

    private fun readAtMost(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, DEFAULT_BUFFER_SIZE))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val remaining = maxBytes.toLong() + 1L - total
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (count < 0) break
            total += count
            if (total > maxBytes.toLong()) {
                throw IllegalArgumentException("ZIP 条目内容超过读取上限")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun safeEntryFile(root: File, entryName: String): File {
        require(entryName.isNotBlank() && !entryName.contains('\u0000')) { "ZIP 条目路径无效" }
        val canonicalRoot = root.canonicalFile
        val output = File(canonicalRoot, entryName).canonicalFile
        require(output != canonicalRoot && output.toPath().startsWith(canonicalRoot.toPath())) {
            "ZIP 条目路径越界：$entryName"
        }
        return output
    }

    private fun ensureDirectory(directory: File) {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IllegalStateException("无法创建目录：${directory.path}")
        }
    }

    private fun requireReadableArchive(file: File) {
        require(file.isFile && file.canRead()) { "ZIP 文件不存在或不可读：${file.path}" }
    }
}
