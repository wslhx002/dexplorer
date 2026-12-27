package com.dexplorer.filemanager.core

import android.icu.text.DateFormat
import java.io.File
import java.util.Date
import java.util.Locale

fun formatSize(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.getDefault(), if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
}

fun formatTime(time: Long): String = if (time <= 0) "未知时间" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

fun File.kindLabel(): String = when {
    isDirectory -> "DIR"
    extension.equals("apk", true) -> "APK"
    extension.lowercase() in setOf("zip", "jar", "rar", "7z", "tar", "gz") -> "ZIP"
    extension.lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg") -> "IMG"
    extension.lowercase() in setOf("mp3", "wav", "ogg", "flac", "m4a", "aac") -> "AUD"
    extension.lowercase() in setOf("mp4", "mkv", "webm", "avi", "mov") -> "VID"
    extension.lowercase() in setOf("txt", "kt", "java", "xml", "json", "smali", "gradle", "properties", "md", "html", "css", "js", "py", "c", "cpp", "h", "sh", "yml", "yaml", "csv") -> "TXT"
    extension.equals("dex", true) -> "DEX"
    else -> extension.uppercase().take(4).ifEmpty { "FILE" }
}

val textExtensions = setOf("txt", "kt", "kts", "java", "xml", "json", "smali", "gradle", "properties", "md", "html", "htm", "css", "js", "ts", "py", "c", "cpp", "h", "hpp", "sh", "bash", "yml", "yaml", "csv", "ini", "cfg", "conf", "log", "lua", "sql")
val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
val archiveExtensions = setOf("zip", "jar")
