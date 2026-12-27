package com.dexplorer.filemanager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Menu
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.dexplorer.filemanager.core.AppPreferences
import com.dexplorer.filemanager.core.Bookmark
import com.dexplorer.filemanager.core.BookmarkStore
import com.dexplorer.filemanager.core.FileOperations
import com.dexplorer.filemanager.core.TrashManager
import com.dexplorer.filemanager.databinding.ActivityMainBinding
import com.dexplorer.filemanager.ui.FileOpener
import com.dexplorer.filemanager.ui.FilePaneFragment
import com.dexplorer.filemanager.ui.InstalledAppsActivity
import com.dexplorer.filemanager.ui.KeyVaultActivity
import com.dexplorer.filemanager.ui.SettingsActivity
import com.dexplorer.filemanager.ui.SignerActivity
import com.dexplorer.filemanager.ui.StorageActivity
import com.dexplorer.filemanager.ui.TrashActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity(), FilePaneFragment.Host {
    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private var permissionRequested = false
    private var activeIndex = 0

    private val legacyPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshPanes()
        if (!hasStorageAccess()) showPermissionExplanation()
    }
    private val allFilesSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshPanes() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = AppPreferences(this)
        activeIndex = savedInstanceState?.getInt("active") ?: 0

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.leftContainer, FilePaneFragment.newInstance(0), "pane_0")
                .add(R.id.rightContainer, FilePaneFragment.newInstance(1), "pane_1")
                .commit()
        }

        binding.toolbar.title = Environment.getExternalStorageDirectory().absolutePath
        binding.toolbar.setNavigationOnClickListener { showMainMenu() }
        binding.toolbar.inflateMenu(R.menu.menu_pane)
        binding.toolbar.setOnMenuItemClickListener { item ->
            activePane()?.handlePaneMenu(item.itemId, binding.toolbar)
            true
        }
        binding.toolbar.setOnClickListener { activePane()?.showPathDialog() }

        binding.backButton.setOnClickListener { activePane()?.goBack() }
        binding.forwardButton.setOnClickListener { activePane()?.goForward() }
        binding.addButton.setOnClickListener { activePane()?.showNewDialog() }
        binding.swapButton.setOnClickListener { swapPanes() }
        binding.upNavButton.setOnClickListener { activePane()?.navigateUp() }

        binding.copyButton.setOnClickListener { transferSelection(false) }
        binding.moveButton.setOnClickListener { transferSelection(true) }
        binding.shareButton.setOnClickListener {
            activePane()?.let {
                if (it.selectedFiles().isEmpty()) toast("请先选择要分享的文件") else FileOpener.share(this, it.selectedFiles())
            }
        }
        binding.deleteButton.setOnClickListener { deleteSelection() }
        binding.moreButton.setOnClickListener { showSelectionMenu() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val pane = activePane()
                when {
                    pane == null -> finish()
                    pane.clearSelection() -> Unit
                    pane.goBack() -> Unit
                    pane.navigateUp() -> Unit
                    else -> finish()
                }
            }
        })
        if (!hasStorageAccess()) showPermissionExplanation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("active", activeIndex)
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) refreshPanes()
    }

    private fun pane(index: Int): FilePaneFragment? = supportFragmentManager.findFragmentByTag("pane_$index") as? FilePaneFragment
    private fun activePane(): FilePaneFragment? = pane(activeIndex)

    override fun paneDirectory(index: Int): File? = pane(index)?.currentDirectory()
    override fun otherPaneDirectory(index: Int): File? = paneDirectory(1 - index)

    override fun onPaneActivated(index: Int) {
        if (activeIndex == index) return
        activeIndex = index
        updateIndicators()
        updateHeader()
    }

    override fun onPaneStateChanged(index: Int) {
        updateIndicators()
        updateHeader()
        val selected = pane(0)?.selectionCount() ?: 0
        val selectedRight = pane(1)?.selectionCount() ?: 0
        binding.selectionBar.isVisible = selected + selectedRight > 0
        binding.navBar.isVisible = selected + selectedRight == 0
    }

    private fun updateIndicators() {
        pane(0)?.setActive(activeIndex == 0)
        pane(1)?.setActive(activeIndex == 1)
    }

    private fun updateHeader() {
        val pane = activePane() ?: return
        val selected = pane.selectionCount()
        binding.toolbar.title = pane.displayPath()
        binding.toolbar.subtitle = if (selected > 0) "已选 $selected 项 · ${pane.statsText()}" else pane.statsText()
    }

    private fun swapPanes() {
        val left = pane(0)?.currentDirectory() ?: return
        val right = pane(1)?.currentDirectory() ?: return
        if (left == right) { toast("两侧已在同一目录"); return }
        pane(0)?.navigateTo(right)
        pane(1)?.navigateTo(left)
        updateHeader()
    }

    override fun refreshPane(index: Int) { pane(index)?.refresh() }
    override fun refreshPanes() { pane(0)?.refresh(); pane(1)?.refresh() }

    override fun openFile(file: File) = FileOpener.open(this, file)
    override fun openFileWith(file: File) = FileOpener.openWith(this, file)

    private fun showMainMenu() {
        val popup = PopupMenu(this, binding.toolbar)
        popup.inflate(R.menu.menu_main)
        popup.setOnMenuItemClickListener { item -> onMainMenu(item.itemId) }
        popup.show()
    }

    private fun onMainMenu(id: Int): Boolean {
        when (id) {
            R.id.action_new -> activePane()?.showNewDialog()
            R.id.action_bookmarks -> showBookmarks()
            R.id.action_apps -> startActivity(Intent(this, InstalledAppsActivity::class.java))
            R.id.action_signer -> startActivity(Intent(this, SignerActivity::class.java))
            R.id.action_keys -> startActivity(Intent(this, KeyVaultActivity::class.java))
            R.id.action_storage -> startActivity(Intent(this, StorageActivity::class.java).putExtra("path", activePane()?.currentDirectory()?.absolutePath))
            R.id.action_trash -> startActivity(Intent(this, TrashActivity::class.java))
            R.id.action_settings -> startActivity(Intent(this, SettingsActivity::class.java))
            R.id.action_about -> showAbout()
            else -> return false
        }
        return true
    }

    private fun transferSelection(move: Boolean) {
        val sourcePane = activePane() ?: return
        val sources = sourcePane.selectedFiles()
        if (sources.isEmpty()) {
            toast("请先长按选择文件或文件夹")
            return
        }
        val destination = otherPaneDirectory(activeIndex)
        if (destination == null || !destination.isDirectory) {
            toast("另一侧目录不可用")
            return
        }
        val progress = progressDialog(if (move) "正在移动…" else "正在复制…")
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    sources.forEach { if (move) FileOperations.moveRecursively(it, destination) else FileOperations.copyRecursively(it, destination) }
                }
            }
            progress.dismiss()
            sourcePane.clearSelection()
            refreshPanes()
            toast(result.fold({ "已${if (move) "移动" else "复制"} ${sources.size} 项到另一侧" }, { "操作未完成：${it.message}" }))
        }
    }

    private fun deleteSelection() {
        val pane = activePane() ?: return
        val files = pane.selectedFiles()
        if (files.isEmpty()) { toast("请先选择要删除的项目"); return }
        val execute = {
            val progress = progressDialog(if (prefs.useTrash) "正在移入回收站…" else "正在彻底删除…")
            lifecycleScope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        if (prefs.useTrash) files.forEach { TrashManager(this@MainActivity).moveToTrash(it) }
                        else files.forEach { if (!FileOperations.deleteRecursively(it)) throw java.io.IOException("无法删除 ${it.name}") }
                    }
                }
                progress.dismiss()
                pane.clearSelection()
                refreshPanes()
                toast(result.fold({ if (prefs.useTrash) "已移入回收站，可随时恢复" else "已彻底删除" }, { "删除失败：${it.message}" }))
            }
        }
        if (prefs.confirmDelete) {
            AlertDialog.Builder(this).setTitle("删除 ${files.size} 项？")
                .setMessage(if (prefs.useTrash) "项目将移入应用回收站，原目录不再保留。" else "此操作会彻底删除，无法撤销！")
                .setNegativeButton("取消", null).setPositiveButton("确认") { _, _ -> execute() }.show()
        } else execute()
    }

    private fun showSelectionMenu() {
        val pane = activePane() ?: return
        val files = pane.selectedFiles()
        if (files.isEmpty()) { toast("请先长按选择项目"); return }
        val popup = PopupMenu(this, binding.moreButton)
        popup.menu.add(Menu.NONE, 100, Menu.NONE, "全部压缩为一个 ZIP")
        if (files.size == 1) popup.menu.add(Menu.NONE, 101, Menu.NONE, "重命名")
        popup.menu.add(Menu.NONE, 102, Menu.NONE, "复制完整路径")
        popup.menu.add(Menu.NONE, 103, Menu.NONE, "计算 SHA-256")
        popup.menu.add(Menu.NONE, 104, Menu.NONE, "取消选择")
        popup.setOnMenuItemClickListener {
            when (it.itemId) {
                100 -> compressSelection(files)
                101 -> pane.renameDialog(files.first())
                102 -> {
                    val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("文件路径", files.joinToString("\n") { file -> file.absolutePath }))
                    toast("路径已复制")
                }
                103 -> showHashes(files.filter { file -> file.isFile })
                104 -> pane.clearSelection()
            }
            true
        }
        popup.show()
    }

    private fun compressSelection(files: List<File>) {
        val pane = activePane() ?: return
        val destination = pane.currentDirectory() ?: return
        val progress = progressDialog("正在压缩…")
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    if (files.size == 1) FileOperations.zip(files.first(), destination)
                    else {
                        val staging = File(cacheDir, "batch_${System.currentTimeMillis()}")
                        staging.mkdirs()
                        files.forEach { FileOperations.copyRecursively(it, staging) }
                        val zip = FileOperations.zip(staging, destination)
                        FileOperations.deleteRecursively(staging)
                        zip
                    }
                }
            }
            progress.dismiss()
            refreshPanes()
            toast(result.fold({ "已创建 ${it.name}" }, { "压缩失败：${it.message}" }))
        }
    }

    private fun showHashes(files: List<File>) {
        if (files.isEmpty()) { toast("目录不计算校验值"); return }
        val progress = progressDialog("正在计算 SHA-256…")
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) { files.joinToString("\n\n") { runCatching { "${it.name}\n${FileOperations.sha256(it)}" }.getOrElse { error -> "${it.name}\n${error.message}" } } }
            progress.dismiss()
            AlertDialog.Builder(this@MainActivity).setTitle("SHA-256").setMessage(text).setPositiveButton("完成", null).show()
        }
    }

    private fun showBookmarks() {
        val store = BookmarkStore(this)
        val defaults = listOf(
            Bookmark("内部存储", Environment.getExternalStorageDirectory().absolutePath),
            Bookmark("下载", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath)
        )
        val bookmarks = defaults + store.all()
        AlertDialog.Builder(this).setTitle("收藏与快捷目录")
            .setItems(bookmarks.map { "${it.name}\n${it.path}" }.toTypedArray()) { _, which ->
                val file = File(bookmarks[which].path)
                if (file.isDirectory) activePane()?.navigateTo(file) else toast("目录不存在或已移动")
            }.setNegativeButton("关闭", null).setNeutralButton("管理收藏") { _, _ -> manageBookmarks() }.show()
    }

    private fun manageBookmarks() {
        val store = BookmarkStore(this)
        val items = store.all()
        if (items.isEmpty()) { toast("在文件菜单中可收藏目录"); return }
        AlertDialog.Builder(this).setTitle("点按移除收藏").setItems(items.map { "${it.name}\n${it.path}" }.toTypedArray()) { _, which ->
            store.remove(items[which]); toast("已移除收藏")
        }.setNegativeButton("关闭", null).show()
    }

    private fun hasStorageAccess(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun showPermissionExplanation() {
        if (permissionRequested) return
        permissionRequested = true
        AlertDialog.Builder(this).setTitle("授予本地文件访问权限")
            .setMessage("nq管理器完全离线运行。为管理共享存储中的文件，需要“所有文件访问”权限；拒绝后仍可使用应用私有目录。\n\n应用没有网络权限，不会上传任何文件。")
            .setCancelable(false).setNegativeButton("暂不授权") { _, _ -> permissionRequested = false }
            .setPositiveButton("去授权") { _, _ ->
                permissionRequested = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                    allFilesSettings.launch(runCatching { intent }.getOrElse { Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION) })
                } else legacyPermissions.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
            }.show()
    }

    private fun showAbout() {
        AlertDialog.Builder(this).setTitle("nq管理器 1.1.0")
            .setMessage("为爱发电，永久无账号、无 VIP、无广告、无网络权限。\n\n同屏双栏文件管理 · 跨栏复制/移动 · 后退/前进 · ZIP 解压缩 · 文本编辑 · 图片查看 · APK 解包/重打包 · 安装包提取 · 本地 AndroidKeyStore 密钥 · APK v1/v2/v3 签名与校验 · 回收站 · 存储分析。\n\nAPK 解包采用 ZIP 资源级解包，不等同于完整 Smali 反编译。修改后需重新打包并签名才能安装；覆盖安装还需与原应用签名一致。\n\n所有操作均由你主动触发。删除、签名和安装前请保留备份。")
            .setPositiveButton("知道了", null).show()
    }

    fun progressDialog(message: String): AlertDialog {
        val view = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(48, 36, 48, 36)
            addView(android.widget.ProgressBar(context))
            addView(android.widget.TextView(context).apply { text = message; setPadding(32, 0, 0, 0) })
        }
        return AlertDialog.Builder(this).setView(view).setCancelable(false).show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
