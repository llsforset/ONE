package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.math.BigDecimal
import java.time.LocalDateTime

enum class Direction { IN, OUT }

/** BILL=转账账单（走审批、按保留期清理） TODO=待办（永久保存，同日历同提醒） */
enum class RecordType { BILL, TODO }

/** 审批状态：仅 BILL 有值（TODO 为 null） */
enum class RecordStatus { PENDING, APPROVED, REJECTED }

/** 结算状态：仅已审核账单有值 */
enum class Settlement { SETTLED, UNSETTLED }

@TableName("`record`")
class Record {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var type: RecordType = RecordType.BILL
    /** 待办名称（TODO 用；账单为空） */
    var title: String? = null
    /** 提交人/记录人 */
    var memberId: Long = 0
    /** 对方人物：成员提交后为空，审批时管理员补 */
    var personId: Long? = null
    /** 渠道：管理员审批时选定（花呗/信用卡） */
    var channelId: Long? = null
    var direction: Direction = Direction.OUT
    /** 两位小数金额 */
    var amount: BigDecimal = BigDecimal.ZERO
    /** 发生/转账时间：提交时填写，不填默认当前时刻 */
    var occurAt: LocalDateTime? = null
    /** 账单还款时间：管理员在审批或直接添加时填写；日历上还款日也显示事件 */
    var repayAt: LocalDateTime? = null
    /** 还款提醒时间（仅账单）：空 = 到还款时间再提醒；管理员可单独提前设一个 */
    var repayRemindAt: LocalDateTime? = null
    /** 待办跨天结束时间（null=单日） */
    var endAt: LocalDateTime? = null
    var remindAt: LocalDateTime? = null
    var reminded: Boolean = false
    /** 计划时间点的提醒是否已发送（与 remindAt 的提醒相互独立） */
    var remindedAtOccur: Boolean = false
    /** 还款提醒是否已发送（仅账单；按 repayRemindAt，没设则按 repayAt） */
    var remindedRepay: Boolean = false
    var status: RecordStatus? = null
    var settlement: Settlement? = null
    var approvedBy: Long? = null
    var approvedAt: LocalDateTime? = null
    var rejectReason: String? = null
    var imagePath: String? = null
    var imageMime: String? = null
    var remark: String? = null
    /** 备注（待办的补充说明） */
    var note: String? = null
    var createdAt: LocalDateTime? = null
}
