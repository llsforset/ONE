package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

@TableName("tenant")
class Tenant {
    @TableId(type = IdType.AUTO)
    var id: Long? = null
    var name: String = ""
    /** 8 位加入码，成员凭此加入租户 */
    var joinCode: String = ""
    var createdAt: LocalDateTime? = null
}
