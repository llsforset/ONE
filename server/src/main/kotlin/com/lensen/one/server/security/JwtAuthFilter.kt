package com.lensen.one.server.security

import com.lensen.one.server.mapper.MemberMapper
import io.jsonwebtoken.JwtException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class JwtAuthFilter(
    private val jwtService: JwtService,
    private val memberMapper: MemberMapper,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = request.getHeader("Authorization")
            ?.takeIf { it.startsWith("Bearer ") }
            ?.substring(7)

        if (!token.isNullOrBlank()) {
            try {
                val claims = jwtService.parseAccessToken(token)
                val member = memberMapper.selectById(claims.subject.toLong())
                if (member != null) {
                    val auth = UsernamePasswordAuthenticationToken(
                        MemberPrincipal(member.id!!, member.tenantId, member.role.name),
                        null,
                        listOf(SimpleGrantedAuthority("ROLE_${member.role.name}")),
                    )
                    SecurityContextHolder.getContext().authentication = auth
                    TenantContext.set(member.tenantId)
                }
            } catch (_: JwtException) {
                // 无效/过期凭证：保持未认证状态，由认证入口点统一返回 401
            } catch (_: IllegalArgumentException) {
                // subject 非数字等非法载荷
            }
        }

        try {
            filterChain.doFilter(request, response)
        } finally {
            TenantContext.clear()
            SecurityContextHolder.clearContext()
        }
    }
}
