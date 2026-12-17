package com.lensen.one.server.security

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import org.springframework.security.core.context.SecurityContextHolder

/** 认证后的当前用户信息，作为 Spring Security principal */
data class MemberPrincipal(
    val memberId: Long,
    val tenantId: Long,
    val role: String,
    /**
     * 报销视图（字段名沿用刚上线时的「简洁视图」）：true = 这个账号只有报销，账单相关的功能对它关闭。
     * 新账号默认是 true；管理员在用户管理里给成员打开「账目视图」就是把它改成 false。
     * 对管理员不起作用：管理员两种视图都有（见 [SecurityUtils.hasBillView]）
     */
    val simpleView: Boolean = true,
    val tokenVersion: Int = 0,
)

object SecurityUtils {
    fun principal(): MemberPrincipal =
        SecurityContextHolder.getContext().authentication?.principal as? MemberPrincipal
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)

    fun memberId(): Long = principal().memberId

    fun isAdmin(): Boolean = principal().role == "ADMIN"

    /** 这个账号是不是报销视图（对管理员没有意义，见 [hasBillView]） */
    fun isSimpleView(): Boolean = principal().simpleView

    /**
     * 能不能用账目视图（看账单、记账）：管理员都可以；成员默认是报销视图，
     * 要管理员在用户管理里给 TA 打开过账目视图才行。每次请求现查，改完立刻生效
     */
    fun hasBillView(): Boolean = isAdmin() || !principal().simpleView

    /**
     * 账单相关的接口只给有账目视图的账号用（见 [hasBillView]）。没有的一律拒绝——哪怕是旧版 App、界面还没换过来；
     * 日历、未来列表、我的提交这种报销也在用的接口不拒绝，只是不返回账单。
     * 报销单不走这里：谁都提，报销视图里也能看、能改自己那份。
     * 成员就算有账目视图，看到的也只有和自己相关的账单（见 RecordService.ownBillsOnly），全部账目只有管理员看得到
     */
    fun requireBillAccess() {
        if (!hasBillView()) throw ApiException(ErrorCode.FORBIDDEN, "这个账号用的是报销视图，不能记账")
    }
}
