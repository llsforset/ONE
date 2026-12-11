package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName

/**
 * 每个管理员看到过的最后一条使用反馈（「我」上的红点按它算：比它新的就是没看过的）。
 * 按账号记，表里没有 tenant_id，不走租户插件（见 MybatisPlusConfig）；账号删了这一行随外键一起去掉
 */
@TableName("feedback_seen")
class FeedbackSeen {
    @TableId(type = IdType.INPUT)
    var memberId: Long = 0
    var seenId: Long = 0
}
