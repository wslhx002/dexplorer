package com.dexplorer.filemanager.core

import android.content.Context

enum class SortMode { NAME, TIME, SIZE, TYPE }

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("dexplorer_settings", Context.MODE_PRIVATE)
    var showHidden: Boolean
        get() = prefs.getBoolean("show_hidden", false)
        set(value) = prefs.edit().putBoolean("show_hidden", value).apply()
    var useTrash: Boolean
        get() = prefs.getBoolean("use_trash", true)
        set(value) = prefs.edit().putBoolean("use_trash", value).apply()
    var confirmDelete: Boolean
        get() = prefs.getBoolean("confirm_delete", true)
        set(value) = prefs.edit().putBoolean("confirm_delete", value).apply()
    var sortMode: SortMode
        get() = SortMode.valueOf(prefs.getString("sort", SortMode.NAME.name) ?: SortMode.NAME.name)
        set(value) = prefs.edit().putString("sort", value.name).apply()
    var descending: Boolean
        get() = prefs.getBoolean("descending", false)
        set(value) = prefs.edit().putBoolean("descending", value).apply()

    fun panePath(index: Int): String? = prefs.getString("pane_$index", null)
    fun savePanePath(index: Int, path: String) = prefs.edit().putString("pane_$index", path).apply()
}
