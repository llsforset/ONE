package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.FileSystemResource
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 应用内版本更新：
 * - GET /api/app/latest?current=1  → {hasUpdate, versionName, versionCode, url}
 * - GET /api/app/download          → 直接返回 APK 文件流（客户端下载后触发系统安装）
 * 版本信息与 APK 放在 app-latest 目录（update.json + apk 文件），由发布流程更新。
 */
@RestController
@RequestMapping("/api/app")
class AppUpdateController(@Value("\${app.update-dir:./app-latest}") updateDir: String) {

    private val baseDir: Path = Paths.get(updateDir).toAbsolutePath().normalize()

    @GetMapping("/latest")
    fun latest(@RequestParam(required = false, defaultValue = "0") current: Int): ApiResponse<Map<String, Any>> {
        val json = baseDir.resolve("update.json")
        if (!Files.exists(json)) {
            return ApiResponse.ok(mapOf("hasUpdate" to false))
        }
        val map = com.fasterxml.jackson.databind.ObjectMapper().readValue(
            json.toFile(),
            Map::class.java,
        ) as Map<String, Any>
        val latestCode = (map["versionCode"] as? Number)?.toInt() ?: 0
        val hasUpdate = latestCode > current
        return ApiResponse.ok(
            mapOf(
                "hasUpdate" to hasUpdate,
                "versionName" to (map["versionName"] ?: ""),
                "versionCode" to latestCode,
                "url" to "/api/app/download",
            )
        )
    }

    @GetMapping("/download")
    fun download(): ResponseEntity<FileSystemResource> {
        val apk = baseDir.resolve("app.apk")
        if (!Files.exists(apk)) {
            return ResponseEntity.notFound().build()
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/vnd.android.package-archive"))
            // 不带文件名的话，浏览器会按网址最后一段把它存成「download」
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ONE.apk\"")
            .body(FileSystemResource(apk))
    }
}
