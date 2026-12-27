package com.dexplorer.filemanager.apk

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.security.interfaces.RSAKey
import java.util.Base64
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import javax.security.auth.x500.X500Principal

data class KeyInfo(
    val alias: String,
    val subject: String,
    val issuer: String,
    val serialNumber: String,
    val notBefore: Long,
    val notAfter: Long,
    val algorithm: String,
    val keySize: Int,
)

object KeyStoreManager {
    private const val provider = "AndroidKeyStore"

    fun listKeys(): List<KeyInfo> {
        val keyStore = loadKeyStore()
        return Collections.list(keyStore.aliases()).mapNotNull { alias ->
            val certificate = keyStore.getCertificate(alias) as? X509Certificate
                ?: return@mapNotNull null
            KeyInfo(
                alias = alias,
                subject = certificate.subjectX500Principal.name,
                issuer = certificate.issuerX500Principal.name,
                serialNumber = certificate.serialNumber.toString(16).uppercase(Locale.US),
                notBefore = certificate.notBefore.time,
                notAfter = certificate.notAfter.time,
                algorithm = certificate.publicKey.algorithm,
                keySize = (certificate.publicKey as? RSAKey)?.modulus?.bitLength() ?: 0,
            )
        }.sortedBy { it.alias }
    }

    fun generateKey(
        alias: String,
        commonName: String,
        years: Int,
        keySize: Int = 3072,
    ) {
        validateAlias(alias)
        require(commonName.isNotBlank()) { "证书通用名称不能为空" }
        require(commonName.none { it.isISOControl() }) { "证书通用名称不能包含控制字符" }
        require(years in 1..100) { "证书有效期应为 1 至 100 年" }
        require(keySize in 2048..8192 && keySize % 64 == 0) {
            "RSA 密钥长度应为 2048 至 8192 位，且为 64 的倍数"
        }
        val keyStore = loadKeyStore()
        require(!keyStore.containsAlias(alias)) { "密钥别名已存在：$alias" }

        val notBefore = Date()
        val notAfter = Calendar.getInstance().apply {
            time = notBefore
            add(Calendar.YEAR, years)
        }.time
        val subject = X500Principal(
            "CN=\"${commonName.trim().replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        val serialNumber = BigInteger(159, SecureRandom()).add(BigInteger.ONE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
        )
            .setAlgorithmParameterSpec(
                java.security.spec.RSAKeyGenParameterSpec(
                    keySize,
                    java.security.spec.RSAKeyGenParameterSpec.F4,
                ),
            )
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .setCertificateSubject(subject)
            .setCertificateSerialNumber(serialNumber)
            .setCertificateNotBefore(notBefore)
            .setCertificateNotAfter(notAfter)
            .build()
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, provider)
        generator.initialize(spec)
        generator.generateKeyPair()
    }

    fun deleteKey(alias: String) {
        validateAlias(alias)
        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    fun certificate(alias: String): X509Certificate? {
        validateAlias(alias)
        return loadKeyStore().getCertificate(alias) as? X509Certificate
    }

    fun privateKey(alias: String): PrivateKey? {
        validateAlias(alias)
        return loadKeyStore().getKey(alias, null) as? PrivateKey
    }

    fun exportCertificate(alias: String, destinationDir: File): File {
        val certificate = certificate(alias)
            ?: throw IllegalArgumentException("找不到签名证书：$alias")
        ensureDirectory(destinationDir)
        val output = uniqueFile(destinationDir, "${alias}_certificate.pem")
        val encoded = Base64.getEncoder().encodeToString(certificate.encoded)
        val pem = buildString {
            appendLine("-----BEGIN CERTIFICATE-----")
            encoded.chunked(64).forEach { appendLine(it) }
            appendLine("-----END CERTIFICATE-----")
        }
        var completed = false
        try {
            output.writeText(pem, Charsets.UTF_8)
            completed = true
            return output
        } finally {
            if (!completed) output.delete()
        }
    }

    fun isValidNow(alias: String): Boolean {
        val certificate = certificate(alias) ?: return false
        return try {
            certificate.checkValidity(Date())
            true
        } catch (_: CertificateExpiredException) {
            false
        } catch (_: CertificateNotYetValidException) {
            false
        }
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(provider).apply { load(null) }

    private fun validateAlias(alias: String) {
        require(alias.isNotBlank()) { "密钥别名不能为空" }
        require(alias.length <= 64) { "密钥别名不能超过 64 个字符" }
        require(alias.none { it == '/' || it == '\\' || it.isISOControl() }) {
            "密钥别名不能包含路径分隔符或控制字符"
        }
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

    private fun ensureDirectory(directory: File) {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IllegalStateException("无法创建目录：${directory.path}")
        }
    }
}
