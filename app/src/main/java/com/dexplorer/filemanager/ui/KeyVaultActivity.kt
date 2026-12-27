package com.dexplorer.filemanager.ui

import android.app.Activity
import android.os.Bundle
import android.os.Environment
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dexplorer.filemanager.apk.KeyInfo
import com.dexplorer.filemanager.apk.KeyStoreManager
import com.dexplorer.filemanager.core.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class KeyVaultActivity : ToolActivity() {
    private lateinit var adapter: SimpleListAdapter
    private var keys: List<KeyInfo> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = verticalPage(0)
        val notice = label("RSA 私钥由 AndroidKeyStore 保护 · 不可明文导出\n证书可导出为 PEM，用于比对 APK 签名身份。", 12f).apply { setPadding(48, 8, 48, 12) }
        adapter = SimpleListAdapter(::details)
        val list = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@KeyVaultActivity); adapter = this@KeyVaultActivity.adapter }
        page.addView(notice)
        page.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setToolContent("本地密钥库", page)
    }

    override fun onResume() { super.onResume(); loadKeys() }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add("生成 RSA 密钥").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.title == "生成 RSA 密钥") showGenerateDialog(this) { loadKeys() } else return super.onOptionsItemSelected(item)
        return true
    }

    private fun loadKeys() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { KeyStoreManager.listKeys() } }
            result.onSuccess { items ->
                keys = items
                adapter.submit(items.map { key -> SimpleRow(key.alias, key.alias, "${key.subject}\n${key.algorithm} ${key.keySize} 位 · 有效至 ${formatTime(key.notAfter)}", if (KeyStoreManager.isValidNow(key.alias)) "有效" else "已失效") })
                supportActionBar?.subtitle = "${items.size} 把本地密钥"
            }.onFailure { Toast.makeText(this@KeyVaultActivity, "读取密钥库失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun details(row: SimpleRow) {
        val key = keys.firstOrNull { it.alias == row.id } ?: return
        val certificate = KeyStoreManager.certificate(key.alias)
        val fingerprint = certificate?.let { MessageDigest.getInstance("SHA-256").digest(it.encoded).joinToString(":") { byte -> "%02X".format(byte) } } ?: "不可用"
        AlertDialog.Builder(this).setTitle(key.alias)
            .setMessage("主体：${key.subject}\n签发者：${key.issuer}\n序列号：${key.serialNumber}\n算法：${key.algorithm} ${key.keySize} 位\n生效：${formatTime(key.notBefore)}\n失效：${formatTime(key.notAfter)}\n\n证书 SHA-256：\n$fingerprint")
            .setNegativeButton("关闭", null)
            .setNeutralButton("删除") { _, _ -> confirmDelete(key) }
            .setPositiveButton("导出证书") { _, _ -> export(key) }.show()
    }

    private fun export(key: KeyInfo) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { KeyStoreManager.exportCertificate(key.alias, File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DExplorer/Certificates")) } }
            Toast.makeText(this@KeyVaultActivity, result.fold({ "证书已导出到 ${it.absolutePath}" }, { "导出失败：${it.message}" }), Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDelete(key: KeyInfo) {
        AlertDialog.Builder(this).setTitle("永久删除 ${key.alias}？").setMessage("私钥删除后无法恢复。以后不能再生成相同签名的 APK，使用此密钥签名的应用也将无法以相同身份覆盖升级。")
            .setNegativeButton("取消", null).setPositiveButton("永久删除") { _, _ ->
                KeyStoreManager.deleteKey(key.alias); loadKeys(); Toast.makeText(this, "密钥已删除", Toast.LENGTH_SHORT).show()
            }.show()
    }

    companion object {
        fun showGenerateDialog(activity: Activity, onDone: () -> Unit) {
            val page = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 8) }
            fun input(label: String, value: String, number: Boolean = false): EditText = EditText(activity).apply {
                hint = label; setText(value); setSingleLine(); if (number) inputType = android.text.InputType.TYPE_CLASS_NUMBER; page.addView(this)
            }
            val alias = input("密钥别名（不可重复）", "dexplorer_release_1")
            val name = input("证书通用名称 CN", "DExplorer Local")
            val years = input("有效年数（1–100）", "25", true)
            val bits = input("RSA 位数（2048–8192）", "3072", true)
            AlertDialog.Builder(activity).setTitle("生成本地签名密钥").setView(ScrollView(activity).apply { addView(page) }).setNegativeButton("取消", null).setPositiveButton("生成") { _, _ ->
                val progress = AlertDialog.Builder(activity).setMessage("正在由 AndroidKeyStore 生成 RSA 密钥…").setCancelable(false).show()
                (activity as? ToolActivity)?.lifecycleScope?.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { KeyStoreManager.generateKey(alias.text.toString().trim(), name.text.toString().trim(), years.text.toString().toIntOrNull() ?: 0, bits.text.toString().toIntOrNull() ?: 0) } }
                    progress.dismiss()
                    Toast.makeText(activity, result.fold({ "密钥已生成并安全保存" }, { "生成失败：${it.message}" }), Toast.LENGTH_LONG).show()
                    if (result.isSuccess) onDone()
                } ?: run { progress.dismiss(); Toast.makeText(activity, "请从密钥库页面生成", Toast.LENGTH_SHORT).show() }
            }.show()
        }
    }
}
