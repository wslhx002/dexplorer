package com.dexplorer.filemanager.apk

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ApkSummary(
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val size: Long,
    val sha256: String,
    val permissions: List<String>,
    val activities: List<String>,
    val nativeAbis: List<String>,
    val dexCount: Int,
    val signatures: List<String>,
)

object ApkTool {
    private val dexEntryName = Regex("^classes\\d*\\.dex$")
    private val signatureEntryName = Regex(
        "^META-INF/(?:MANIFEST\\.MF|[^/]+\\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)$",
        RegexOption.IGNORE_CASE,
    )

    fun inspect(context: Context, apk: File): ApkSummary {
        requireReadableFile(apk, "APK")
        val packageManager = context.packageManager
        val signatureFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_ACTIVITIES or signatureFlags
        val info = packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IllegalArgumentException("无法解析 APK：${apk.name}")
        val applicationInfo = info.applicationInfo?.apply {
            sourceDir = apk.absolutePath
            publicSourceDir = apk.absolutePath
        }
        val packageName = info.packageName.orEmpty()
        val label = runCatching {
            applicationInfo?.loadLabel(packageManager)?.toString()
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: packageName.takeIf { it.isNotBlank() }
            ?: apk.nameWithoutExtension

        @Suppress("DEPRECATION")
        val legacyVersionCode = info.versionCode.toLong()
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            legacyVersionCode
        }

        val nativeAbis = mutableSetOf<String>()
        var dexCount = 0
        ZipFile(apk).use { archive ->
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name
                if (dexEntryName.matches(name)) dexCount++
                val parts = name.split('/')
                if (parts.size >= 3 && parts[0] == "lib" &&
                    parts[1].isNotBlank() && parts.last().endsWith(".so", ignoreCase = true)
                ) {
                    nativeAbis += parts[1]
                }
            }
        }

