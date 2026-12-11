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
        val limiter = LoginRateLimiter().apply { maxSlots = 4 }
        repeat(5) { limiter.checkLoginAllowed("victim", "1.2.3.4") }
        limiter.checkLoginAllowed("other", "2.2.2.2")
        assertThrows(ApiException::class.java) {
            limiter.checkLoginAllowed("third", "3.3.3.3")
        }
        assertThrows(ApiException::class.java) {
            limiter.checkLoginAllowed("victim", "9.9.9.9")
        }
    }
}
