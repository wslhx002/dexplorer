package com.dexplorer.filemanager.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.dexplorer.filemanager.apk.ApkTool
import com.dexplorer.filemanager.apk.KeyInfo
import com.dexplorer.filemanager.apk.KeyStoreManager
import com.dexplorer.filemanager.core.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SignerActivity : ToolActivity() {
    private lateinit var inputPath: EditText
    private lateinit var outputPath: EditText
    private lateinit var keyButton: com.google.android.material.button.MaterialButton
    private lateinit var v1: CheckBox
    private lateinit var v2: CheckBox
    private lateinit var v3: CheckBox
    private var keys: List<KeyInfo> = emptyList()
    private var selectedAlias: String? = null
    private var selectedInput: File? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = intent.getStringExtra("path")
        selectedInput = initial?.let(::File)
        val page = verticalPage()
        page.addView(label("APK 签名", 22f, true))
        page.addView(label("修改或重打包后的 APK 必须重新签名。保留原签名身份才能覆盖安装；不要删除你仍在使用的密钥。", 13f).apply { setPadding(0, 8, 0, 20) })
        inputPath = pathInput(page, "待签名 APK 绝对路径", initial ?: "")
        page.addView(actionButton("从系统文件选择器选择 APK") { picker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "*/*")) })
        outputPath = pathInput(page, "输出目录", File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DExplorer/Signed").absolutePath)
        keyButton = actionButton("选择签名密钥") { chooseKey() }
        page.addView(keyButton)
        page.addView(actionButton("生成新的本地密钥") { KeyVaultActivity.showGenerateDialog(this) { loadKeys() } })
        page.addView(label("签名方案", 16f, true).apply { setPadding(0, 20, 0, 4) })
        v1 = CheckBox(this).apply { text = "v1（JAR 签名，兼容旧版 Android）"; isChecked = true }
        v2 = CheckBox(this).apply { text = "v2（Android 7.0+）"; isChecked = true }
        v3 = CheckBox(this).apply { text = "v3（Android 9.0+）"; isChecked = true }
        page.addView(v1); page.addView(v2); page.addView(v3)
        page.addView(actionButton("开始本地签名") { sign() })
        page.addView(label("输出不会覆盖已有文件，将自动添加序号。v4 不生成旁路 .idsig 文件。签名过程不需要网络。", 12f).apply { setPadding(0, 16, 0, 24) })
        setToolContent("APK 签名工具", ScrollView(this).apply { addView(page) }, "apksig · AndroidKeyStore")
    }

    override fun onResume() { super.onResume(); loadKeys() }

    private fun pathInput(page: LinearLayout, hint: String, value: String): EditText = EditText(this).apply {
        this.hint = hint; setText(value); setSingleLine(); textSize = 13f; page.addView(this)
    }

    private fun loadKeys() {
        lifecycleScope.launch {
            keys = withContext(Dispatchers.IO) { runCatching { KeyStoreManager.listKeys() }.getOrDefault(emptyList()) }
            if (selectedAlias == null || keys.none { it.alias == selectedAlias }) selectedAlias = keys.firstOrNull()?.alias
            keyButton.text = selectedAlias?.let { "签名密钥：$it" } ?: "尚无密钥 · 点我选择或生成"
        }
    }

    private fun chooseKey() {
        if (keys.isEmpty()) { KeyVaultActivity.showGenerateDialog(this) { loadKeys() }; return }
        AlertDialog.Builder(this).setTitle("选择签名密钥").setItems(keys.map { "${it.alias}\n${it.subject}" }.toTypedArray()) { _, which ->
            selectedAlias = keys[which].alias; keyButton.text = "签名密钥：$selectedAlias"
        }.setNegativeButton("取消", null).show()
    }

    private fun importPicked(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val target = File(cacheDir, "selected_${System.currentTimeMillis()}.apk")
                    contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } } ?: throw java.io.FileNotFoundException("无法读取所选文件")
                    target
                }
            }
            result.onSuccess { selectedInput = it; inputPath.setText(it.absolutePath); Toast.makeText(this@SignerActivity, "APK 已复制到私有缓存，可开始签名", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(this@SignerActivity, "读取失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun sign() {
        val input = inputPath.text.toString().trim().let(::File)
        val alias = selectedAlias
        if (!input.isFile) { Toast.makeText(this, "请选择有效的 APK 文件", Toast.LENGTH_SHORT).show(); return }
        if (alias == null) { Toast.makeText(this, "请先生成或选择签名密钥", Toast.LENGTH_SHORT).show(); return }
        if (!v1.isChecked && !v2.isChecked && !v3.isChecked) { Toast.makeText(this, "至少选择一种签名方案", Toast.LENGTH_SHORT).show(); return }
        val outputDir = File(outputPath.text.toString().trim())
        val useV1 = v1.isChecked
        val useV2 = v2.isChecked
        val useV3 = v3.isChecked
        val progress = AlertDialog.Builder(this).setMessage("正在执行 APK v1/v2/v3 签名并验证…\n大型安装包可能需要一些时间。").setCancelable(false).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val signed = ApkTool.signApk(input, outputDir, alias, useV1, useV2, useV3)
                    signed to ApkTool.verifyApk(signed)
                }
            }
            progress.dismiss()
            result.onSuccess { (signed, verification) ->
                AlertDialog.Builder(this@SignerActivity).setTitle("签名完成 · ${formatSize(signed.length())}")
                    .setMessage("${signed.absolutePath}\n\n${verification.joinToString("\n")}")
                    .setNegativeButton("完成", null).setNeutralButton("分享") { _, _ -> FileOpener.share(this@SignerActivity, listOf(signed)) }
                    .setPositiveButton("安装") { _, _ -> FileOpener.install(this@SignerActivity, signed) }.show()
            }.onFailure { Toast.makeText(this@SignerActivity, "签名失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
}
