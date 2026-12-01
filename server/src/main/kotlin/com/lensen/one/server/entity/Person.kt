package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/**
 * 人物预设。tenant_id 交由租户插件在 INSERT 时自动注入。
 * visibleAll=false 时仅 [PersonVisibility] 里分配的成员可见（防联系人名单泄漏）。
 */
@TableName("person")
class Person {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var name: String = ""
    var visibleAll: Boolean = true
    var createdBy: Long = 0
    var createdAt: LocalDateTime? = null
}
