package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/**
 * 使用反馈：谁在什么时候提了一句什么话。tenant_id 交由租户插件在 INSERT 时自动注入。
 * 成员只看得到自己提的；管理员看得到本团队全部（见 FeedbackService）
 */
@TableName("feedback")
class Feedback {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var memberId: Long = 0
    var content: String = ""
    var createdAt: LocalDateTime? = null
}
