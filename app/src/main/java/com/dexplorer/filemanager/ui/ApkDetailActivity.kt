package com.dexplorer.filemanager.ui

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.text.method.ScrollingMovementMethod
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.dexplorer.filemanager.apk.ApkSummary
import com.dexplorer.filemanager.apk.ApkTool
import com.dexplorer.filemanager.core.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ApkDetailActivity : ToolActivity() {
    private lateinit var apk: File
    private lateinit var page: LinearLayout
    private var summary: ApkSummary? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        apk = File(intent.getStringExtra("path") ?: run { finish(); return })
        page = verticalPage()
        page.addView(label(apk.name, 22f, true))
        page.addView(label("${formatSize(apk.length())}\n${apk.absolutePath}", 12f).apply { setPadding(0, 8, 0, 16) })
        page.addView(actionButton("浏览 APK 内部文件") {
            startActivity(Intent(this, ZipBrowserActivity::class.java).putExtra("path", apk.absolutePath))
        })
        page.addView(actionButton("解包到同级目录") {
            runTask("正在解包 APK 资源…", { ApkTool.unpackApk(apk, apk.parentFile) }, "解包完成")
        })
        page.addView(actionButton("将修改后的目录重打包") { packDialog() })
        page.addView(actionButton("签名此 APK") {
            startActivity(Intent(this, SignerActivity::class.java).putExtra("path", apk.absolutePath))
        })
        page.addView(actionButton("校验 APK 签名") { verify() })
        page.addView(actionButton("备份安装包到下载目录") {
            val destination = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DExplorer/Backups")
            runTask("正在备份 APK…", { ApkTool.extractApk(apk, destination) }, "备份完成")
        })
        page.addView(actionButton("调用系统安装器") { FileOpener.install(this, apk) })
        page.addView(label("资源级编辑说明", 17f, true).apply { setPadding(0, 28, 0, 4) })
        page.addView(label("解包会保留 AndroidManifest.xml、resources.arsc、DEX 等原始二进制内容；可直接修改 assets、文本资源和图片。重打包会移除旧 META-INF 签名，之后必须重新签名。\n\n本工具不宣称完整 Apktool / Smali 反编译，也不会把二进制 XML 伪装成可编辑源码。", 13f).apply { setLineSpacing(0f, 1.25f) })
        page.addView(label("正在解析 APK…", 13f).apply { tag = "summary"; setPadding(0, 32, 0, 24); setTextIsSelectable(true) })
        setToolContent("APK 工具箱", ScrollView(this).apply { addView(page) }, "解包 · 重打包 · 签名 · 校验")
        inspect()
    }

    private fun inspect() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ApkTool.inspect(this@ApkDetailActivity, apk) } }
            val view = page.findViewWithTag<TextView>("summary") ?: return@launch
            result.onSuccess { info ->
                summary = info
                view.text = buildString {
                    appendLine("应用：${info.label}")
                    appendLine("包名：${info.packageName.ifEmpty { "未知" }}")
                    appendLine("版本：${info.versionName.ifEmpty { "未知" }} (${info.versionCode})")
                    appendLine("SDK：最低 ${info.minSdk} · 目标 ${info.targetSdk}")
                    appendLine("DEX：${info.dexCount} 个")
                    appendLine("原生 ABI：${info.nativeAbis.joinToString().ifEmpty { "无" }}")
                    appendLine("\nSHA-256：\n${info.sha256}")
                    appendLine("\n签名证书：\n${info.signatures.joinToString("\n").ifEmpty { "未读取到（未签名或系统未解析）" }}")
                    appendLine("\n申请权限（${info.permissions.size}）：")
                    appendLine(info.permissions.joinToString("\n").ifEmpty { "无" })
                    appendLine("\nActivity（${info.activities.size}）：")
                    append(info.activities.take(100).joinToString("\n").ifEmpty { "无或不可读取" })
                }
            }.onFailure { view.text = "APK 解析失败：${it.message}\n\n仍可尝试浏览 ZIP 条目或校验签名。" }
        }
    }

    private fun packDialog() {
        val default = File(apk.parentFile, "${apk.nameWithoutExtension}_unpacked")
        val input = EditText(this).apply { setText(default.absolutePath); hint = "待打包目录绝对路径"; setPadding(48, 24, 48, 8) }
        AlertDialog.Builder(this).setTitle("重打包目录").setMessage("目录内容将按 ZIP/APK 结构打包，旧签名条目会被移除。输出为未签名 APK。").setView(input)
            .setNegativeButton("取消", null).setPositiveButton("开始打包") { _, _ ->
                val source = File(input.text.toString().trim())
                runTask("正在重打包目录…", { ApkTool.packDirectory(source, apk.parentFile, "${apk.nameWithoutExtension}_unsigned.apk") }, "重打包完成（未签名）", offerSign = true)
            }.show()
    }

    private fun verify() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ApkTool.verifyApk(apk) } }
            AlertDialog.Builder(this@ApkDetailActivity).setTitle("签名校验结果")
                .setMessage(result.fold({ it.joinToString("\n") }, { "校验失败：${it.message}" }))
                .setPositiveButton("完成", null).show()
        }
    }

    private fun runTask(message: String, task: () -> File, success: String, offerSign: Boolean = false) {
        val progress = AlertDialog.Builder(this).setMessage(message).setCancelable(false).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { task() } }
            progress.dismiss()
            result.onSuccess { output ->
                val builder = AlertDialog.Builder(this@ApkDetailActivity).setTitle(success).setMessage(output.absolutePath).setNegativeButton("完成", null)
                if (offerSign && output.isFile) builder.setPositiveButton("立即签名") { _, _ -> startActivity(Intent(this@ApkDetailActivity, SignerActivity::class.java).putExtra("path", output.absolutePath)) }
                else if (output.isFile) builder.setPositiveButton("打开") { _, _ -> FileOpener.open(this@ApkDetailActivity, output) }
                builder.show()
            }.onFailure { Toast.makeText(this@ApkDetailActivity, "${message.removeSuffix("…")}失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
}
