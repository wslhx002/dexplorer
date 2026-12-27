package com.dexplorer.filemanager.ui

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.dexplorer.filemanager.core.formatSize
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.PriorityQueue

class StorageActivity : ToolActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = File(intent.getStringExtra("path") ?: filesDir.absolutePath)
        val page = verticalPage()
        val progress = LinearProgressIndicator(this).apply { isIndeterminate = true }
        val status = label("正在扫描 ${root.absolutePath}", 14f, true)
        val resultView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(status)
        page.addView(progress)
        page.addView(resultView)
        setToolContent("存储分析", ScrollView(this).apply { addView(page) }, root.absolutePath)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                data class Acc(var size: Long = 0, var count: Long = 0)
                val categories = linkedMapOf("图片" to Acc(), "音视频" to Acc(), "文档文本" to Acc(), "安装包" to Acc(), "压缩包" to Acc(), "其他" to Acc())
                val largest = PriorityQueue<File>(30, compareBy { it.length() })
                var errors = 0
                root.walkTopDown().onFail { _, _ -> errors++ }.forEach { file ->
                    if (!file.isFile) return@forEach
                    val size = file.length()
                    val category = when (file.extension.lowercase()) {
                        in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg") -> "图片"
                        in setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "mp4", "mkv", "webm", "avi", "mov") -> "音视频"
                        in setOf("txt", "md", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "json", "xml") -> "文档文本"
                        "apk", "apks", "xapk" -> "安装包"
                        "zip", "jar", "rar", "7z", "tar", "gz" -> "压缩包"
                        else -> "其他"
                    }
                    categories.getValue(category).apply { this.size += size; count++ }
                    largest.add(file)
                    if (largest.size > 30) largest.poll()
                }
                Triple(categories, largest.sortedByDescending { it.length() }, errors)
            }
            progress.isIndeterminate = false
            progress.visibility = android.view.View.GONE
            val (categories, largest, errors) = result
            val total = categories.values.sumOf { it.size }
            status.text = "${formatSize(total)} · ${categories.values.sumOf { it.count }} 个文件${if (errors > 0) " · $errors 处无权限" else ""}"
            categories.entries.sortedByDescending { it.value.size }.forEach { (name, stat) ->
                val percent = if (total > 0) stat.size * 100 / total else 0
                resultView.addView(label("$name  ${formatSize(stat.size)}  ·  $percent%\n${stat.count} 个文件", 15f, true).apply { setPadding(0, 20, 0, 8) })
                resultView.addView(LinearProgressIndicator(this@StorageActivity).apply { isIndeterminate = false; max = 100; setProgressCompat(percent.toInt(), false) })
            }
            resultView.addView(label("最大的文件", 18f, true).apply { setPadding(0, 40, 0, 8) })
            largest.take(20).forEach { file ->
                resultView.addView(actionButton("${formatSize(file.length())}  ·  ${file.name}\n${file.absolutePath}") { FileOpener.open(this@StorageActivity, file) })
            }
            if (largest.isEmpty()) resultView.addView(label("没有可扫描的文件"))
        }
    }
}
