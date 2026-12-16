package com.lensen.one.server.security

import com.lensen.one.server.common.ApiException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ClientIpTest {

    @Test
    fun `直接连上来的公网地址不信调用方自己填的转发头`() {
        assertEquals("8.8.8.8", clientIp("8.8.8.8", "1.2.3.4"))
    }

    @Test
    fun `前面是本机或内网代理时，取代理追加的最后一跳`() {
        assertEquals("8.8.8.8", clientIp("127.0.0.1", "1.1.1.1, 8.8.8.8"))
        assertEquals("8.8.8.8", clientIp("10.0.0.4", "8.8.8.8"))
        assertEquals("192.168.1.9", clientIp("192.168.1.9", null))
    }

    @Test
    fun `172 段只有 16 到 31 算内网`() {
        assertEquals("8.8.8.8", clientIp("172.16.0.1", "8.8.8.8"))
        assertEquals("172.32.0.1", clientIp("172.32.0.1", "8.8.8.8"))
    }
}

class LoginRateLimiterTest {

    @Test
    fun `表满了也不会把已经限制住的用户名放行`() {
        val limiter = LoginRateLimiter().apply { maxSlots = 2 }
        repeat(5) { limiter.checkLoginAllowed("victim", "1.2.3.4") }
        limiter.checkLoginAllowed("other", "2.2.2.2")
        assertThrows(ApiException::class.java) {
            limiter.checkLoginAllowed("third", "3.3.3.3")
        }
        assertThrows(ApiException::class.java) {
            limiter.checkLoginAllowed("victim", "9.9.9.9")
        }
    }

    @Test
    fun `用户名限流忽略大小写与首尾空白`() {
        val limiter = LoginRateLimiter()
        limiter.checkLoginAllowed("Alice", "1.1.1.1")
        limiter.checkLoginAllowed("alice", "1.1.1.2")
        limiter.checkLoginAllowed("ALICE ", "1.1.1.3")
        limiter.checkLoginAllowed(" aLiCe", "1.1.1.4")
        limiter.checkLoginAllowed("ALICE", "1.1.1.5")
        assertThrows(ApiException::class.java) {
            limiter.checkLoginAllowed("alice", "1.1.1.6")
        }
    }

    @Test
    fun `被封 IP 无法继续消耗受害用户名的桶`() {
        val limiter = LoginRateLimiter()
        repeat(30) { i -> limiter.checkLoginAllowed("noise$i", "9.8.7.6") }
        // 第 31 次被 IP 限流直接挡住，不会动到 cleanUser 的配额
        assertThrows(ApiException::class.java) {
            limiter.checkLoginAllowed("cleanUser", "9.8.7.6")
        }
        repeat(5) { limiter.checkLoginAllowed("cleanUser", "4.4.4.4") }
    }

    @Test
    fun `单账号上传每分钟超过 60 次被限流`() {
        val limiter = LoginRateLimiter()
        repeat(60) { limiter.checkUploadAllowed(42L) }
        assertThrows(ApiException::class.java) {
            limiter.checkUploadAllowed(42L)
        }
    }
}
