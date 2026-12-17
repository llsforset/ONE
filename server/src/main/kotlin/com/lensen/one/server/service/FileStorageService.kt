package com.lensen.one.server.service

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

data class StoredFile(val path: String, val mime: String)

enum class MediaKind { IMAGE, VOICE }

/**
 * 媒体存储：本地磁盘（按租户 + 月份分目录 + UUID 随机文件名：t{tenantId}/yyyyMM/{uuid}.{ext}）。
 * 兼容读取历史未分租户目录的存量文件（yyyyMM/{uuid}.{ext}）。
 * 安全措施：扩展名与 MIME 严格交叉白名单、文件头魔数校验、大小限制、路径穿越与目录拦截、租户归属校验。
 */
@Service
class FileStorageService(@Value("\${app.upload-dir}") uploadDir: String) {

    private val baseDir: Path = Paths.get(uploadDir).toAbsolutePath().normalize()
    private val baseRealDir: Path

    init {
        Files.createDirectories(baseDir)
        baseRealDir = baseDir.toRealPath()
    }

    private val imageExts = setOf("jpg", "jpeg", "png", "webp")
    private val voiceExts = setOf("m4a")
    private val allowedExt = imageExts + voiceExts
    private val extToMimes = mapOf(
        "jpg" to setOf("image/jpeg"),
        "jpeg" to setOf("image/jpeg"),
        "png" to setOf("image/png"),
        "webp" to setOf("image/webp"),
        "m4a" to setOf("audio/mp4", "audio/x-m4a", "audio/m4a"),
    )
    private val maxBytes = 5L * 1024 * 1024
    private val tenantPrefix = Regex("^t(\\d+)/", RegexOption.IGNORE_CASE)
    private val legacyPattern = Regex("^[0-9]{6}/[0-9a-fA-F-]+\\.[a-zA-Z0-9]+$")

    /** 图片和聊天语音都走这里，按租户分目录存放 */
    fun store(file: MultipartFile, tenantId: Long): StoredFile {
        if (file.isEmpty) throw ApiException(ErrorCode.BAD_REQUEST, "文件为空")
        if (file.size > maxBytes) throw ApiException(ErrorCode.BAD_REQUEST, "文件不能超过 5MB")

        val original = file.originalFilename ?: throw ApiException(ErrorCode.BAD_REQUEST, "缺少文件名")
        val ext = original.substringAfterLast('.', "").lowercase()
        if (ext !in allowedExt) throw ApiException(ErrorCode.BAD_REQUEST, "仅支持 jpg / png / webp 图片和 m4a 语音")
        val isVoice = ext in voiceExts
        val mime = file.contentType?.lowercase()?.substringBefore(';')?.trim() ?: ""
        val validMimes = extToMimes[ext].orEmpty()
        if (mime !in validMimes) {
            throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "语音文件类型不对" else "仅支持图片类型")
        }

