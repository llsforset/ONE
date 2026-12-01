package com.lensen.one.server.security

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import org.springframework.security.core.context.SecurityContextHolder

/** 认证后的当前用户信息，作为 Spring Security principal */
data class MemberPrincipal(
    val memberId: Long,
    val tenantId: Long,
    val role: String,
)

object SecurityUtils {
    fun principal(): MemberPrincipal =
        SecurityContextHolder.getContext().authentication?.principal as? MemberPrincipal
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)

    fun memberId(): Long = principal().memberId

    fun isAdmin(): Boolean = principal().role == "ADMIN"
}
