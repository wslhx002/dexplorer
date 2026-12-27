package com.dexplorer.filemanager.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.dexplorer.filemanager.BuildConfig
import com.dexplorer.filemanager.core.AppPreferences
import com.dexplorer.filemanager.core.FileOperations
import com.dexplorer.filemanager.core.formatSize
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : ToolActivity() {
    private lateinit var prefs: AppPreferences
    private lateinit var permissionStatus: android.widget.TextView
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { updatePermission() }
    private val legacyLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updatePermission() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        val page = verticalPage()
        page.addView(label("文件行为", 18f, true))
        page.addView(switch("显示隐藏文件", "显示名称以 . 开头的项目", prefs.showHidden) { prefs.showHidden = it })
        page.addView(switch("删除时移入回收站", "关闭后将彻底删除，请谨慎使用", prefs.useTrash) { prefs.useTrash = it })
        page.addView(switch("删除前确认", "批量删除操作的安全确认", prefs.confirmDelete) { prefs.confirmDelete = it })
        page.addView(label("存储与隐私", 18f, true).apply { setPadding(0, 40, 0, 0) })
        permissionStatus = label("", 13f).apply { setPadding(0, 12, 0, 12) }
        page.addView(permissionStatus)
        page.addView(actionButton("管理系统文件访问权限") { requestStoragePermission() })
        page.addView(actionButton("清理预览缓存") { clearCache() })
        page.addView(label("版本与许可", 18f, true).apply { setPadding(0, 40, 0, 0) })
        page.addView(label("nq管理器 ${BuildConfig.VERSION_NAME}\n\n无 INTERNET 网络权限；文件、密钥和设置仅保留在本机。密钥由 AndroidKeyStore 保护，应用不提供私钥明文导出。\n\n本项目不采集使用数据，不包含广告、跟踪器、账号或付费功能。", 14f).apply { setPadding(0, 16, 0, 24); setLineSpacing(0f, 1.3f) })
        val scroll = ScrollView(this).apply { addView(page) }
        setToolContent("设置与权限", scroll, "本地优先 · 无网络权限")
        updatePermission()
    }

    private fun switch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit): SwitchMaterial = SwitchMaterial(this).apply {
        text = "$title\n$subtitle"
        textSize = 14f
        isChecked = checked
        setPadding(0, 16, 0, 16)
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    private fun updatePermission() {
        val granted = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        permissionStatus.text = if (granted) "✓ 已允许管理共享存储中的文件" else "尚未获得所有文件访问权限\n仍可使用应用私有目录；系统目录可能受到 Android 沙箱限制。"
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            permissionLauncher.launch(intent)
        } else legacyLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    private fun clearCache() {
        AlertDialog.Builder(this).setTitle("清理预览缓存？").setMessage("仅删除 ZIP 预览等临时文件，不影响你的文档、回收站或密钥。").setNegativeButton("取消", null).setPositiveButton("清理") { _, _ ->
            val size = cacheDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            val success = FileOperations.deleteRecursively(cacheDir)
            cacheDir.mkdirs()
            Toast.makeText(this, if (success) "已释放 ${formatSize(size)}" else "部分缓存清理失败", Toast.LENGTH_LONG).show()
        }.show()
    }
}
