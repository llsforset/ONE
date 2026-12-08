package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

enum class Role { ADMIN, MEMBER }

/** member 表不做租户插件过滤（登录按全局用户名），tenant_id 由业务代码显式写入 */
@TableName("member")
class Member {
    @TableId(type = IdType.AUTO)
    var id: Long? = null
    var tenantId: Long = 0
    var username: String = ""
    var passwordHash: String = ""
    var displayName: String = ""
    /** 聊天 ID（8 位），用于被加会话 */
    var chatId: String? = null
    var role: Role = Role.MEMBER
    /** 简洁视图：只用聊天和待办，账目 / 审核功能对它关闭（管理员指定） */
    var simpleView: Boolean = false
    var failedAttempts: Int = 0
    var lockedUntil: LocalDateTime? = null
    var createdAt: LocalDateTime? = null
}
