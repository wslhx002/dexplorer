package com.dexplorer.filemanager.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dexplorer.filemanager.MainActivity
import com.dexplorer.filemanager.core.FileOperations
import com.dexplorer.filemanager.core.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class InstalledAppsActivity : ToolActivity() {
    private lateinit var adapter: SimpleListAdapter
    private var applications: List<ApplicationInfo> = emptyList()
    private var showSystem = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = verticalPage(0)
        val hint = label("点按应用查看操作 · 支持 base 与 split APK", 12f).apply { setPadding(48, 8, 48, 12) }
        val list = RecyclerView(this)
        adapter = SimpleListAdapter(::actions)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        page.addView(hint)
        page.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setToolContent("安装包提取", page, "无需 Root · 仅公开 APK 文件")
        loadApps()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add("搜索").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add("显示系统应用").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.title) {
            "搜索" -> search()
            "显示系统应用" -> { showSystem = true; item.title = "仅用户应用"; loadApps() }
            "仅用户应用" -> { showSystem = false; item.title = "显示系统应用"; loadApps() }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun loadApps() {
        lifecycleScope.launch {
            applications = withContext(Dispatchers.IO) {
                packageManager.getInstalledApplications(0).filter { showSystem || it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0 }
                    .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase() }
            }
            show(applications)
        }
    }

    private fun show(items: List<ApplicationInfo>) {
        adapter.submit(items.map { app ->
            val source = File(app.publicSourceDir)
            val version = runCatching { packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: ""
            SimpleRow(app.packageName, packageManager.getApplicationLabel(app).toString(), "${app.packageName} · $version", formatSize(source.length() + (app.splitPublicSourceDirs?.sumOf { File(it).length() } ?: 0)))
        })
        supportActionBar?.subtitle = "${items.size} 个应用"
    }

    private fun search() {
        val input = EditText(this).apply { hint = "应用名或包名"; setPadding(48, 24, 48, 8) }
        AlertDialog.Builder(this).setTitle("搜索已安装应用").setView(input).setNegativeButton("重置") { _, _ -> show(applications) }.setPositiveButton("搜索") { _, _ ->
            show(applications.filter { it.packageName.contains(input.text, true) || packageManager.getApplicationLabel(it).contains(input.text, true) })
        }.show()
    }

    private fun actions(row: SimpleRow) {
        val app = applications.firstOrNull { it.packageName == row.id } ?: return
        val label = packageManager.getApplicationLabel(app).toString()
        AlertDialog.Builder(this).setTitle(label).setItems(arrayOf("提取安装包", "启动应用", "系统应用详情", "请求卸载")) { _, which ->
            when (which) {
                0 -> extract(app)
                1 -> packageManager.getLaunchIntentForPackage(app.packageName)?.let(::startActivity) ?: Toast.makeText(this, "此应用没有启动入口", Toast.LENGTH_SHORT).show()
                2 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
                3 -> startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
            }
        }.show()
    }

    private fun extract(app: ApplicationInfo) {
        val dialog = AlertDialog.Builder(this).setMessage("正在复制 APK，不会修改已安装应用…").setCancelable(false).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val label = packageManager.getApplicationLabel(app).toString().replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val version = runCatching { packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "unknown"
                    val destinationRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DExplorer/Extracted")
                    destinationRoot.mkdirs()
                    val sources = listOf(app.publicSourceDir) + (app.splitPublicSourceDirs?.toList() ?: emptyList())
                    if (sources.size == 1) {
                        val target = FileOperations.uniqueFile(File(destinationRoot, "${label}_${version}.apk"))
                        copy(File(sources.first()), target)
                        target
                    } else {
                        val folder = FileOperations.uniqueFile(File(destinationRoot, "${label}_${version}_splits"))
                        if (!folder.mkdirs()) throw java.io.IOException("无法创建输出目录")
                        sources.forEachIndexed { index, source ->
                            val name = if (index == 0) "base.apk" else "split_${index}_${File(source).name}".replace(Regex("[\\\\/:*?\"<>|]"), "_")
                            copy(File(source), File(folder, name))
                        }
                        folder
                    }
                }
            }
            dialog.dismiss()
            result.onSuccess { output ->
                AlertDialog.Builder(this@InstalledAppsActivity).setTitle("提取完成").setMessage(output.absolutePath).setNegativeButton("完成", null).setPositiveButton("分享") { _, _ -> if (output.isFile) FileOpener.share(this@InstalledAppsActivity, listOf(output)) }.setNeutralButton("打开") { _, _ -> if (output.isFile) FileOpener.open(this@InstalledAppsActivity, output) else startActivity(Intent(this@InstalledAppsActivity, MainActivity::class.java)) }.show()
            }.onFailure { Toast.makeText(this@InstalledAppsActivity, "提取失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun copy(source: File, target: File) {
        FileInputStream(source).use { input -> FileOutputStream(target).use { output -> input.copyTo(output, 1024 * 1024) } }
    }
}
