package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/** 审核分配：成员 → 审核管理员（每成员最多一条，未指派 = 无记录） */
@TableName("reviewer_assignment")
class ReviewAssignment {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var memberId: Long = 0
    var adminId: Long = 0
    var updatedAt: LocalDateTime? = null
}

/** 聊天会话（永久保留）；memberLow < memberHigh 保证两人只有一条会话 */
@TableName("conversation")
class Conversation {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var memberLow: Long = 0
    var memberHigh: Long = 0
    var createdAt: LocalDateTime? = null
}

/** 聊天消息（3 个月硬清理） */
@TableName("message")
class Message {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var conversationId: Long = 0
    var senderId: Long = 0
    var content: String = ""
    var createdAt: LocalDateTime? = null
}

/** 会话已读位置：每人每个会话一条，记已读到的最后一条消息 id */
@TableName("conversation_read")
class ConversationRead {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var conversationId: Long = 0
    var memberId: Long = 0
    var lastReadId: Long = 0
    var updatedAt: LocalDateTime? = null
}
