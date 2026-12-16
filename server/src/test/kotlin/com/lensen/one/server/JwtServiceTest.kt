package com.lensen.one.server

import com.lensen.one.server.config.JwtProperties
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Role
import com.lensen.one.server.security.JwtService
import io.jsonwebtoken.ExpiredJwtException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class JwtServiceTest {

    private fun service(ttlMinutes: Long = 15) = JwtService(
        JwtProperties(secret = "unit-test-secret-unit-test-secret-32!", accessTtlMinutes = ttlMinutes)
    )

    private fun member() = Member().apply {
        id = 42
        tenantId = 7
        role = Role.ADMIN
        tokenVersion = 3
    }

    @Test
    fun `access token roundtrip keeps tenant role and version`() {
        val token = service().generateAccessToken(member())
        val claims = service().parseAccessToken(token)

        assertEquals("42", claims.subject)
        assertEquals(7, (claims["tid"] as Number).toInt())
        assertEquals("ADMIN", claims["role"])
        assertEquals(3, (claims["ver"] as Number).toInt())
    }

    @Test
    fun `short jwt secret is rejected on startup`() {
        assertThrows(IllegalArgumentException::class.java) {
            JwtService(JwtProperties(secret = "too-short", accessTtlMinutes = 15))
        }
    }

    @Test
    fun `expired token is rejected`() {
        val svc = service(ttlMinutes = 0)
        val token = svc.generateAccessToken(member())
        // TTL=0 → 立即过期
        Thread.sleep(1100)
        assertThrows(ExpiredJwtException::class.java) { svc.parseAccessToken(token) }
    }

    @Test
    fun `token signed with another key is rejected`() {
        val token = service().generateAccessToken(member())
        val other = JwtService(
            JwtProperties(secret = Base64.getEncoder().encodeToString(ByteArray(32)), accessTtlMinutes = 15)
        )
        assertThrows(Exception::class.java) { other.parseAccessToken(token) }
    }
}
