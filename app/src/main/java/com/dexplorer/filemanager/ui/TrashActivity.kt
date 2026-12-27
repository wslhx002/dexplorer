package com.dexplorer.filemanager.ui

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dexplorer.filemanager.core.TrashEntry
import com.dexplorer.filemanager.core.TrashManager
import com.dexplorer.filemanager.core.formatSize
import com.dexplorer.filemanager.core.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TrashActivity : ToolActivity() {
    private lateinit var manager: TrashManager
    private lateinit var adapter: SimpleListAdapter
    private var entries: List<TrashEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = TrashManager(this)
        val page = verticalPage(0)
        val hint = label("点按恢复 · 长按彻底删除", 12f).apply { setPadding(48, 8, 48, 12) }
        val list = RecyclerView(this)
        adapter = SimpleListAdapter(::restore) { entry -> confirmDelete(entry); true }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        page.addView(hint)
        page.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setToolContent("回收站", page, "保存在应用私有存储中")
        load()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add("清空回收站").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.title == "清空回收站") {
            AlertDialog.Builder(this).setTitle("彻底删除回收站全部内容？").setMessage("此操作不可撤销。").setNegativeButton("取消", null).setPositiveButton("全部删除") { _, _ ->
                lifecycleScope.launch { withContext(Dispatchers.IO) { manager.clear() }; load(); Toast.makeText(this@TrashActivity, "回收站已清空", Toast.LENGTH_SHORT).show() }
            }.show()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun load() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { manager.all() } }
            result.onSuccess { items ->
                entries = items
                adapter.submit(entries.map { SimpleRow(it.id, File(it.originalPath).name, "${it.originalPath}\n删除于 ${formatTime(it.deletedAt)}", formatSize(it.size)) })
                supportActionBar?.subtitle = "${entries.size} 项 · ${formatSize(entries.sumOf { it.size })}"
            }.onFailure {
                Toast.makeText(this@TrashActivity, it.message ?: "回收站索引读取失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun restore(row: SimpleRow) {
        val entry = entries.firstOrNull { it.id == row.id } ?: return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { manager.restore(entry) } }
            result.onSuccess { Toast.makeText(this@TrashActivity, "已恢复到 ${it.absolutePath}", Toast.LENGTH_LONG).show() }
                .onFailure { Toast.makeText(this@TrashActivity, "恢复失败：${it.message}", Toast.LENGTH_LONG).show() }
            load()
        }
    }

    private fun confirmDelete(row: SimpleRow) {
        val entry = entries.firstOrNull { it.id == row.id } ?: return
        AlertDialog.Builder(this).setTitle("彻底删除 ${File(entry.originalPath).name}？").setMessage("文件将无法恢复。").setNegativeButton("取消", null).setPositiveButton("彻底删除") { _, _ ->
            lifecycleScope.launch { val result = withContext(Dispatchers.IO) { runCatching { manager.delete(entry) } }; Toast.makeText(this@TrashActivity, result.fold({ "已彻底删除" }, { it.message ?: "删除失败" }), Toast.LENGTH_SHORT).show(); load() }
        }.show()
    }
}
