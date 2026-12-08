package com.lensen.one.server.security

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import org.springframework.security.core.context.SecurityContextHolder

/** 认证后的当前用户信息，作为 Spring Security principal */
data class MemberPrincipal(
    val memberId: Long,
    val tenantId: Long,
    val role: String,
    /** 简洁视图：只用聊天和待办，账目 / 审核功能对它关闭 */
    val simpleView: Boolean = false,
)

object SecurityUtils {
    fun principal(): MemberPrincipal =
        SecurityContextHolder.getContext().authentication?.principal as? MemberPrincipal
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)

    fun memberId(): Long = principal().memberId

    fun isAdmin(): Boolean = principal().role == "ADMIN"

    fun isSimpleView(): Boolean = principal().simpleView

    /**
     * 账目 / 审核相关的接口只给完整视图的账号用。简洁视图的账号（哪怕是旧版 App、界面还没隐去这些入口）
     * 一律拒绝；日历、未来列表这种待办也在用的接口不拒绝，只是不再返回账单
     */
    fun requireBillAccess() {
        if (isSimpleView()) throw ApiException(ErrorCode.FORBIDDEN, "这个账号只开了聊天和待办功能")
    }
}
