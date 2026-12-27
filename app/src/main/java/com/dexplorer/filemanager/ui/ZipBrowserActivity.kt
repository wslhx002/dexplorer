package com.dexplorer.filemanager.ui

import android.content.Intent
import android.os.Bundle
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dexplorer.filemanager.apk.ZipBrowser
import com.dexplorer.filemanager.apk.ZipEntryInfo
import com.dexplorer.filemanager.core.FileOperations
import com.dexplorer.filemanager.core.formatSize
import com.dexplorer.filemanager.core.formatTime
import com.dexplorer.filemanager.core.imageExtensions
import com.dexplorer.filemanager.core.textExtensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ZipBrowserActivity : ToolActivity() {
    private lateinit var archive: File
    private lateinit var adapter: SimpleListAdapter
    private var entries: List<ZipEntryInfo> = emptyList()
    private lateinit var list: RecyclerView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        archive = File(intent.getStringExtra("path") ?: run { finish(); return })
        val page = verticalPage(0)
        status = label("正在读取压缩目录…", 12f).apply { setPadding(48, 8, 48, 8) }
        list = RecyclerView(this)
        adapter = SimpleListAdapter(::openEntry) { entry -> extractEntry(entry); true }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(24, 8, 24, 12)
            addView(actionButton("全部解压") { extractAll() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        page.addView(status)
        page.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        page.addView(actions)
        setToolContent(archive.name, page, archive.absolutePath)
        load()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add("搜索条目").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.title == "搜索条目") showSearch() else return super.onOptionsItemSelected(item)
        return true
    }

    private fun load() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ZipBrowser.listEntries(archive) } }
            result.onSuccess {
                entries = it.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                showEntries(entries)
            }.onFailure { status.text = "读取失败：${it.message}" }
        }
    }

    private fun showEntries(items: List<ZipBrowser.ZipEntryInfo>) {
        status.text = "${entries.size} 个条目 · 点按预览，长按单独提取${if (items.size != entries.size) " · 筛选 ${items.size} 项" else ""}"
        adapter.submit(items.take(10000).map { SimpleRow(it.name, it.name, if (it.isDirectory) "目录" else "${formatSize(it.size)} · 压缩后 ${formatSize(it.compressedSize)}", formatTime(it.time).substringBefore(' ')) })
    }

    private fun openEntry(row: SimpleRow) {
        val entry = entries.firstOrNull { it.name == row.id } ?: return
        if (entry.isDirectory) return
        val extension = entry.name.substringAfterLast('.').lowercase()
        if (entry.name == "AndroidManifest.xml" || entry.name == "resources.arsc" || (archive.extension.equals("apk", true) && entry.name.startsWith("res/") && extension == "xml")) {
            AlertDialog.Builder(this).setTitle(entry.name).setMessage("这是 APK 二进制资源（AXML/ARSC），不是普通 UTF-8 文本。为避免破坏内容，本版本不提供伪文本预览；可解包后使用支持的专用工具处理。").setPositiveButton("知道了", null).setNeutralButton("提取") { _, _ -> extractEntry(row) }.show()
        } else if (extension in textExtensions) {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { ZipBrowser.readTextEntry(archive, entry.name) } }
                result.onSuccess { text ->
                    val scroll = ScrollView(this@ZipBrowserActivity)
                    val textView = TextView(this@ZipBrowserActivity).apply {
                        this.text = text
                        typeface = android.graphics.Typeface.MONOSPACE
                        textSize = 12f
                        setTextIsSelectable(true)
                        setPadding(36, 24, 36, 24)
                    }
                    scroll.addView(textView)
                    AlertDialog.Builder(this@ZipBrowserActivity).setTitle(entry.name).setView(scroll).setPositiveButton("关闭", null).setNeutralButton("提取") { _, _ -> extractEntry(row) }.show()
                }.onFailure { Toast.makeText(this@ZipBrowserActivity, "无法预览：${it.message}", Toast.LENGTH_LONG).show() }
            }
        } else if (extension in imageExtensions) {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { ZipBrowser.extractEntry(archive, entry.name, File(cacheDir, "zip_preview")) } }
                result.onSuccess { startActivity(Intent(this@ZipBrowserActivity, ImageActivity::class.java).putExtra("path", it.absolutePath)) }
                    .onFailure { Toast.makeText(this@ZipBrowserActivity, "预览失败：${it.message}", Toast.LENGTH_LONG).show() }
            }
        } else AlertDialog.Builder(this).setTitle(entry.name).setMessage("此条目不支持直接预览，可先提取到原文件旁。").setPositiveButton("提取") { _, _ -> extractEntry(row) }.setNegativeButton("取消", null).show()
    }

    private fun extractEntry(row: SimpleRow) {
        val entry = entries.firstOrNull { it.name == row.id } ?: return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ZipBrowser.extractEntry(archive, entry.name, archive.parentFile) } }
            Toast.makeText(this@ZipBrowserActivity, result.fold({ "已提取：${it.absolutePath}" }, { "提取失败：${it.message}" }), Toast.LENGTH_LONG).show()
        }
    }

    private fun extractAll() {
        val dialog = AlertDialog.Builder(this).setMessage("正在安全解压全部条目…").setCancelable(false).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { FileOperations.unzip(archive, archive.parentFile) } }
            dialog.dismiss()
            Toast.makeText(this@ZipBrowserActivity, result.fold({ "已解压到 ${it.absolutePath}" }, { "解压失败：${it.message}" }), Toast.LENGTH_LONG).show()
        }
    }

    private fun showSearch() {
        val input = EditText(this).apply { hint = "文件名或路径"; setPadding(48, 24, 48, 8) }
        AlertDialog.Builder(this).setTitle("搜索压缩包").setView(input).setNegativeButton("重置") { _, _ -> showEntries(entries) }
            .setPositiveButton("搜索") { _, _ -> showEntries(entries.filter { it.name.contains(input.text, true) }) }.show()
    }
}