        val head = file.inputStream.use { it.readNBytes(12) }
        if (!magicMatches(head, ext)) {
            throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "文件内容不是合法的语音" else "文件内容不是合法图片")
        }

        val month = DateTimeFormatter.ofPattern("yyyyMM").format(LocalDate.now())
        val relPath = "t$tenantId/$month/${UUID.randomUUID()}.$ext"
        val target = resolve(relPath)
        Files.createDirectories(target.parent)
        file.inputStream.use { input: InputStream -> Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING) }
        return StoredFile(relPath, mime)
    }

    /**
     * 校验业务新提交的上传路径：必须为本租户规范路径（t{tenantId}/...）下的真实普通文件且非符号链接，
     * 拒绝 ./ / ../ / 跨租户前缀及历史无前缀路径的新绑定。返回规范相对路径。
     */
    fun requireUploadedFile(relativePath: String, tenantId: Long, kind: MediaKind, notFoundMsg: String): String {
        val clean = relativePath.trim()
        if (clean.isEmpty()) throw ApiException(ErrorCode.BAD_REQUEST, notFoundMsg)
        val (path, canonical) = resolveCanonical(clean)
        val ext = canonical.substringAfterLast('.', "").lowercase()
        val okExt = when (kind) {
            MediaKind.IMAGE -> ext in imageExts
            MediaKind.VOICE -> ext in voiceExts
        }
        if (!okExt) {
            throw ApiException(ErrorCode.BAD_REQUEST, if (kind == MediaKind.VOICE) "语音文件格式不正确" else "图片文件格式不正确")
        }
        assertTenantOwnership(canonical, tenantId, allowLegacy = false)
        if (!isSafeRegularFile(path)) {
            throw ApiException(ErrorCode.BAD_REQUEST, notFoundMsg)
        }
        return canonical
    }

    /** 打开已存储文件（供下载/预览）：先归一化并校验规范路径与非符号链接，再校租户归属（兼容历史已入库无前缀文件） */
    fun openForRead(relativePath: String, tenantId: Long? = null): Path {
        val (path, canonical) = resolveCanonical(relativePath)
        if (tenantId != null) assertTenantOwnership(canonical, tenantId, allowLegacy = true)
        if (!isSafeRegularFile(path)) throw ApiException(ErrorCode.NOT_FOUND)
        return path
    }

    /** 兼容已有调用（内部使用，仅校验路径穿越） */
    fun open(relativePath: String): Path = resolve(relativePath)

    /** 物理删除文件（仅删非符号链接的普通文件，绝不误删目录或跨出上传根目录） */
    fun delete(relativePath: String) {
        runCatching {
            val (path, _) = resolveCanonical(relativePath)
            if (isSafeRegularFile(path)) Files.deleteIfExists(path)
        }
    }

    /** 清理没有任何记录或消息引用的上传文件（超过 graceHours 的）并回收空子目录 */
    fun deleteOrphans(referenced: Set<String>, graceHours: Long = 24): Int {
        val cutoff = System.currentTimeMillis() - graceHours * 3_600_000
        var deleted = 0
        Files.walk(baseDir).use { stream ->
            stream.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.forEach { file ->
                val rel = baseDir.relativize(file).joinToString("/")
                if (rel !in referenced && Files.getLastModifiedTime(file).toMillis() < cutoff &&
                    runCatching { Files.deleteIfExists(file) }.isSuccess
                ) {
                    deleted += 1
                }
            }
        }
        // 清理已清空的历史子目录（跳过 baseDir 本身）
        runCatching {
            Files.walk(baseDir).use { stream ->
                stream.filter { Files.isDirectory(it) && it != baseDir }
                    .sorted(Comparator.reverseOrder())
                    .forEach { dir ->
                        runCatching {
                            Files.list(dir).use { entries ->
                                if (entries.findAny().isEmpty) Files.deleteIfExists(dir)
                            }
                        }
                    }
            }
        }
        return deleted
    }

    fun mimeOf(relativePath: String): String =
        when (relativePath.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "m4a" -> "audio/mp4"
            else -> "image/jpeg"
        }

    private fun assertTenantOwnership(canonicalPath: String, tenantId: Long, allowLegacy: Boolean) {
        val m = tenantPrefix.find(canonicalPath)
        if (m == null) {
            if (allowLegacy && legacyPattern.matches(canonicalPath)) return // 仅兼容历史 yyyyMM/{uuid}.{ext} 存量文件读取
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        val owner = m.groupValues[1].toLongOrNull()
        if (owner != tenantId || !canonicalPath.startsWith("t$tenantId/")) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
    }

    private fun resolveCanonical(relativePath: String): Pair<Path, String> {
        if (relativePath.isBlank() || relativePath.startsWith("/") || relativePath.endsWith("/") ||
            relativePath.contains("\\") || relativePath.contains('\u0000') || relativePath.contains("//")
        ) {
            throw ApiException(ErrorCode.BAD_REQUEST, "非法文件路径")
        }
        val segments = relativePath.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            throw ApiException(ErrorCode.BAD_REQUEST, "非法文件路径")
        }
        val path = baseDir.resolve(relativePath).normalize()
        if (path == baseDir || !path.startsWith(baseDir)) {
            throw ApiException(ErrorCode.BAD_REQUEST, "非法文件路径")
        }
        val canonical = baseDir.relativize(path).joinToString("/")
        if (canonical != relativePath) {
            throw ApiException(ErrorCode.BAD_REQUEST, "非法文件路径")
        }
        return path to canonical
    }

    private fun isSafeRegularFile(path: Path): Boolean {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return false
        val real = runCatching { path.toRealPath() }.getOrNull() ?: return false
        return real != baseRealDir && real.startsWith(baseRealDir)
    }

    private fun resolve(relativePath: String): Path = resolveCanonical(relativePath).first

    private fun magicMatches(head: ByteArray, ext: String): Boolean {
        if (head.size < 12) return false
        return when (ext) {
            "jpg", "jpeg" -> head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()
            "png" -> head[0] == 0x89.toByte() && head[1] == 0x50.toByte() &&
                head[2] == 0x4E.toByte() && head[3] == 0x47.toByte()
            "webp" -> head[0] == 0x52.toByte() && head[1] == 0x49.toByte() &&
                head[2] == 0x46.toByte() && head[3] == 0x46.toByte() &&
                head[8] == 0x57.toByte() && head[9] == 0x45.toByte() &&
                head[10] == 0x42.toByte() && head[11] == 0x50.toByte()
            "m4a" -> head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
            else -> false
        }
    }
}
