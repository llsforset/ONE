package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/**
 * 人物。tenant_id 交由租户插件在 INSERT 时自动注入。
 * memberId 非空表示这条人物对应一个账号（账单提交 / 直接添加时自动建立），展示名取账号当前昵称；
 * memberId 为空是管理员直接添加时手写姓名自动建的，同姓名复用同一条。
 */
@TableName("person")
class Person {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var name: String = ""
    var visibleAll: Boolean = true
    /** 从关联人预选里删掉了（只是不再列出来，账单上照常显示；再输入一次这个姓名就回到名单） */
    var hidden: Boolean = false
    /** 对应的账号；每个账号最多一条 */
    var memberId: Long? = null
    var createdBy: Long = 0
    var createdAt: LocalDateTime? = null
}
