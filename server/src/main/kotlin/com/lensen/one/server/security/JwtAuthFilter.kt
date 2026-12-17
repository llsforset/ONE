package com.lensen.one.server.security

import com.lensen.one.server.mapper.MemberMapper
import io.jsonwebtoken.JwtException
import jakarta.servlet.DispatcherType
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

    /**
     * 这个过滤器对「异步派发」也要执行。长连接（SSE）结束时容器会做一次异步派发，把请求重新过一遍过滤链，
     * 过滤器默认跳过它，那一次就因为没有登录身份被拒。
     * 派发时也不能重新解析请求头里的令牌：长连接开着的那段时间令牌（15 分钟）早就过期了。
     * 所以第一次认出身份时把它存在这次请求里，派发时直接沿用
     */
    override fun shouldNotFilterAsyncDispatch(): Boolean = false

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        if (request.dispatcherType == DispatcherType.ASYNC) {
            val auth = request.getAttribute(AUTH_ATTR) as? UsernamePasswordAuthenticationToken
            if (auth != null) {
                SecurityContextHolder.getContext().authentication = auth
                (auth.principal as? MemberPrincipal)?.tenantId?.let { TenantContext.set(it) }
            }
            try {
                filterChain.doFilter(request, response)
            } finally {
                TenantContext.clear()
                SecurityContextHolder.clearContext()
            }
            return
        }

        // 登录、注册、续签接口不解析旧的 Authorization 头，避免多账号切号/重登时把旧租户 ID 写入 TenantContext
        val uri = request.requestURI
        val skipToken = uri in PUBLIC_AUTH_PATHS

        val token = if (skipToken) null else request.getHeader("Authorization")
            ?.takeIf { it.startsWith("Bearer ") }
            ?.substring(7)

        if (!token.isNullOrBlank()) {
            try {
                val claims = jwtService.parseAccessToken(token)
                val tokenVer = (claims["ver"] as? Number)?.toInt() ?: 0
                val member = memberMapper.selectById(claims.subject.toLong())
                if (member != null && member.tokenVersion == tokenVer) {
                    val auth = UsernamePasswordAuthenticationToken(
                        MemberPrincipal(member.id!!, member.tenantId, member.role.name, member.simpleView, member.tokenVersion),
                        null,
                        listOf(SimpleGrantedAuthority("ROLE_${member.role.name}")),
                    )
                    SecurityContextHolder.getContext().authentication = auth
                    request.setAttribute(AUTH_ATTR, auth)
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

    private companion object {
        /** 这次请求一开始认出来的登录身份，异步派发时沿用 */
        const val AUTH_ATTR = "com.lensen.one.auth"

        val PUBLIC_AUTH_PATHS = setOf(
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/refresh",
        )
    }
}
