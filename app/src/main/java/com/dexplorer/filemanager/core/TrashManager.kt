package com.dexplorer.filemanager.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class TrashEntry(val id: String, val originalPath: String, val storedPath: String, val deletedAt: Long, val size: Long)

class TrashManager(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "recycle_bin")
    private val itemsDir = File(root, "items")
    private val metadata = File(root, "entries.json")

    @Synchronized
    fun all(): List<TrashEntry> {
        if (!metadata.exists()) return emptyList()
        return try {
            val json = JSONArray(metadata.readText())
            buildList {
                for (index in 0 until json.length()) {
                    val item = json.getJSONObject(index)
                    add(TrashEntry(item.getString("id"), item.getString("originalPath"), item.getString("storedPath"), item.getLong("deletedAt"), item.optLong("size")))
                }
            }.filter { File(it.storedPath).exists() }.sortedByDescending { it.deletedAt }
        } catch (_: Exception) { emptyList() }
    }

    @Synchronized
    fun moveToTrash(file: File): TrashEntry {
        itemsDir.mkdirs()
        val id = UUID.randomUUID().toString()
        val target = File(itemsDir, id)
        if (!file.renameTo(target)) {
            val moved = FileOperations.moveRecursively(file, itemsDir)
            if (moved.name != id) {
                val named = File(itemsDir, id)
                if (!moved.renameTo(named)) throw java.io.IOException("无法移入回收站")
            }
        }
        val entry = TrashEntry(id, file.absolutePath, target.absolutePath, System.currentTimeMillis(), calculateSize(target))
        save(all() + entry)
        return entry
    }

    @Synchronized
    fun restore(entry: TrashEntry): File {
        val stored = File(entry.storedPath)
        val original = File(entry.originalPath)
        original.parentFile?.mkdirs()
        val target = FileOperations.uniqueFile(original)
        if (!stored.renameTo(target)) {
            FileOperations.moveRecursively(stored, original.parentFile ?: itemsDir).let { moved ->
                if (moved.absolutePath != target.absolutePath && !moved.renameTo(target)) throw java.io.IOException("无法恢复到原位置")
            }
        }
        save(all().filterNot { it.id == entry.id })
        return target
    }

    @Synchronized
    fun delete(entry: TrashEntry) {
        if (!FileOperations.deleteRecursively(File(entry.storedPath))) throw java.io.IOException("无法彻底删除")
        save(all().filterNot { it.id == entry.id })
    }

    @Synchronized
    fun clear() = all().forEach { delete(it) }

    private fun calculateSize(file: File): Long = if (file.isFile) file.length() else file.walkBottomUp().sumOf { if (it.isFile) it.length() else 0L }

    private fun save(entries: List<TrashEntry>) {
        root.mkdirs()
        val json = JSONArray()
        entries.forEach { entry ->
            json.put(JSONObject().put("id", entry.id).put("originalPath", entry.originalPath).put("storedPath", entry.storedPath).put("deletedAt", entry.deletedAt).put("size", entry.size))
        }
        metadata.writeText(json.toString())
    }
}
