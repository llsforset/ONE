package com.lensen.one.server.controller

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.clientIp
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.FileSystemResource
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest

/**
 * 应用内版本更新：
 * - GET /api/app/latest?current=1  → {hasUpdate, versionName, versionCode, url, sha256}
 * - GET /api/app/download          → 直接返回 APK 文件流（客户端校验 SHA-256 与签名后触发安装）
 */
@RestController
@RequestMapping("/api/app")
class AppUpdateController(
    @Value("\${app.update-dir:./app-latest}") updateDir: String,
    private val objectMapper: ObjectMapper,
    private val rateLimiter: LoginRateLimiter,
) {
    private val log = LoggerFactory.getLogger(AppUpdateController::class.java)
    private val baseDir: Path = Paths.get(updateDir).toAbsolutePath().normalize()
    private val hashLock = Any()

    @Volatile
    private var cachedApkHash: Triple<Long, Long, String>? = null

    private val hex64 = Regex("^[0-9a-fA-F]{64}$")
    private val pkgPattern = Regex("^[a-zA-Z0-9_.]{1,128}$")

    @GetMapping("/latest")
    fun latest(@RequestParam(required = false, defaultValue = "0") current: Int): ApiResponse<Map<String, Any>> {
        val json = baseDir.resolve("update.json")
        if (!Files.isRegularFile(json)) {
            return ApiResponse.ok(mapOf("hasUpdate" to false))
        }
        val map = try {
            @Suppress("UNCHECKED_CAST")
            objectMapper.readValue(json.toFile(), Map::class.java) as Map<String, Any>
        } catch (e: Exception) {
            log.warn("读取 update.json 失败: {}", e.message)
            return ApiResponse.ok(mapOf("hasUpdate" to false))
        }
        val latestCode = (map["versionCode"] as? Number)?.toInt() ?: 0
        val hasUpdate = latestCode > current
        val sha256 = (map["sha256"] as? String)?.trim()?.takeIf { hex64.matches(it) }?.lowercase() ?: currentApkSha256()
        val packageName = (map["packageName"] as? String)?.trim()?.takeIf { pkgPattern.matches(it) }
        val signingSha256 = (map["signingSha256"] as? String)?.trim()?.takeIf { hex64.matches(it) }?.lowercase()
        val body = linkedMapOf<String, Any>(
            "hasUpdate" to hasUpdate,
            "versionName" to (map["versionName"] ?: ""),
            "versionCode" to latestCode,
            "url" to "/api/app/download",
        )
        if (!sha256.isNullOrBlank()) body["sha256"] = sha256
        if (!packageName.isNullOrBlank()) body["packageName"] = packageName
        if (!signingSha256.isNullOrBlank()) body["signingSha256"] = signingSha256
        return ApiResponse.ok(body)
    }

    @GetMapping("/download")
    fun download(request: HttpServletRequest): ResponseEntity<FileSystemResource> {
        rateLimiter.checkDownloadAllowed(clientIp(request))
        val apk = baseDir.resolve("app.apk")
        if (!Files.isRegularFile(apk, LinkOption.NOFOLLOW_LINKS)) {
            return ResponseEntity.notFound().build()
        }
        val sha256 = currentApkSha256()
        val mtime = runCatching { Files.getLastModifiedTime(apk).toMillis() }.getOrNull()
        val builder = ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/vnd.android.package-archive"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ONE.apk\"")
            .header("X-Content-Type-Options", "nosniff")
            .cacheControl(CacheControl.noCache())
        if (sha256 != null) builder.eTag(sha256)
        if (mtime != null) builder.lastModified(mtime)
        return builder.body(FileSystemResource(apk))
    }

    private fun currentApkSha256(): String? {
        val apk = baseDir.resolve("app.apk")
        if (!Files.isRegularFile(apk, LinkOption.NOFOLLOW_LINKS)) return null
        val size = Files.size(apk)
        val mtime = Files.getLastModifiedTime(apk).toMillis()
        cachedApkHash?.let { (cSize, cMtime, hash) ->
            if (cSize == size && cMtime == mtime) return hash
        }
        return synchronized(hashLock) {
            cachedApkHash?.let { (cSize, cMtime, hash) ->
                if (cSize == size && cMtime == mtime) return@synchronized hash
            }
            runCatching {
                val md = MessageDigest.getInstance("SHA-256")
                Files.newInputStream(apk).use { input ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) md.update(buf, 0, n)
                    }
                }
                val hex = md.digest().joinToString("") { "%02x".format(it) }
                cachedApkHash = Triple(size, mtime, hex)
                hex
            }.getOrNull()
        }
    }
}
