package com.lensen.one.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

actual object ApkInstaller {
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    actual fun installModeFor(targetPackage: String?, targetSigningSha256: String?): InstallMode {
        val ctx = TokenStore.applicationContext
        val pkg = targetPackage?.trim()?.takeIf { it.isNotEmpty() }
        if (pkg != null && pkg != ctx.packageName) return InstallMode.NEW_PACKAGE
        val targetSig = targetSigningSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return InstallMode.OVERWRITE
        val installed = installedPackageInfo(ctx) ?: return InstallMode.OVERWRITE
        val currentCerts = certHashes(installed)
        if (currentCerts.isNotEmpty() && targetSig !in currentCerts) return InstallMode.NEW_SIGNATURE
        return InstallMode.OVERWRITE
    }

    actual fun openInBrowser(url: String) {
        val cleanUrl = url.trim()
        if (REQUIRE_HTTPS && !cleanUrl.startsWith("https://")) {
            throw ApiException(40000, "安全更新仅支持 HTTPS")
        }
        val ctx = TokenStore.applicationContext
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            throw ApiException(50000, "未找到可用的浏览器，请手动访问下载地址")
        }
    }

    /** 流式下载 APK 到缓存目录（不把整包读入 JVM 堆），同步校验 SHA-256、包名、签名与版本号防回滚，并实时回调进度 */
    actual suspend fun downloadAndInstall(
        url: String,
        expectedSha256: String?,
        expectedPackageName: String?,
        expectedSigningSha256: String?,
        onProgress: (UpdateProgress) -> Unit,
    ) {
        val cleanUrl = url.trim()
        if (REQUIRE_HTTPS && !cleanUrl.startsWith("https://")) {
            throw ApiException(40000, "安全更新仅支持 HTTPS")
        }
        val expected = expectedSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (REQUIRE_HTTPS && expected == null) {
            throw ApiException(50000, "缺少安装包校验信息，已拒绝安装")
        }
        fun emit(state: UpdateProgress) {
            if (Looper.myLooper() == Looper.getMainLooper()) onProgress(state)
            else main.post { onProgress(state) }
        }
        emit(UpdateProgress.Connecting)

        val ctx = TokenStore.applicationContext
        val file = withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
            val part = File(dir, "update.apk.part")
            val out = File(dir, "update.apk")
            part.delete()
            val req = Request.Builder().url(cleanUrl).build()
            val call = http.newCall(req)
            val actualHash = try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw ApiException(resp.code, "下载安装包失败（HTTP ${resp.code}）")
                    val body = resp.body ?: throw ApiException(50000, "安装包响应为空")
                    val total = body.contentLength()
                    val md = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(8 * 1024)
                    var read = 0L
                    var lastEmitAt = 0L
                    emit(UpdateProgress.Downloading(0L, total))
                    body.byteStream().use { input ->
                        FileOutputStream(part).use { fos ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) {
                                    md.update(buf, 0, n)
                                    fos.write(buf, 0, n)
                                    read += n
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastEmitAt >= 80L) {
                                        lastEmitAt = now
                                        emit(UpdateProgress.Downloading(read, total))
                                    }
                                }
                            }
                            fos.flush()
                        }
                    }
                    emit(UpdateProgress.Downloading(read, if (total > 0L) total else read))
                    md.digest().joinToString("") { "%02x".format(it) }
                }
            } catch (e: CancellationException) {
                call.cancel()
                part.delete()
                throw e
            } catch (e: ApiException) {
                part.delete()
                throw e
            } catch (_: Exception) {
                part.delete()
                throw ApiException(50000, "下载安装包失败，请检查网络")
            }

            emit(UpdateProgress.Verifying)
            if (expected != null && !constantTimeEquals(actualHash, expected)) {
                part.delete()
                throw ApiException(50000, "安装包完整性校验失败，请重新下载")
            }
            if (!verifyPackageAndSignature(ctx, part, expectedPackageName, expectedSigningSha256)) {
                part.delete()
                throw ApiException(50000, "安装包包名、签名或版本号校验未通过，已拦截安装")
            }
            out.delete()
            if (!part.renameTo(out)) {
                part.copyTo(out, overwrite = true)
                part.delete()
            }
            out
        }
        emit(UpdateProgress.Launching)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            throw ApiException(50000, "无法打开系统安装程序")
        }
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    private fun installedPackageInfo(ctx: Context): PackageInfo? =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, signingFlags()) }.getOrNull()

    private fun verifyPackageAndSignature(
        ctx: Context,
        apkFile: File,
        expectedPackageName: String?,
        expectedSigningSha256: String?,
    ): Boolean {
        val archiveInfo = ctx.packageManager.getPackageArchiveInfo(apkFile.absolutePath, signingFlags()) ?: return false
        val archiveCerts = certHashes(archiveInfo)
        if (archiveCerts.isEmpty()) return false

        val cleanExpectedSig = expectedSigningSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (cleanExpectedSig != null && cleanExpectedSig !in archiveCerts) {
            return false
        }

        val cleanExpectedPkg = expectedPackageName?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanExpectedPkg != null && cleanExpectedPkg != ctx.packageName) {
            // 新包名迁移：允许安装新应用，但仍强校验包名与服务端签名指纹/SHA-256 一致
            return archiveInfo.packageName == cleanExpectedPkg
        }

        if (archiveInfo.packageName != ctx.packageName) return false
        val installedInfo = installedPackageInfo(ctx) ?: return false
        // 防降级：不允许安装低于当前已装版本的 APK
        if (PackageInfoCompat.getLongVersionCode(archiveInfo) < PackageInfoCompat.getLongVersionCode(installedInfo)) {
            return false
        }
        val installedCerts = certHashes(installedInfo)
        return archiveCerts == installedCerts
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
