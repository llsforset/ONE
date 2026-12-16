package com.lensen.one.server.security

import com.lensen.one.server.config.JwtProperties
import com.lensen.one.server.entity.Member
import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.stereotype.Service
import java.util.Date
import javax.crypto.SecretKey

@Service
class JwtService(props: JwtProperties) {

    private val key: SecretKey = run {
        val bytes = props.secret.toByteArray(Charsets.UTF_8)
        require(bytes.size >= 32) { "app.jwt.secret 至少需要 32 字节（256 bit）" }
        Keys.hmacShaKeyFor(bytes)
    }
    private val accessTtlMs: Long = props.accessTtlMinutes * 60_000

    fun generateAccessToken(member: Member): String =
        Jwts.builder()
            .subject(member.id.toString())
            .claim("tid", member.tenantId)
            .claim("role", member.role.name)
            .claim("ver", member.tokenVersion)
            .issuedAt(Date())
            .expiration(Date(System.currentTimeMillis() + accessTtlMs))
            .signWith(key)
            .compact()

    /** 校验签名与有效期，失败抛 JwtException；直接返回 Claims（jjwt 0.12+ 取 payload） */
    fun parseAccessToken(token: String): Claims =
        Jwts.parser().verifyWith(key).build().parseSignedClaims(token).payload
}
