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
    /** 管理员备注的名称。只在管理员的接口里返回 */
    var realName: String? = null
    /** 用户 ID（8 位），用于被加会话 */
    var chatId: String? = null
    var role: Role = Role.MEMBER
    /**
     * 报销视图（字段名沿用「简洁视图」）：true = 这个账号只有报销，账单相关的功能对它关闭。
     * 新账号默认 true；管理员在用户管理里给成员打开「账目视图」就是把它改成 false（已有的账号升级时不动）。
     * 对管理员不起作用：管理员两种视图都有
     */
    var simpleView: Boolean = true
    /**
     * 在 App 的设置里打开了内置的长连接推送（备用）：true = 给这个账号推送时只走长连接，不再走阿里云（见 push/PushRouter）。
     * 默认 false（关着）；老版本的 App 只会连长连接，这一列对它们一直是 false，不受影响
     */
    var pushSse: Boolean = false
    /** 在用户 ID 保护名单里：只有名单里的用户能主动和 TA 建立会话（管理员指定） */
    var idProtected: Boolean = false
    var failedAttempts: Int = 0
    var lockedUntil: LocalDateTime? = null
    /** 令牌版本：改密/改角色/检测到令牌盗用时递增，旧 Access Token 立即失效 */
    var tokenVersion: Int = 0
    /** 128-bit 不可预测随机推送别名：EMAS 按它推而不是按自增 memberId，防枚举窃听 */
    var pushAlias: String? = null
    var createdAt: LocalDateTime? = null
}
