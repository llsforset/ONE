package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/**
 * 收款方名单：这个团队里输入过的收款方，记账时预选用。tenant_id 交由租户插件在 INSERT 时自动注入。
 * 账单上记的是当时输入的名字（record.payee），删名单里的条目不影响账单
 */
@TableName("payee")
class Payee {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var name: String = ""
    /** 最近一次记在账单上的时间：名单按它倒着排 */
    var lastUsed: LocalDateTime? = null
    var createdBy: Long = 0
    var createdAt: LocalDateTime? = null
}
