package com.dexplorer.filemanager.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object FileOperations {
    fun uniqueFile(file: File): File {
        if (!file.exists()) return file
        val parent = file.parentFile ?: return file
        val name = file.name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val extension = name.substring(dot)
        var index = 1
        while (true) {
            val candidate = File(parent, "$base ($index)$extension")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    fun copyRecursively(source: File, targetDirectory: File): File {
        require(source.exists()) { "源文件不存在" }
        targetDirectory.mkdirs()
        val target = uniqueFile(File(targetDirectory, source.name))
        if (source.isDirectory) {
            if (source.canonicalPath == target.canonicalPath || target.canonicalPath.startsWith(source.canonicalPath + File.separator)) {
                throw IllegalArgumentException("不能复制到自身或子目录")
            }
            copyTree(source, target)
        } else {
            copyFile(source, target)
        }
        return target
    }

    fun duplicate(source: File): File = copyRecursively(source, source.parentFile ?: throw IllegalArgumentException("无父目录"))

    private fun copyTree(source: File, target: File) {
        if (!target.mkdirs() && !target.isDirectory) throw java.io.IOException("无法创建 ${target.path}")
        source.listFiles()?.forEach { child ->
            val output = File(target, child.name)
            if (child.isDirectory) copyTree(child, output) else copyFile(child, output)
        }
    }

    private fun copyFile(source: File, target: File) {
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output, 1024 * 1024) }
        }
        target.setLastModified(source.lastModified())
    }

    fun moveRecursively(source: File, targetDirectory: File): File {
        require(source.exists()) { "源文件不存在" }
        targetDirectory.mkdirs()
        if (source.parentFile?.canonicalFile == targetDirectory.canonicalFile) return source
        val target = uniqueFile(File(targetDirectory, source.name))
        if (source.canonicalPath == target.canonicalPath) return source
        if (source.isDirectory && target.canonicalPath.startsWith(source.canonicalPath + File.separator)) {
            throw IllegalArgumentException("不能移动到自身子目录")
        }
        if (!source.renameTo(target)) {
            if (source.isDirectory) copyTree(source, target) else copyFile(source, target)
            if (!deleteRecursively(source)) {
                throw java.io.IOException("目标文件已保留，但部分源文件无法清理，请手动核对")
            }
        }
        return target
    }

    fun deleteRecursively(file: File): Boolean {
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        return file.delete() || !file.exists()
    }

    fun zip(source: File, destinationDir: File): File {
        val output = uniqueFile(File(destinationDir, "${source.name}.zip"))
        output.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(output).buffered()).use { zip ->
            if (source.isDirectory) {
                val rootPath = source.parentFile?.canonicalPath ?: source.canonicalPath
                addToZip(source, rootPath, zip)
            } else {
                addToZip(source, source.parentFile?.canonicalPath ?: source.canonicalPath, zip)
            }
        }
        return output
    }

    private fun addToZip(file: File, rootPath: String, zip: ZipOutputStream) {
        val name = file.canonicalPath.removePrefix(rootPath).removePrefix(File.separator).replace(File.separatorChar, '/')
        if (name.isEmpty()) return
        if (file.isDirectory) {
            zip.putNextEntry(ZipEntry("$name/"))
            zip.closeEntry()
            file.listFiles()?.forEach { addToZip(it, rootPath, zip) }
        } else {
            zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
            FileInputStream(file).use { it.copyTo(zip, 1024 * 1024) }
            zip.closeEntry()
        }
    }

    fun unzip(archive: File, destinationDir: File): File {
        val folderName = archive.name.substringBeforeLast('.') + "_extracted"
        val outputDir = uniqueFile(File(destinationDir, folderName))
        if (!outputDir.mkdirs()) throw java.io.IOException("无法创建解压目录")
        val root = outputDir.canonicalPath + File.separator
        try {
            ZipInputStream(FileInputStream(archive).buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val target = File(outputDir, entry.name)
                    val path = target.canonicalPath
                    if (path != outputDir.canonicalPath && !path.startsWith(root)) {
                        throw SecurityException("压缩包包含越界路径：${entry.name}")
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { output -> zip.copyTo(output, 1024 * 1024) }
                    }
                    target.setLastModified(entry.time.takeIf { it > 0 } ?: System.currentTimeMillis())
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (error: Throwable) {
            deleteRecursively(outputDir)
            throw error
        }
        return outputDir
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
