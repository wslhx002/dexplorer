package com.dexplorer.filemanager.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

data class TrashEntry(val id: String, val originalPath: String, val storedPath: String, val deletedAt: Long, val size: Long)

class TrashManager(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "recycle_bin")
    private val itemsDir = File(root, "items")
    private val metadata = File(root, "entries.json")

    fun all(): List<TrashEntry> = synchronized(processLock) { readEntries() }

    fun moveToTrash(file: File): TrashEntry = synchronized(processLock) {
        if (!file.exists()) throw IOException("源文件不存在：${file.absolutePath}")
        if (!itemsDir.isDirectory && !itemsDir.mkdirs()) throw IOException("无法创建回收站目录")
        val id = UUID.randomUUID().toString()
        val target = File(itemsDir, id)
        try {
            moveExactly(file, target)
            val entry = TrashEntry(id, file.absolutePath, target.absolutePath, System.currentTimeMillis(), calculateSize(target))
            save(readEntries() + entry)
            entry
        } catch (error: Throwable) {
            runCatching {
                if (target.exists()) {
                    file.parentFile?.mkdirs()
                    moveExactly(target, FileOperations.uniqueFile(file))
                }
            }.onFailure { rollback ->
                error.addSuppressed(rollback)
            }
            throw error
        }
    }

    fun restore(entry: TrashEntry): File = synchronized(processLock) {
        val stored = File(entry.storedPath)
        if (!stored.exists()) throw IOException("回收站文件已不存在")
        val original = File(entry.originalPath)
        original.parentFile?.mkdirs()
        val target = FileOperations.uniqueFile(original)
        moveExactly(stored, target)
        try {
            save(readEntries().filterNot { it.id == entry.id })
            target
        } catch (error: Throwable) {
            runCatching { moveExactly(target, stored) }.onFailure { error.addSuppressed(it) }
            throw error
        }
    }

    fun delete(entry: TrashEntry): Unit = synchronized(processLock) {
        val stored = File(entry.storedPath)
        if (stored.exists() && !FileOperations.deleteRecursively(stored)) throw IOException("无法彻底删除")
        save(readEntries().filterNot { it.id == entry.id })
    }

    fun clear(): Unit = synchronized(processLock) {
        readEntries().forEach { delete(it) }
    }

    private fun readEntries(): List<TrashEntry> {
        if (!metadata.exists()) return emptyList()
        try {
            val json = JSONArray(metadata.readText())
            return buildList {
                for (index in 0 until json.length()) {
                    val item = json.getJSONObject(index)
                    add(TrashEntry(item.getString("id"), item.getString("originalPath"), item.getString("storedPath"), item.getLong("deletedAt"), item.optLong("size")))
                }
            }.sortedByDescending { it.deletedAt }
        } catch (error: Exception) {
            throw IOException("回收站索引读取失败；原索引已保留，未覆盖任何记录", error)
        }
    }

    private fun moveExactly(source: File, target: File) {
        if (source.renameTo(target)) return
        val parent = target.parentFile ?: throw IOException("目标没有父目录")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建目标目录")
        val copied = FileOperations.copyRecursively(source, parent)
        if (copied != target && !copied.renameTo(target)) {
            FileOperations.deleteRecursively(copied)
            throw IOException("无法将文件移动到目标位置")
        }
        if (!FileOperations.deleteRecursively(source)) {
            throw IOException("完整副本已保留在 ${target.absolutePath}，但源文件未能完全清理")
        }
    }

    private fun calculateSize(file: File): Long = if (file.isFile) file.length() else file.walkBottomUp().onFail { _, error -> throw error }.sumOf { if (it.isFile) it.length() else 0L }

    private fun save(entries: List<TrashEntry>) {
        if (!root.isDirectory && !root.mkdirs()) throw IOException("无法创建回收站索引目录")
        val json = JSONArray()
        entries.forEach { entry ->
            json.put(JSONObject().put("id", entry.id).put("originalPath", entry.originalPath).put("storedPath", entry.storedPath).put("deletedAt", entry.deletedAt).put("size", entry.size))
        }
        val temporary = File(root, "entries.json.tmp")
        try {
            FileOutputStream(temporary).bufferedWriter().use { writer ->
                writer.write(json.toString())
                writer.flush()
            }
            try {
                Files.move(temporary.toPath(), metadata.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), metadata.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    companion object {
        private val processLock = Any()
    }
}
