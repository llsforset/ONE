package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName

/** 人物可见性分配：person 对 member 可见 */
@TableName("person_visibility")
class PersonVisibility {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var personId: Long = 0
    var memberId: Long = 0
}
