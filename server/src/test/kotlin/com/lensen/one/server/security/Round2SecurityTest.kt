package com.lensen.one.server.security

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.entity.Member
import com.lensen.one.server.push.RealtimePushService
import com.lensen.one.server.service.AuthService
import com.lensen.one.server.service.FileStorageService
import com.lensen.one.server.service.MediaKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class Round2SecurityTest {

    @Test
    fun `FileStorageService 拒绝非规范路径绕过与跨租户及历史路径新绑定`(@TempDir dir: Path) {
        val storage = FileStorageService(dir.toString())
        val t1Dir = Files.createDirectories(dir.resolve("t1/202612"))
        val t1File = t1Dir.resolve("proof.jpg")
        Files.write(t1File, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0))

        val legacyDir = Files.createDirectories(dir.resolve("202611"))
        val legacyFile = legacyDir.resolve("01234567-89ab-cdef-0123-456789abcdef.jpg")
        Files.write(legacyFile, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0))

        // 本租户规范路径允许绑定与读取
        assertEquals(
            "t1/202612/proof.jpg",
            storage.requireUploadedFile("t1/202612/proof.jpg", 1L, MediaKind.IMAGE, "missing"),
        )
        assertTrue(Files.exists(storage.openForRead("t1/202612/proof.jpg", 1L)))

        // 各类归一化绕过必须全部拒绝（无论同租户还是跨租户）
        val bypasses = listOf(
            "./t1/202612/proof.jpg",
            "t2/../t1/202612/proof.jpg",
            "t1/202612/./proof.jpg",
            "t1//202612/proof.jpg",
            "T1/202612/proof.jpg",
            "t1/202612/proof.jpg/",
            "/t1/202612/proof.jpg",
            "t1\\202612\\proof.jpg",
            "t1/202612/proof.jpg\u0000.png",
        )
        for (bad in bypasses) {
            assertThrows(ApiException::class.java, {
                storage.requireUploadedFile(bad, 1L, MediaKind.IMAGE, "missing")
            }, "应拒绝路径（同租户）: $bad")
            assertThrows(ApiException::class.java, {
                storage.requireUploadedFile(bad, 2L, MediaKind.IMAGE, "missing")
            }, "应拒绝路径（跨租户）: $bad")
            assertThrows(ApiException::class.java, {
                storage.openForRead(bad, 2L)
            }, "openForRead 应拒绝路径: $bad")
        }

        // delete 对非规范路径绝不能误删真实文件
        storage.delete("./t1/202612/proof.jpg")
        storage.delete("t2/../t1/202612/proof.jpg")
        assertTrue(Files.exists(t1File))

        // 跨租户规范路径拒绝读取与绑定
        assertThrows(ApiException::class.java) {
            storage.requireUploadedFile("t1/202612/proof.jpg", 2L, MediaKind.IMAGE, "missing")
        }
        assertThrows(ApiException::class.java) {
            storage.openForRead("t1/202612/proof.jpg", 2L)
        }

        // 历史无前缀文件：禁止新绑定，但允许兼容读取
        val ex = assertThrows(ApiException::class.java) {
            storage.requireUploadedFile("202611/01234567-89ab-cdef-0123-456789abcdef.jpg", 2L, MediaKind.IMAGE, "missing")
        }
        assertEquals(ErrorCode.NOT_FOUND, ex.errorCode)
        assertTrue(Files.exists(storage.openForRead("202611/01234567-89ab-cdef-0123-456789abcdef.jpg", 2L)))

        // 符号链接逃逸拒绝读取、绑定与删除
        val outside = Files.createTempFile("outside", ".jpg")
        try {
            Files.write(outside, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
            val link = t1Dir.resolve("sym.jpg")
            Files.createSymbolicLink(link, outside)
            assertThrows(ApiException::class.java) {
                storage.requireUploadedFile("t1/202612/sym.jpg", 1L, MediaKind.IMAGE, "missing")
            }
            assertThrows(ApiException::class.java) {
                storage.openForRead("t1/202612/sym.jpg", 1L)
            }
            storage.delete("t1/202612/sym.jpg")
            assertTrue(Files.exists(outside))
        } finally {
            Files.deleteIfExists(outside)
        }
    }

    @Test
    fun `TenantContext 嵌套与异常恢复保持 fail-closed`() {
        TenantContext.clear()
        assertFalse(TenantContext.isSystemMode())
        assertEquals(null, TenantContext.getOrNull())

        TenantContext.runAsTenant(10L) {
            assertFalse(TenantContext.isSystemMode())
            assertEquals(10L, TenantContext.getOrNull())
            TenantContext.runAsSystem {
                assertTrue(TenantContext.isSystemMode())
                assertEquals(null, TenantContext.getOrNull())
            }
            assertFalse(TenantContext.isSystemMode())
            assertEquals(10L, TenantContext.getOrNull())
        }
        assertFalse(TenantContext.isSystemMode())
        assertEquals(null, TenantContext.getOrNull())

        assertThrows(IllegalStateException::class.java) {
            TenantContext.runAsSystem { error("boom") }
        }
        assertFalse(TenantContext.isSystemMode())
    }

    @Test
    fun `BCrypt 72 字节 UTF-8 上限拦截多字节密码`() {
        AuthService.assertPasswordByteLimit("a".repeat(64))
        AuthService.assertPasswordByteLimit("密".repeat(24)) // 72 字节
        val ex = assertThrows(ApiException::class.java) {
            AuthService.assertPasswordByteLimit("密".repeat(25)) // 75 字节
        }
        assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
    }

    @Test
    fun `ClientIp 正确识别大写及完整 IPv4-mapped IPv6 与真 ULA`() {
        assertEquals("8.8.8.8", clientIp("::FFFF:127.0.0.1", "8.8.8.8"))
        assertEquals("8.8.8.8", clientIp("0:0:0:0:0:ffff:127.0.0.1", "8.8.8.8"))
        assertEquals("8.8.8.8", clientIp("fc00::1", "8.8.8.8"))
        assertEquals("8.8.8.8", clientIp("fd12::1", "8.8.8.8"))
        assertEquals("8.8.8.8", clientIp("fe80::1", "8.8.8.8"))
        // fc::1 首段为 00fc，不是 fc00::/7 ULA
        assertEquals("fc::1", clientIp("fc::1", "8.8.8.8"))
    }

    @Test
    fun `新增限流桶按上限生效`() {
        val limiter = LoginRateLimiter()
        repeat(5) { limiter.checkPasswordChangeAllowed(1L) }
        assertThrows(ApiException::class.java) { limiter.checkPasswordChangeAllowed(1L) }

        repeat(20) { limiter.checkChatConversationAllowed(1L) }
        assertThrows(ApiException::class.java) { limiter.checkChatConversationAllowed(1L) }

        repeat(10) { limiter.checkDownloadAllowed("1.2.3.4") }
        assertThrows(ApiException::class.java) { limiter.checkDownloadAllowed("1.2.3.4") }

        repeat(60) { limiter.checkRefreshAllowed("5.6.7.8") }
        assertThrows(ApiException::class.java) { limiter.checkRefreshAllowed("5.6.7.8") }
    }

    @Test
    fun `RealtimePushService 支持建连、断连与离线相邻重复通知去重`() {
        val svc = RealtimePushService(ObjectMapper())
        val m = Member().apply { id = 99L; tenantId = 1L }
        assertFalse(svc.sendToMember(m, "ONE 提醒", "同一条内容"))
        assertFalse(svc.sendToMember(m, "ONE 提醒", "同一条内容"))
        val emitter = svc.open(99L, 1L, admin = true, tokenVersion = 0, lastEventId = 0L)
        assertTrue(emitter.timeout != null && emitter.timeout!! > 0L)
        svc.disconnect(99L)
        svc.shutdown()
    }
}
