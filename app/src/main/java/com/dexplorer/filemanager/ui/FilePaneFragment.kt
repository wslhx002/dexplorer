package com.dexplorer.filemanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.dexplorer.filemanager.R
import com.dexplorer.filemanager.core.AppPreferences
import com.dexplorer.filemanager.core.BookmarkStore
import com.dexplorer.filemanager.core.FileOperations
import com.dexplorer.filemanager.core.SortMode
import com.dexplorer.filemanager.core.archiveExtensions
import com.dexplorer.filemanager.core.formatSize
import com.dexplorer.filemanager.core.formatTime
import com.dexplorer.filemanager.databinding.FragmentFilePaneBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FilePaneFragment : Fragment() {
    interface Host {
        fun paneDirectory(index: Int): File?
        fun otherPaneDirectory(index: Int): File?
        fun onPaneStateChanged(index: Int)
        fun onPaneActivated(index: Int)
        fun refreshPane(index: Int)
        fun refreshPanes()
        fun openFile(file: File)
        fun openFileWith(file: File)
    }

    private var _binding: FragmentFilePaneBinding? = null
    private val binding get() = _binding!!
    private val host get() = requireActivity() as Host
    private val index by lazy { requireArguments().getInt("index") }
    private lateinit var prefs: AppPreferences
    private lateinit var adapter: FileAdapter
    private var directory: File? = null
    private var loadJob: Job? = null
    private var stats = ""
    private val backStack = ArrayDeque<String>()
    private val forwardStack = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(requireContext())
        val saved = savedInstanceState?.getString("path") ?: prefs.panePath(index)
        val fallback = Environment.getExternalStorageDirectory()
        directory = (saved?.let(::File) ?: fallback).takeIf { it.isDirectory }
            ?: requireContext().getExternalFilesDir(null)
            ?: requireContext().filesDir
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFilePaneBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = FileAdapter(
            onOpen = ::open,
            onMenu = ::showItemMenu,
            onSelectionChanged = { host.onPaneStateChanged(index) },
            onActivate = { host.onPaneActivated(index) }
        )
        binding.fileList.layoutManager = LinearLayoutManager(requireContext())
        binding.fileList.adapter = adapter
        binding.root.setOnClickListener { host.onPaneActivated(index) }
        binding.emptyState.setOnClickListener { host.onPaneActivated(index) }
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        directory?.let { outState.putString("path", it.absolutePath) }
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        _binding = null
        super.onDestroyView()
    }

    fun currentDirectory(): File? = directory
    fun selectedFiles(): List<File> = if (::adapter.isInitialized) adapter.selectedFiles else emptyList()
    fun selectionCount(): Int = selectedFiles().size
    fun displayPath(): String = directory?.absolutePath ?: ""
    fun statsText(): String = stats

    fun setActive(active: Boolean) {
        if (_binding == null) return
        binding.activeIndicator.setBackgroundColor(
            if (active) requireContext().getColor(R.color.accent) else requireContext().getColor(android.R.color.transparent)
        )
    }

    fun clearSelection(): Boolean {
        if (!::adapter.isInitialized || !adapter.hasSelection) return false
        adapter.clearSelection()
        return true
    }

    fun navigateTo(file: File) = navigateTo(file, true)

    private fun navigateTo(file: File, recordHistory: Boolean) {
        if (!file.isDirectory) return
        val previous = directory
        if (recordHistory && previous != null && previous.absolutePath != file.absolutePath) {
            backStack.addLast(previous.absolutePath)
            forwardStack.clear()
        }
        directory = file
        prefs.savePanePath(index, file.absolutePath)
        clearSelection()
        refresh()
    }

    fun goBack(): Boolean {
        val target = backStack.removeLastOrNull() ?: return false
        directory?.let { forwardStack.addLast(it.absolutePath) }
        navigateTo(File(target), false)
        return true
    }

    fun goForward(): Boolean {
        val target = forwardStack.removeLastOrNull() ?: return false
        directory?.let { backStack.addLast(it.absolutePath) }
        navigateTo(File(target), false)
        return true
    }

    fun navigateUp(): Boolean {
        val parent = directory?.parentFile ?: return false
        if (parent.absolutePath == directory?.absolutePath || !parent.canRead()) return false
        navigateTo(parent)
        return true
    }

    fun refresh() {
        val current = directory ?: return
        if (_binding == null || !::adapter.isInitialized) return
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!current.isDirectory) throw java.io.FileNotFoundException("目录不存在")
                    if (!current.canRead()) throw java.io.IOException("没有读取权限，请在设置中授权")
                    val items = current.listFiles()?.toList() ?: throw java.io.IOException("系统拒绝读取此目录")
                    sort(items.filter { prefs.showHidden || !it.isHidden })
                }
            }
            if (_binding == null) return@launch
            result.onSuccess { files ->
                adapter.submit(files)
                stats = storageStats(current, files)
                binding.emptyState.isVisible = files.isEmpty()
                binding.fileList.isVisible = files.isNotEmpty()
                binding.emptyTitle.text = "这里空空如也"
                binding.emptyMessage.text = "通过底部 + 新建文件或文件夹"
            }.onFailure { error ->
                adapter.submit(emptyList())
                stats = "目录不可用"
                binding.emptyState.isVisible = true
                binding.fileList.isVisible = false
                binding.emptyTitle.text = "无法读取此目录"
                binding.emptyMessage.text = error.message ?: "请检查路径与存储权限"
            }
            host.onPaneStateChanged(index)
        }
    }

    private fun storageStats(dir: File, files: List<File>): String {
        val folders = files.count { it.isDirectory }
        val documents = files.size - folders
        return "文件夹:$folders 文件:$documents 储存:${formatSize(dir.freeSpace)}/${formatSize(dir.totalSpace)}"
    }

    private fun sort(files: List<File>): List<File> {
        val comparator = when (prefs.sortMode) {
            SortMode.NAME -> compareBy<File> { it.name.lowercase() }
            SortMode.TIME -> compareBy { it.lastModified() }
            SortMode.SIZE -> compareBy { if (it.isFile) it.length() else 0L }
            SortMode.TYPE -> compareBy({ it.extension.lowercase() }, { it.name.lowercase() })
        }.let { if (prefs.descending) it.reversed() else it }
        return files.sortedWith(compareByDescending<File> { it.isDirectory }.then(comparator))
    }

    private fun open(file: File) {
        host.onPaneActivated(index)
        if (file.isDirectory) navigateTo(file) else host.openFile(file)
    }

    fun showPaneMenu(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.inflate(R.menu.menu_pane)
        popup.menu.findItem(R.id.action_hidden).title = if (prefs.showHidden) "隐藏点文件" else "显示点文件"
        popup.setOnMenuItemClickListener { item -> handlePaneMenu(item.itemId, anchor); true }
        popup.show()
    }

    fun handlePaneMenu(itemId: Int, anchor: View) {
        when (itemId) {
            R.id.action_root -> showRoots()
            R.id.action_jump -> showPathDialog()
            R.id.action_search -> showSearchDialog()
            R.id.action_new_folder -> showInput("新建文件夹", "文件夹名称") { create(it, true) }
            R.id.action_new_file -> showInput("新建文本文件", "例如 notes.txt") { create(it, false) }
            R.id.action_sort -> showSortDialog()
            R.id.action_hidden -> { prefs.showHidden = !prefs.showHidden; refresh() }
            R.id.action_select_all -> adapter.selectAll()
            R.id.action_invert -> adapter.invertSelection()
            R.id.action_sync -> host.otherPaneDirectory(index)?.let(::navigateTo) ?: toast("另一侧目录不可用")
            R.id.action_refresh -> refresh()
        }
    }

    private fun showRoots() {
        val roots = linkedMapOf<String, File>()
        roots["内部存储"] = Environment.getExternalStorageDirectory()
        roots["下载"] = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        roots["图片"] = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        roots["文档"] = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        roots["应用私有目录"] = requireContext().getExternalFilesDir(null) ?: requireContext().filesDir
        File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" }?.forEach { roots["存储设备 ${it.name}"] = it }
        AlertDialog.Builder(requireContext()).setTitle("选择存储位置")
            .setItems(roots.keys.toTypedArray()) { _, which -> navigateTo(roots.values.elementAt(which)) }
            .setNegativeButton("取消", null).show()
    }

    fun showPathDialog() {
        showInput("跳转到路径", "输入绝对路径", directory?.absolutePath ?: "") { path ->
            val target = File(path)
            if (target.isDirectory) navigateTo(target) else toast("目录不存在：$path")
        }
    }

    private fun showSortDialog() {
        val modes = SortMode.entries
        val labels = arrayOf("名称", "修改时间", "文件大小", "类型")
        AlertDialog.Builder(requireContext()).setTitle("排序方式").setSingleChoiceItems(labels, modes.indexOf(prefs.sortMode)) { dialog, which ->
            prefs.sortMode = modes[which]
            dialog.dismiss()
            AlertDialog.Builder(requireContext()).setTitle("排列顺序").setItems(arrayOf("正序", "倒序")) { _, order ->
                prefs.descending = order == 1
                refresh()
            }.show()
        }.setNegativeButton("取消", null).show()
    }

    private fun showSearchDialog() {
        showInput("递归搜索当前目录", "输入文件名关键词") { query -> search(query) }
    }

    private fun search(query: String) {
        val root = directory ?: return
        if (query.isBlank()) return
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            binding.emptyState.isVisible = true
            binding.emptyTitle.text = "正在搜索…"
            binding.emptyMessage.text = query
            binding.fileList.isVisible = false
            val results = withContext(Dispatchers.IO) {
                val output = mutableListOf<File>()
                fun scan(dir: File, depth: Int) {
                    if (depth > 12 || output.size >= 500) return
                    dir.listFiles()?.forEach { file ->
                        if (output.size >= 500) return@forEach
                        if ((prefs.showHidden || !file.isHidden) && file.name.contains(query, true)) output.add(file)
                        if (file.isDirectory && (prefs.showHidden || !file.isHidden)) scan(file, depth + 1)
                    }
                }
                scan(root, 0)
                sort(output)
            }
            if (_binding == null) return@launch
            adapter.submit(results)
            stats = "搜索“$query” · 找到 ${results.size} 项"
            binding.emptyState.isVisible = results.isEmpty()
            binding.fileList.isVisible = results.isNotEmpty()
            binding.emptyTitle.text = "没有匹配结果"
            binding.emptyMessage.text = "换个关键词试试"
            host.onPaneStateChanged(index)
        }
    }

    fun showNewDialog() {
        host.onPaneActivated(index)
        AlertDialog.Builder(requireContext()).setTitle("在当前目录新建").setItems(arrayOf("文件夹", "空白文本文件")) { _, which ->
            showInput(if (which == 0) "新建文件夹" else "新建文本文件", if (which == 0) "文件夹名称" else "例如 notes.txt") { create(it, which == 0) }
        }.setNegativeButton("取消", null).show()
    }

    private fun create(name: String, folder: Boolean) {
        if (name.isBlank() || name.contains('/')) { toast("名称不能为空或包含 /"); return }
        val target = File(directory, name)
        if (target.exists()) { toast("同名项目已存在"); return }
        val success = if (folder) target.mkdirs() else runCatching { target.writeText("") }.isSuccess
        if (success) {
            refresh()
            if (!folder) host.openFile(target)
        } else toast("创建失败，请检查权限")
    }

    private fun showItemMenu(file: File, anchor: View) {
        host.onPaneActivated(index)
        val popup = PopupMenu(requireContext(), anchor)
        popup.inflate(R.menu.menu_file_item)
        popup.menu.findItem(R.id.action_extract).isVisible = file.isFile && (file.extension.lowercase() in archiveExtensions || file.extension.equals("apk", true))
        popup.menu.findItem(R.id.action_zip).isVisible = file.exists()
        popup.menu.findItem(R.id.action_bookmark).isVisible = file.isDirectory
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_open -> open(file)
                R.id.action_open_with -> host.openFileWith(file)
                R.id.action_rename -> renameDialog(file)
                R.id.action_duplicate -> runFileTask("正在创建副本…", { FileOperations.duplicate(file) }, "副本已创建")
                R.id.action_copy_path -> {
                    requireContext().getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("文件路径", file.absolutePath))
                    toast("完整路径已复制")
                }
                R.id.action_zip -> runFileTask("正在压缩…", { FileOperations.zip(file, directory!!) }, "ZIP 已创建")
                R.id.action_extract -> runFileTask("正在解压…", { FileOperations.unzip(file, directory!!) }, "已解压到独立目录")
                R.id.action_properties -> showProperties(file)
                R.id.action_bookmark -> { BookmarkStore(requireContext()).add(file); toast("已收藏 ${file.name}") }
            }
            true
        }
        popup.show()
    }

    fun renameDialog(file: File) {
        showInput("重命名", "新名称", file.name) { name ->
            if (name.isBlank() || name.contains('/')) { toast("名称无效"); return@showInput }
            val target = File(file.parentFile, name)
            if (target.exists()) { toast("同名项目已存在"); return@showInput }
            if (file.renameTo(target)) { refresh(); host.refreshPane(1 - index) } else toast("重命名失败")
        }
    }

    private fun showProperties(file: File) {
        val progress = AlertDialog.Builder(requireContext()).setMessage("正在读取属性…").setCancelable(false).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) {
                val countAndSize = if (file.isDirectory) {
                    var count = 0L
                    var bytes = 0L
                    file.walkTopDown().onFail { _, _ -> }.forEach { if (it.isFile) { count++; bytes += it.length() } }
                    "$count 个文件 · ${formatSize(bytes)}"
                } else "${formatSize(file.length())} (${file.length()} 字节)"
                val hash = if (file.isFile && file.length() <= 1024L * 1024 * 1024) runCatching { FileOperations.sha256(file) }.getOrElse { "无法计算" } else "不计算"
                "路径：${file.absolutePath}\n\n类型：${if (file.isDirectory) "文件夹" else file.extension.ifEmpty { "文件" }}\n大小：$countAndSize\n修改：${formatTime(file.lastModified())}\n权限：${if (file.canRead()) "可读 " else ""}${if (file.canWrite()) "可写 " else ""}${if (file.canExecute()) "可执行" else ""}\n\nSHA-256：\n$hash"
            }
            progress.dismiss()
            if (_binding != null) AlertDialog.Builder(requireContext()).setTitle(file.name).setMessage(message).setPositiveButton("完成", null).show()
        }
    }

    private fun runFileTask(message: String, task: () -> File, success: String) {
        val dialog = AlertDialog.Builder(requireContext()).setMessage(message).setCancelable(false).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { task() } }
            dialog.dismiss()
            if (_binding == null) return@launch
            result.onSuccess {
                refresh()
                host.refreshPane(1 - index)
                toast("$success：${it.name}")
            }.onFailure { toast("操作失败：${it.message}") }
        }
    }

    private fun showInput(title: String, hint: String, value: String = "", onConfirm: (String) -> Unit) {
        val input = EditText(requireContext()).apply {
            this.hint = hint
            setText(value)
            setSelection(value.length)
            setSingleLine(true)
            setPadding(48, 24, 48, 8)
        }
        AlertDialog.Builder(requireContext()).setTitle(title).setView(input).setNegativeButton("取消", null)
            .setPositiveButton("确定") { _, _ -> onConfirm(input.text.toString().trim()) }.show()
        input.requestFocus()
    }

    private fun toast(message: String) = Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()

    companion object {
        fun newInstance(index: Int) = FilePaneFragment().apply { arguments = Bundle().apply { putInt("index", index) } }
    }
}
