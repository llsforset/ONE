package com.lensen.one.server.service

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

data class StoredFile(val path: String, val mime: String)

/**
 * 截图存储：本地磁盘（按月分目录 + UUID 随机文件名）。
 * 安全措施：扩展名/MIME 白名单、文件头魔数校验、大小限制、路径穿越防护。
 * 生产部署时目录应在应用目录之外并做好备份；随账目到期一并物理删除（无痕迹）；
 * 没有任何账目引用的上传文件（选了却没保存）由定时清理回收。
 */
@Service
class FileStorageService(@Value("\${app.upload-dir}") uploadDir: String) {

    private val baseDir: Path = Paths.get(uploadDir).toAbsolutePath().normalize()

    init {
        Files.createDirectories(baseDir)
    }

    private val allowedExt = setOf("jpg", "jpeg", "png", "webp", "m4a")
    private val allowedMime = setOf("image/jpeg", "image/png", "image/webp", "audio/mp4", "audio/x-m4a", "audio/m4a")
    private val maxBytes = 5L * 1024 * 1024

    /** 图片和聊天语音都走这里：m4a 是安卓录出来的语音 */
    fun store(file: MultipartFile): StoredFile {
        if (file.isEmpty) throw ApiException(ErrorCode.BAD_REQUEST, "文件为空")
        if (file.size > maxBytes) throw ApiException(ErrorCode.BAD_REQUEST, "图片不能超过 5MB")

        val original = file.originalFilename ?: throw ApiException(ErrorCode.BAD_REQUEST, "缺少文件名")
        val ext = original.substringAfterLast('.', "").lowercase()
        if (ext !in allowedExt) throw ApiException(ErrorCode.BAD_REQUEST, "仅支持 jpg / png / webp 图片和 m4a 语音")
        val isVoice = ext == "m4a"
        val mime = file.contentType?.lowercase() ?: ""
        if (mime !in allowedMime) throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "语音文件类型不对" else "仅支持图片类型")

        // 文件头魔数校验：防止改后缀伪造（图片看文件头，m4a 看第 4–7 字节是不是 ftyp）
        val head = file.inputStream.use { it.readNBytes(12) }
        if (!magicMatches(head, ext)) {
            throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "文件内容不是合法的语音" else "文件内容不是合法图片")
        }

        val month = DateTimeFormatter.ofPattern("yyyyMM").format(LocalDate.now())
        val relPath = "$month/${UUID.randomUUID()}.$ext"
        val target = resolve(relPath)
        Files.createDirectories(target.parent)
        file.inputStream.use { input: InputStream -> Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING) }
        return StoredFile(relPath, mime)
    }

    /** 打开已存储文件（供下载/预览），已做路径穿越防护 */
    fun open(relativePath: String): Path = resolve(relativePath)

    /** 物理删除文件（账目过期清理时连带删除，无痕迹） */
    fun delete(relativePath: String) {
        runCatching { Files.deleteIfExists(resolve(relativePath)) }
    }

    /** 清理没有任何账目引用的上传文件（选了材料却没保存表单的那一类），随每小时的过期清理一起跑。
     *  只删上传超过 graceHours 的：刚上传、正要随表单保存的图不会被误删。返回删掉的个数。 */
    fun deleteOrphans(referenced: Set<String>, graceHours: Long = 24): Int {
        val cutoff = System.currentTimeMillis() - graceHours * 3_600_000
        var deleted = 0
        Files.walk(baseDir).use { stream ->
            stream.filter { Files.isRegularFile(it) }.forEach { file ->
                val rel = baseDir.relativize(file).joinToString("/")
                if (rel !in referenced && Files.getLastModifiedTime(file).toMillis() < cutoff &&
                    runCatching { Files.deleteIfExists(file) }.isSuccess
                ) {
                    deleted += 1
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

    private fun resolve(relativePath: String): Path {
        val path = baseDir.resolve(relativePath).normalize()
        if (!path.startsWith(baseDir)) throw ApiException(ErrorCode.BAD_REQUEST, "非法文件路径")
        return path
    }

    private fun magicMatches(head: ByteArray, ext: String): Boolean {
        if (head.size < 12) return false
        return when (ext) {
            "jpg", "jpeg" -> head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()
            "png" -> head[0] == 0x89.toByte() && head[1] == 0x50.toByte()
            "webp" -> head[0] == 0x52.toByte() && head[1] == 0x49.toByte() &&
                head[8] == 0x57.toByte() && head[9] == 0x45.toByte()
            // MP4 容器：长度（4 字节）之后是 "ftyp"
            "m4a" -> head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
            else -> false
        }
    }
}
