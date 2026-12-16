package com.lensen.one.data

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

actual object ApkInstaller {
    actual suspend fun install(bytes: ByteArray, expectedSha256: String?) {
        val ctx = TokenStore.applicationContext
        val file = withContext(Dispatchers.IO) {
            val expected = expectedSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (expected != null) {
                val actualHash = sha256Hex(bytes)
                if (!constantTimeEquals(actualHash, expected)) {
                    throw ApiException(50000, "安装包完整性校验失败，请重新下载")
                }
            }
            val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
            val out = File(dir, "update.apk")
            out.writeBytes(bytes)
            if (!verifyPackageAndSignature(ctx, out)) {
                out.delete()
                throw ApiException(50000, "安装包包名或签名与当前应用不一致，已拦截安装")
            }
            out
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        ctx.startActivity(intent)
    }

    @Suppress("DEPRECATION")
    private fun verifyPackageAndSignature(ctx: android.content.Context, apkFile: File): Boolean {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
        if (archiveInfo.packageName != ctx.packageName) return false
        val installedInfo = runCatching { pm.getPackageInfo(ctx.packageName, flags) }.getOrNull() ?: return false
        val archiveCerts = certHashes(archiveInfo)
        val installedCerts = certHashes(installedInfo)
        return archiveCerts.isNotEmpty() && archiveCerts == installedCerts
    }

    @Suppress("DEPRECATION")
    private fun certHashes(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        return sigs.map { sha256Hex(it.toByteArray()) }.toSet()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }
}
