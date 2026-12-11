package com.lensen.one.server.entity

import com.baomidou.mybatisplus.annotation.FieldStrategy
import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.math.BigDecimal
import java.time.LocalDateTime

enum class Direction { IN, OUT }

/** BILL=转账账单（走审批、按保留期清理） TODO=待办（永久保存，同日历同提醒） EXPENSE=报销单（走审批，通过后待结算） */
enum class RecordType { BILL, TODO, EXPENSE }

/** 审批状态：仅 BILL 有值（TODO 为 null） */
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
    /** 单独设置的还款提醒时间（仅账单）：到还款时间会提醒一次；设了它，到这个时间另外再提醒一次 */
    var repayRemindAt: LocalDateTime? = null
    /** 待办跨天结束时间（null=单日） */
    var endAt: LocalDateTime? = null
    var remindAt: LocalDateTime? = null
    var reminded: Boolean = false
    /** 计划时间点的提醒是否已发送（与 remindAt 的提醒相互独立） */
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
    var remark: String? = null
    /** 收款方（手输，选填）；没填为 null */
    var payee: String? = null
    /** 备注（待办的补充说明） */
    var note: String? = null
    /** 待办重复规则：NONE / DAILY / WEEKLY / MONTHLY / YEARLY（账单恒为 NONE） */
    var repeatRule: String = "NONE"
    /** 重复待办里已完成的那些次（occurrence 起始日期，逗号分隔 yyyy-MM-dd）；空串 = 一次都没完成 */
    var doneDates: String? = null
    var createdAt: LocalDateTime? = null
}

/** 待办重复规则的工具：日历展开、提醒指针、完成记录都用它算，保证三处口径一致 */
object Repeat {
    val ALL = listOf("NONE", "DAILY", "WEEKLY", "MONTHLY", "YEARLY")

    /** 锚点（第一次）之后第 k 次的起始时刻；按锚点算而不是逐次累加，31 号月重复不会漂成 28 号 */
    fun add(anchor: LocalDateTime, rule: String, k: Int): LocalDateTime = when (rule) {
        "DAILY" -> anchor.plusDays(k.toLong())
        "WEEKLY" -> anchor.plusWeeks(k.toLong())
        "MONTHLY" -> anchor.plusMonths(k.toLong())
        "YEARLY" -> anchor.plusYears(k.toLong())
        else -> anchor
    }

    /** 完成记录列 ↔ 日期列表 */
    fun doneDates(raw: String?): List<String> =
        raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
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
