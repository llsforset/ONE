package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/** 只存 token 的 SHA-256 哈希，不存原文 */
@TableName("refresh_token")
class RefreshToken {
    @TableId(type = IdType.AUTO)
    var id: Long? = null
    var memberId: Long = 0
    var tokenHash: String = ""
    var expiresAt: LocalDateTime = LocalDateTime.now()
    var revoked: Boolean = false
    var createdAt: LocalDateTime? = null
}
