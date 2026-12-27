package com.dexplorer.filemanager.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.dexplorer.filemanager.R
import com.dexplorer.filemanager.core.FileOperations
import com.dexplorer.filemanager.core.formatSize
import com.dexplorer.filemanager.databinding.ActivityEditorBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class EditorActivity : ToolActivity() {
    private lateinit var binding: ActivityEditorBinding
    private lateinit var file: File
    private var changed = false
    private var searchIndex = 0
    private var horizontallyScrolling = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        file = File(intent.getStringExtra("path") ?: run { finish(); return })
        binding = ActivityEditorBinding.inflate(layoutInflater)
        setToolContent(file.name, binding.root, file.absolutePath)
        binding.editor.setHorizontallyScrolling(true)
        binding.editor.doAfterTextChanged {
            changed = true
            updateStatus()
        }
        binding.findNext.setOnClickListener { findNext() }
        load()
    }

    private fun load() {
        if (file.length() > 10 * 1024 * 1024) {
            Toast.makeText(this, "为避免内存不足，编辑器仅支持 10 MB 以内文本", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = file.readBytes()
                    if (bytes.take(8192).contains(0)) throw IllegalArgumentException("检测到二进制内容，已拒绝按文本打开")
                    bytes.toString(Charsets.UTF_8)
                }
            }
            result.onSuccess {
                binding.editor.setText(it)
                changed = false
                updateStatus()
            }.onFailure {
                Toast.makeText(this@EditorActivity, "无法打开：${it.message}", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_editor, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_save -> save(file)
            R.id.action_save_as -> saveAs()
            R.id.action_find -> {
                binding.findBar.isVisible = !binding.findBar.isVisible
                if (binding.findBar.isVisible) binding.findInput.requestFocus()
            }
            R.id.action_wrap -> {
                horizontallyScrolling = !horizontallyScrolling
                binding.editor.setHorizontallyScrolling(horizontallyScrolling)
                Toast.makeText(this, if (horizontallyScrolling) "已关闭自动换行" else "已开启自动换行", Toast.LENGTH_SHORT).show()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun save(target: File) {
        val text = binding.editor.text.toString()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (target == file && file.exists() && file.length() > 0) file.copyTo(FileOperations.uniqueFile(File(file.parentFile, "${file.name}.bak")))
                    target.writeText(text)
                }
            }
            Toast.makeText(this@EditorActivity, result.fold({ "已保存 ${target.name}" }, { "保存失败：${it.message}" }), Toast.LENGTH_LONG).show()
            if (result.isSuccess) { changed = false; if (target == file) load() else finish() }
        }
    }

    private fun saveAs() {
        val input = EditText(this).apply { setText(file.name); setPadding(48, 24, 48, 8) }
        AlertDialog.Builder(this).setTitle("另存到当前目录").setView(input).setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
            val target = File(file.parentFile, input.text.toString())
            if (target.exists()) Toast.makeText(this, "文件已存在", Toast.LENGTH_SHORT).show() else save(target)
        }.show()
    }

    private fun findNext() {
        val query = binding.findInput.text.toString()
        val content = binding.editor.text.toString()
        if (query.isEmpty()) return
        val index = content.indexOf(query, searchIndex, ignoreCase = true).let { if (it < 0) content.indexOf(query, 0, true) else it }
        if (index >= 0) {
            binding.editor.requestFocus()
            binding.editor.setSelection(index, index + query.length)
            searchIndex = index + query.length
        } else Toast.makeText(this, "未找到", Toast.LENGTH_SHORT).show()
    }

    private fun updateStatus() {
        val text = binding.editor.text
        binding.status.text = "${text?.length ?: 0} 字符 · ${text?.lines()?.size ?: 0} 行 · UTF-8${if (changed) " · 未保存" else ""}"
    }

    @Deprecated("系统返回拦截")
    override fun onBackPressed() {
        if (!changed) { super.onBackPressed(); return }
        AlertDialog.Builder(this).setTitle("放弃未保存的修改？").setMessage("返回将丢失当前编辑内容。")
            .setNegativeButton("继续编辑", null).setPositiveButton("放弃") { _, _ -> super.onBackPressed() }.show()
    }
}
