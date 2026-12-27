package com.dexplorer.filemanager.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.dexplorer.filemanager.BuildConfig
import com.dexplorer.filemanager.core.archiveExtensions
import com.dexplorer.filemanager.core.imageExtensions
import com.dexplorer.filemanager.core.textExtensions
import java.io.File

object FileOpener {
    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)

    fun mimeType(file: File): String {
        val extension = file.extension.lowercase()
        if (extension == "apk") return "application/vnd.android.package-archive"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: if (extension in textExtensions) "text/plain" else "*/*"
    }

    fun open(context: Context, file: File) {
        val extension = file.extension.lowercase()
        when {
            extension == "apk" -> context.startActivity(Intent(context, ApkDetailActivity::class.java).putExtra("path", file.absolutePath))
            extension in archiveExtensions -> context.startActivity(Intent(context, ZipBrowserActivity::class.java).putExtra("path", file.absolutePath))
            extension in textExtensions -> context.startActivity(Intent(context, EditorActivity::class.java).putExtra("path", file.absolutePath))
            extension in imageExtensions -> context.startActivity(Intent(context, ImageActivity::class.java).putExtra("path", file.absolutePath))
            else -> openWith(context, file)
        }
    }

    fun openWith(context: Context, file: File) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri(context, file), mimeType(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "打开 ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (error: Exception) {
            Toast.makeText(context, "无法打开此路径：${error.message ?: "没有可用应用或授权"}", Toast.LENGTH_LONG).show()
        }
    }

    fun install(context: Context, file: File) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(context, "请先允许 nq管理器安装未知应用，然后再次点按安装", Toast.LENGTH_LONG).show()
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri(context, file), "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (error: Exception) {
            Toast.makeText(context, "无法调用系统安装器：${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun share(context: Context, files: List<File>) {
        val documents = files.filter { it.isFile }
        if (documents.isEmpty()) {
            Toast.makeText(context, "文件夹暂不支持系统分享", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = if (documents.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType(documents.first())
                    putExtra(Intent.EXTRA_STREAM, uri(context, documents.first()))
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(documents.map { uri(context, it) }))
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, "分享 ${documents.size} 个文件"))
        } catch (error: Exception) {
            Toast.makeText(context, "分享失败：${error.message ?: "路径或授权不可用"}", Toast.LENGTH_LONG).show()
        }
    }
}