        return ApkSummary(
            label = label,
            packageName = packageName,
            versionName = info.versionName.orEmpty(),
            versionCode = versionCode,
            minSdk = applicationInfo?.minSdkVersion ?: 0,
            targetSdk = applicationInfo?.targetSdkVersion ?: 0,
            size = apk.length(),
            sha256 = sha256(apk),
            permissions = info.requestedPermissions?.toList().orEmpty(),
            activities = info.activities?.map { it.name }.orEmpty(),
            nativeAbis = nativeAbis.sorted(),
            dexCount = dexCount,
            signatures = signatureFingerprints(info),
        )
    }

    fun extractApk(apk: File, destinationDir: File): File {
        requireReadableFile(apk, "APK")
        ensureDirectory(destinationDir)
        val destination = uniqueFile(destinationDir, apk.name)
        var completed = false
        try {
            copyFile(apk, destination)
            completed = true
            return destination
        } finally {
            if (!completed) destination.delete()
        }
    }

    fun unpackApk(apk: File, destinationDir: File): File {
        requireReadableFile(apk, "APK")
        ensureDirectory(destinationDir)
        val outputRoot = createUniqueDirectory(
            destinationDir,
            "${apk.nameWithoutExtension}_unpacked",
        )
        var completed = false
        try {
            ZipFile(apk).use { archive ->
                val entries = archive.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val output = safeEntryFile(outputRoot, entry.name)
                    if (entry.isDirectory) {
                        ensureDirectory(output)
                        continue
                    }
                    output.parentFile?.let { ensureDirectory(it) }
                    archive.getInputStream(entry).use { input ->
                        BufferedOutputStream(FileOutputStream(output)).use { outputStream ->
                            input.copyTo(outputStream)
                        }
                    }
                }
            }
            completed = true
            return outputRoot
        } finally {
            if (!completed) outputRoot.deleteRecursively()
        }
    }

    fun packDirectory(sourceDir: File, outputDir: File, suggestedName: String): File {
        require(sourceDir.isDirectory) { "源目录不存在：${sourceDir.path}" }
        ensureDirectory(outputDir)
        val requestedName = suggestedName.trim()
        require(requestedName.isNotEmpty() && requestedName != "." && requestedName != "..") {
            "输出文件名不能为空"
        }
        require(!requestedName.contains('/') && !requestedName.contains('\\')) {
            "输出文件名不能包含路径"
        }
        val fileName = if (requestedName.endsWith(".apk", true) ||
            requestedName.endsWith(".zip", true)
        ) {
            requestedName
        } else {
            "$requestedName.apk"
        }
        val output = uniqueFile(outputDir, fileName)
        val sourceFiles = sourceDir.walkTopDown().filter { it != sourceDir }.toList()
        var completed = false
        try {
            val counter = CountingOutputStream(BufferedOutputStream(FileOutputStream(output)))
            ZipOutputStream(counter).use { zip ->
                for (file in sourceFiles) {
                    val relativeName = file.relativeTo(sourceDir).invariantSeparatorsPath
                    if (signatureEntryName.matches(relativeName)) continue
                    if (file.isDirectory) {
                        val entry = ZipEntry("$relativeName/").apply { time = file.lastModified() }
                        zip.putNextEntry(entry)
                        zip.closeEntry()
                    } else if (file.isFile) {
                        val alignment = when {
                            relativeName == "resources.arsc" -> 4
                            relativeName.startsWith("lib/") && relativeName.endsWith(".so", true) -> 4096
                            else -> 0
                        }
                        val entry = ZipEntry(relativeName).apply { time = file.lastModified().coerceAtLeast(315532800000L) }
                        if (alignment > 0) {
                            val checksum = crc32(file)
                            entry.method = ZipEntry.STORED
                            entry.size = file.length()
                            entry.compressedSize = file.length()
                            entry.crc = checksum
                            entry.extra = alignmentPadding(counter.count, relativeName, alignment)
                        }
                        zip.putNextEntry(entry)
                        BufferedInputStream(FileInputStream(file)).use { input ->
                            input.copyTo(zip)
                        }
                        zip.closeEntry()
                    }
                }
            }
            completed = true
            return output
        } finally {
            if (!completed) output.delete()
        }
    }

    fun verifyApk(apk: File): List<String> {
        requireReadableFile(apk, "APK")
        val result = ApkVerifier.Builder(apk).build().verify()
        val messages = mutableListOf<String>()
        messages += if (result.isVerified) "APK 签名验证通过" else "APK 签名验证失败"
        messages += "V1 签名方案：${if (result.isVerifiedUsingV1Scheme) "通过" else "未通过"}"
        messages += "V2 签名方案：${if (result.isVerifiedUsingV2Scheme) "通过" else "未通过"}"
        messages += "V3 签名方案：${if (result.isVerifiedUsingV3Scheme) "通过" else "未通过"}"
        result.signerCertificates.forEachIndexed { index, certificate ->
            val fingerprint = sha256Hex(certificate.encoded)
            messages += "签名证书 ${index + 1}：$fingerprint（${certificate.subjectX500Principal.name}）"
        }
        result.allErrors.forEach { messages += "错误：$it" }
        result.warnings.forEach { messages += "警告：$it" }
        return messages
    }

    fun signApk(
        input: File,
        outputDir: File,
        alias: String,
        v1: Boolean,
        v2: Boolean,
        v3: Boolean,
    ): File {
        requireReadableFile(input, "APK")
        require(v1 || v2 || v3) { "至少需要启用一种签名方案" }
        ensureDirectory(outputDir)
        val privateKey = KeyStoreManager.privateKey(alias)
            ?: throw IllegalArgumentException("找不到签名私钥：$alias")
        val certificate = KeyStoreManager.certificate(alias)
            ?: throw IllegalArgumentException("找不到签名证书：$alias")
        val output = uniqueFile(outputDir, "${input.nameWithoutExtension}_signed.apk")
        val unsignedCopy = File.createTempFile(".unsigned-", ".apk", outputDir)
        var completed = false
        try {
            copyFile(input, unsignedCopy)
            val signerConfig = ApkSigner.SignerConfig.Builder(
                alias,
                privateKey,
                listOf(certificate),
            ).build()
            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedCopy)
                .setOutputApk(output)
                .setV1SigningEnabled(v1)
                .setV2SigningEnabled(v2)
                .setV3SigningEnabled(v3)
                .setV4SigningEnabled(false)
                .setOtherSignersSignaturesPreserved(false)
                .build()
                .sign()
            completed = true
            return output
        } finally {
            unsignedCopy.delete()
            if (!completed) output.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun signatureFingerprints(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners.orEmpty()
        } else {
            info.signatures.orEmpty()
        }
        return signatures.map { signature ->
            "SHA-256:${sha256Hex(signature.toByteArray())}"
        }.distinct()
    }

    private fun crc32(file: File): Long {
        val checksum = CRC32()
        BufferedInputStream(FileInputStream(file)).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                checksum.update(buffer, 0, count)
            }
        }
        return checksum.value
    }

    private fun alignmentPadding(offset: Long, name: String, alignment: Int): ByteArray? {
        val headerSize = 30L + name.toByteArray(Charsets.UTF_8).size
        var padding = ((alignment - (offset + headerSize) % alignment) % alignment).toInt()
        if (padding == 0) return null
        if (padding < 4) padding += alignment
        return ByteArray(padding).apply {
            this[0] = 0x42
            this[1] = 0x42
            val payload = padding - 4
            this[2] = (payload and 0xff).toByte()
            this[3] = ((payload ushr 8) and 0xff).toByte()
        }
    }

    private class CountingOutputStream(output: OutputStream) : FilterOutputStream(output) {
        var count = 0L
            private set

        override fun write(value: Int) {
            out.write(value)
            count++
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            out.write(buffer, offset, length)
            count += length
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file)).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }

    private fun copyFile(source: File, destination: File) {
        BufferedInputStream(FileInputStream(source)).use { input ->
            BufferedOutputStream(FileOutputStream(destination)).use { output ->
                input.copyTo(output)
            }
        }
    }

    private fun safeEntryFile(root: File, entryName: String): File {
        require(entryName.isNotBlank() && !entryName.contains('\u0000')) { "ZIP 条目路径无效" }
        val canonicalRoot = root.canonicalFile
        val output = File(canonicalRoot, entryName).canonicalFile
        require(output != canonicalRoot && output.toPath().startsWith(canonicalRoot.toPath())) {
            "ZIP 条目路径越界：$entryName"
        }
        return output
    }

    private fun uniqueFile(directory: File, fileName: String): File {
        var candidate = File(directory, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.').takeIf { it > 0 } ?: fileName.length
        val baseName = fileName.substring(0, dot)
        val extension = fileName.substring(dot)
        var index = 1
        do {
            candidate = File(directory, "${baseName}_$index$extension")
            index++
        } while (candidate.exists())
        return candidate
    }

    private fun createUniqueDirectory(parent: File, baseName: String): File {
        var candidate = File(parent, baseName)
        var index = 1
        while (!candidate.mkdir()) {
            if (!candidate.exists()) throw IllegalStateException("无法创建目录：${candidate.path}")
            candidate = File(parent, "${baseName}_$index")
            index++
        }
        return candidate
    }

    private fun ensureDirectory(directory: File) {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IllegalStateException("无法创建目录：${directory.path}")
        }
    }

    private fun requireReadableFile(file: File, type: String) {
        require(file.isFile && file.canRead()) { "$type 文件不存在或不可读：${file.path}" }
    }
}
