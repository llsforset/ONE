package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.time.LocalDateTime

/** 账目保留期（月），合法值 1/3/6/12，由服务层校验 + DB CHECK 双重兜底 */
@TableName("retention_config")
class RetentionConfig {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var months: Int = 3
    var updatedBy: Long = 0
    var updatedAt: LocalDateTime? = null
}
