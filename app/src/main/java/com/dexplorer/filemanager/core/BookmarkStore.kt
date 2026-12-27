package com.dexplorer.filemanager.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Bookmark(val name: String, val path: String)

class BookmarkStore(context: Context) {
    private val prefs = context.getSharedPreferences("bookmarks", Context.MODE_PRIVATE)

    fun all(): List<Bookmark> {
        val json = JSONArray(prefs.getString("items", "[]"))
        return buildList {
            for (index in 0 until json.length()) {
                val item = json.getJSONObject(index)
                add(Bookmark(item.getString("name"), item.getString("path")))
            }
        }
    }

    fun add(file: File) {
        if (all().any { it.path == file.absolutePath }) return
        val items = all() + Bookmark(file.name.ifEmpty { file.absolutePath }, file.absolutePath)
        save(items)
    }

    fun remove(bookmark: Bookmark) = save(all().filterNot { it.path == bookmark.path })

    private fun save(items: List<Bookmark>) {
        val json = JSONArray()
        items.forEach { json.put(JSONObject().put("name", it.name).put("path", it.path)) }
        prefs.edit().putString("items", json.toString()).apply()
    }
}
