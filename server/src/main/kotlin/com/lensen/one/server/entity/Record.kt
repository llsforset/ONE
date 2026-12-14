package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.math.BigDecimal
import java.time.LocalDateTime

enum class Direction { IN, OUT }

/** BILL=转账账单（走审批、按保留期清理） EXPENSE=报销单（走审批，通过后待结算）。待办 2026-12-14 下线了（V24 删了数据和列） */
enum class RecordType { BILL, EXPENSE }

/** 审批状态：账单、报销单都有值 */
enum class RecordStatus { PENDING, APPROVED, REJECTED }

/** 结算状态：仅已审核账单有值。挂在转账日条目上——这笔转账在我们账上结清了没有 */
enum class Settlement { SETTLED, UNSETTLED }

/** 还款状态：仅已审核账单有值。挂在还款日条目上——对方把钱还了没有。和结算状态相互独立 */
enum class Repayment { REPAID, UNPAID }

@TableName("`record`")
class Record {
    @TableId(type = IdType.AUTO)
    var id: Long? = null

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    var tenantId: Long? = null
    var type: RecordType = RecordType.BILL
    /** 报销事由（EXPENSE 用；账单为空） */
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
    /** 单独设置的还款提醒时间（仅账单）：到还款时间会提醒一次；设了它，到这个时间另外再提醒一次 */
    var repayRemindAt: LocalDateTime? = null
    var remindAt: LocalDateTime? = null
    var reminded: Boolean = false
    /** 转账时间点的提醒是否已发送（与 remindAt 的提醒相互独立） */
    var remindedAtOccur: Boolean = false
    /** 到还款时间的那条提醒是否已发送（仅账单） */
    var remindedRepay: Boolean = false
    /** 单独设置的那条还款提醒是否已发送（仅账单；没设 repayRemindAt 时用不上） */
    var remindedRepayCustom: Boolean = false
    var status: RecordStatus? = null
    var settlement: Settlement? = null
    var repayment: Repayment? = null
    var approvedBy: Long? = null
    var approvedAt: LocalDateTime? = null
    var rejectReason: String? = null
    var imagePath: String? = null
    var imageMime: String? = null
    /** 全部材料的路径，逗号分隔；只有一张时为空（按 imagePath 算），见 [materials] */
    var imagePaths: String? = null
    /** 早期版本的备注。现在的账单、报销单都不填，留着是为了老数据 */
    var remark: String? = null
    /** 收款方（手输，选填）；没填为 null */
    var payee: String? = null
    var createdAt: LocalDateTime? = null
}

/** 一笔账的材料：请求里的清单怎么整理、最多几张。存储见 [Record.materials] */
object RecordMaterials {
    /** 一笔账最多几张材料 */
    const val MAX = 9

    /** 请求里传来的材料清单：去掉首尾空白和空的，同一张重复传只算一次。没传（null）原样返回 null */
    fun normalize(raw: List<String>?): List<String>? =
        raw?.mapNotNull { it.trim().takeIf { it.isNotEmpty() } }?.distinct()
}

/**
 * 这笔账的全部材料。一笔账可以有多张：第一张一直在 imagePath 里（旧版 App 只认它），
 * 其余的记在 imagePaths（逗号分隔）。只有一张的账单 imagePaths 为空——老数据就是这样，不用迁移
 */
fun Record.materials(): List<String> {
    val all = imagePaths?.split(',')?.mapNotNull { it.trim().takeIf { it.isNotEmpty() } } ?: emptyList()
    return all.ifEmpty { listOfNotNull(imagePath) }
}

/**
 * 把一份完整的材料清单写进账单（[imageMime] 由调用方跟着 imagePath 设）：
 * 第一张进 imagePath，其余的进 imagePaths；只有一张时 imagePaths 是空的
 */
fun Record.setMaterials(paths: List<String>) {
    imagePath = paths.firstOrNull()
    imagePaths = paths.takeIf { it.size > 1 }?.joinToString(",")
}

/**
 * 这一笔是不是管理员「直接添加」的账单：建的时候就是已通过，没走过审核（见 RecordService 的 create 和 approve）。
 * 库里没有单独的标记，靠三样认：是已通过的账单；提交人和审批人是同一个人；审批时间就是建的时间
 * （前后不过两秒——直接添加时审批时间记的是请求开始那一刻，建的时间是写库那一刻，两边都只精确到秒）。
 * 管理员自己提交、过一会儿再自己去审的那种算走过审核：它的审批时间总在提交之后一会儿，落不进这两秒里。
 * 已审核列表靠它把直接添加的筛掉
 */
fun Record.addedDirectly(): Boolean {
    if (type != RecordType.BILL || status != RecordStatus.APPROVED) return false
    val approver = approvedBy ?: return false
    val approved = approvedAt ?: return false
    val created = createdAt ?: return false
    return approver == memberId && !approved.isAfter(created.plusSeconds(2))
}
