package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.Repeat
import com.lensen.one.server.entity.Repayment
import com.lensen.one.server.entity.materials
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.MessageMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.RetentionConfigMapper
import com.lensen.one.server.push.PushService
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 定时任务。线程无租户上下文 = 系统模式（租户插件自动跳过租户条件），
 * 因此这里可以跨租户扫描，但删除/更新必须自带精确条件。
 */
@Component
class Jobs(
    private val recordMapper: RecordMapper,
    private val memberMapper: MemberMapper,
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val retentionConfigMapper: RetentionConfigMapper,
    private val messageMapper: MessageMapper,
    private val fileStorageService: FileStorageService,
    private val pushService: PushService,
) {
    private val log = LoggerFactory.getLogger(Jobs::class.java)

    /** 每分钟扫描三类提醒：① remind_at 提醒时间到点；② 计划时间 occur_at 到点；③ 账单还款提醒到点（各推一次，互不影响）。
     *  只提醒已生效的记录：待审核/被驳回的账单虽然带转账时间，但不提醒。
     *  ③ 到还款时间提醒一次；单独设了还款提醒时间（repay_remind_at）的，到那个时间另外再提醒一次。 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    fun scanDueRecords() {
        val now = LocalDateTime.now()
        // ① 提醒时间到点
        val dueRemind = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("reminded", false)
                .isNotNull("remind_at")
                .le("remind_at", now)
                .and { w -> w.eq("type", "TODO").or().eq("status", "APPROVED") }
        )
        // ② 计划时间到点（账单/待办都提醒一次）
        val dueOccur = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("reminded_at_occur", false)
                .isNotNull("occur_at")
                .le("occur_at", now)
                .and { w -> w.eq("type", "TODO").or().eq("status", "APPROVED") }
        )
        // ③ 账单还款提醒到点：到还款时间的、单独设了提醒时间的，分开查、各记各的
        val dueRepay = recordMapper.selectList(repayDueRecords("reminded_repay", "repay_at", now))
        val dueRepayCustom = recordMapper.selectList(repayDueRecords("reminded_repay_custom", "repay_remind_at", now))
        if (dueRemind.isEmpty() && dueOccur.isEmpty() && dueRepay.isEmpty() && dueRepayCustom.isEmpty()) return
        log.info(
            "扫描到提醒：提醒时间 {} 条 / 计划时间 {} 条 / 还款时间 {} 条 / 单独设的还款提醒 {} 条",
            dueRemind.size, dueOccur.size, dueRepay.size, dueRepayCustom.size,
        )

        val allIds = (dueRemind + dueOccur + dueRepay + dueRepayCustom).map { it.id!! }.distinct()
        if (allIds.isEmpty()) return
        val all = recordMapper.selectBatchIds(allIds).associateBy { it.id!! }
        val personIds = all.values.map { it.personId }.filterNotNull().filter { it > 0 }.distinct()
        val personNames = if (personIds.isEmpty()) emptyMap()
            else personMapper.selectBatchIds(personIds).associate { it.id!! to it.name }
        val channelIds = all.values.map { it.channelId }.filterNotNull().filter { it > 0 }.distinct()
        val channelNames = if (channelIds.isEmpty()) emptyMap()
            else channelMapper.selectBatchIds(channelIds).associate { it.id!! to it.name }
        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")

        for (record in dueRemind) {
            val r = all[record.id!!] ?: record
            val member = memberMapper.selectById(r.memberId)
            if (member == null) {
                r.reminded = true
                recordMapper.updateById(r)
                continue
            }
            if (hidesBills(r, member)) {
                r.reminded = true
                recordMapper.updateById(r)
                continue
            }
            // 两条提醒挨得很近时只推一次。计划时间那条已经送出过，这条就只记账、不再推
            if (singleShotReminder(r) && r.remindedAtOccur && !r.occurAt!!.isAfter(now)) {
                r.reminded = true
                recordMapper.updateById(r)
                continue
            }
            val title = "ONE 提醒"
            val content = describe(r, personNames, channelNames, fmt) + " · 到提醒时间了"
            if (pushService.sendToMember(member, title, content)) {
                if (r.type == RecordType.TODO && r.repeatRule != "NONE") {
                    // 重复待办：指针挪到下一次还在未来的提醒，保持「未提醒」等下一次到点；整串都过去了才算提醒完
                    val next = nextRepeatRemind(r, now)
                    r.remindAt = next
                    r.reminded = next == null
                } else {
                    r.reminded = true
                    // 计划时间也已经到了、又和这条挨得很近：算一起送过，避免下一轮再推「已到计划时间」
                    if (singleShotReminder(r) && !r.occurAt!!.isAfter(now)) r.remindedAtOccur = true
                }
                recordMapper.updateById(r)
            }
        }

        for (record in dueOccur) {
            val r = all[record.id!!] ?: record
            // 重复待办只走上面的提醒指针，这里不再按「已到计划时间」重复提醒
            if (r.type == RecordType.TODO && r.repeatRule != "NONE") {
                r.remindedAtOccur = true
                recordMapper.updateById(r)
                continue
            }
            // 提醒时间那条已经送出、两个时间点又挨得很近：这一条不再推。没送出去的不能在这里标掉，否则人上线后补不回来
            if (r.reminded && remindersNearlySimultaneous(r.remindAt, r.occurAt)) {
                r.remindedAtOccur = true
                recordMapper.updateById(r)
                continue
            }
            val member = memberMapper.selectById(r.memberId)
            if (member == null) {
                r.remindedAtOccur = true
                recordMapper.updateById(r)
                continue
            }
            if (hidesBills(r, member)) {
                r.remindedAtOccur = true
                recordMapper.updateById(r)
                continue
            }
            val title = "ONE 到期"
            val content = describe(r, personNames, channelNames, fmt) + " · 已到计划时间"
            if (pushService.sendToMember(member, title, content)) {
                r.remindedAtOccur = true
                recordMapper.updateById(r)
            }
        }

        // 同一条账单可能两个时间点一起到（服务停过一阵，或两个时间设得一样），按 id 去重后只处理一次
        for (record in (dueRepay + dueRepayCustom).distinctBy { it.id }) {
            val r = all[record.id!!] ?: record
            // 已经还了的账单不提醒，也不动标记：之后又改回未还款，过了时间的照常提醒（只标记了结算、钱还没还的照常提醒）
            if (r.repayment == Repayment.REPAID) continue
            val flags = repayRemindersDue(r, now)
            if (!flags.due && !flags.custom) continue
            // 还款时间之前单独设的那条是「快到了」；推后到还款时间之后的那条是「还没还」
            val tail = when {
                flags.due -> " · 已到还款时间"
                r.repayAt?.isAfter(now) == true -> " · 快到还款时间了"
                else -> " · 已过还款时间，还没还款"
            }
            val content = describe(r, personNames, channelNames, fmt) + tail
            val notifiees = repaymentNotifiees(r)
            // 每位管理员都送。有人收到就记上：一个人都不在线时留到下一轮再试。
            // 不能用 any：它在第一个成功之后就停，后面的人这次没送到，标记一写上也补不回来
            val delivered = notifiees.map { pushService.sendToMember(it, "ONE 还款提醒", content) }
            if (delivered.any { it }) {
                r.remindedRepay = r.remindedRepay || flags.due
                // 到还款时间这条发了，同一轮里一起到点的单独提醒就不另发，直接算发过
                r.remindedRepayCustom = r.remindedRepayCustom || flags.custom || flags.due
                recordMapper.updateById(r)
            }
        }
    }

    /** 还款提醒只看已生效、到点、还没标记已还款的账单（还了的不再提醒） */
    private fun repayDueRecords(flagColumn: String, timeColumn: String, now: LocalDateTime) = QueryWrapper<Record>()
        .eq(flagColumn, false)
        .eq("status", "APPROVED")
        .isNotNull(timeColumn)
        .le(timeColumn, now)
        .and { w -> w.isNull("repayment").or().ne("repayment", Repayment.REPAID.name) }

    /** 重复待办下一次还在未来的提醒时刻（每次 = 该次开始 + 固定偏移）；没有就返回 null */
    private fun nextRepeatRemind(r: Record, now: LocalDateTime): LocalDateTime? {
        val occur = r.occurAt ?: return null
        val current = r.remindAt ?: return null
        val offset = Duration.between(occur, current)
        var k = 1
        while (k < 100_000) {
            val at = Repeat.add(occur, r.repeatRule, k).plus(offset)
            if (at.isAfter(now)) return at
            k++
        }
        return null
    }

    /** 还款提醒只发给管理员（还款时间是管理员填的，成员端不展示）：优先审批人，没有则发给本租户全部管理员（管理员两种视图都有） */
    private fun repaymentNotifiees(record: Record): List<com.lensen.one.server.entity.Member> {
        val tenantId = record.tenantId ?: return emptyList()
        val admins = memberMapper.selectList(
            QueryWrapper<com.lensen.one.server.entity.Member>()
                .eq("tenant_id", tenantId)
                .eq("role", "ADMIN")
        )
        val approver = record.approvedBy?.let { id -> admins.firstOrNull { it.id == id } }
        return if (approver != null) listOf(approver) else admins
    }

    /** 这个人只有报销视图（成员）时，账单的提醒直接算发过：TA 看不到账单，也不该收到账单的通知 */
    private fun hidesBills(record: Record, member: com.lensen.one.server.entity.Member): Boolean =
        record.type == RecordType.BILL && member.role != com.lensen.one.server.entity.Role.ADMIN && member.simpleView

    private fun describe(
        record: Record,
        personNames: Map<Long, String>,
        channelNames: Map<Long, String>,
        fmt: DateTimeFormatter,
    ): String {
        val person = record.personId?.let { personNames[it] } ?: "-"
        val channel = record.channelId?.let { channelNames[it] } ?: "-"
        val isTodo = record.type.name == "TODO"
        val what = if (isTodo) "待办「${record.title ?: record.remark ?: ""}」" else "账单"
        val whenLabel = if (isTodo) "计划" else "转账"
        // 账目只到天：转账、还款不带几点几分（待办有具体的时刻，照常带）
        val whenFmt = if (isTodo) fmt else DAY_FMT
        val repay = record.repayAt?.let { "，还款 ${it.format(whenFmt)}" } ?: ""
        return "$what（$person · $channel · ¥${record.amount.toPlainString()}）$whenLabel ${record.occurAt?.format(whenFmt)}$repay"
    }

    private companion object {
        /** 提醒文案里账目的转账 / 还款日期 */
        val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
    }

    /** 每小时清理：按各租户保留期硬删除过期「账单」（待办 TODO 永久保存，不清理）。
     *  哪些算过期见 [expiredBefore]（与设置页预估共用）：未结算的账单不清理，截图文件随账单一起物理删除。 */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 120_000)
    fun cleanupExpiredRecords() {
        val configs = retentionConfigMapper.selectList(QueryWrapper())
        var deleted = 0L
        for (cfg in configs) {
            val cutoff = LocalDateTime.now().minusMonths(cfg.months.toLong())
            val expired = recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", "BILL")
                    .eq("tenant_id", cfg.tenantId)
                    .expiredBefore(cutoff)
            )
            if (expired.isEmpty()) continue
            // 材料文件连带物理删除（一笔账可以有多张）
            expired.forEach { it.materials().forEach(fileStorageService::delete) }
            deleted += recordMapper.deleteByIds(expired.map { it.id!! })
        }
        if (deleted > 0) log.info("过期清理：删除 {} 条账单", deleted)

        // 选了材料却没保存表单的上传文件没有任何引用，没人删它，一起清掉。
        // 账目的材料（第一张在 image_path，其余在 image_paths）和聊天图片都算有人用
        val referenced = (
            recordMapper.selectObjs<String>(
                QueryWrapper<Record>().select("image_path").isNotNull("image_path")
            ) + recordMapper.selectObjs<String>(
                QueryWrapper<Record>().select("image_paths").isNotNull("image_paths")
            ).flatMap { it.split(',') } + messageMapper.selectObjs<String>(
                QueryWrapper<com.lensen.one.server.entity.Message>().select("image_path").isNotNull("image_path")
            )
            ).toSet()
        val orphans = fileStorageService.deleteOrphans(referenced)
        if (orphans > 0) log.info("过期清理：删除 {} 个未使用的上传文件", orphans)
    }

    /** 聊天记录 3 个月硬清理（会话本身保留）；客户端每次从服务端拉取，本地随服务器同步消失 */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 180_000)
    fun cleanupChatMessages() {
        val cutoff = LocalDateTime.now().minusMonths(3)
        // 带图片的消息连图片文件一起删
        val old = QueryWrapper<com.lensen.one.server.entity.Message>().lt("created_at", cutoff)
        messageMapper.selectList(old).filter { it.imagePath != null }.forEach { fileStorageService.delete(it.imagePath!!) }
        val deleted = messageMapper.delete(old)
        if (deleted > 0) log.info("聊天记录清理：删除 {} 条消息", deleted)
    }
}

/** 这次扫描某条账单到点的还款提醒 */
internal data class RepayRemindersDue(
    /** 到还款时间的那条要发 */
    val due: Boolean,
    /** 单独设的提醒时间那条要发 */
    val custom: Boolean,
)

/** 提醒时间和计划时间挨得足够近，两条合成一次推送。超过 1 分钟就各推各的 */
internal fun remindersNearlySimultaneous(remindAt: LocalDateTime?, occurAt: LocalDateTime?): Boolean {
    if (remindAt == null || occurAt == null) return false
    return Duration.between(remindAt, occurAt).abs() <= Duration.ofMinutes(1)
}

/** 非重复待办、以及账单：两条时间点挨得很近时只推一次。重复待办只走提醒指针，不走这条 */
private fun singleShotReminder(record: Record): Boolean =
    (record.type != RecordType.TODO || record.repeatRule == "NONE") &&
        remindersNearlySimultaneous(record.remindAt, record.occurAt)

/** 还款提醒两个时间点各提醒一次、各记各的：到还款时间（remindedRepay）、单独设的提醒时间（remindedRepayCustom）。
 *  两个都到点了（服务停过一阵，或两个时间设得一样）只发「已到还款时间」这一条，免得连发两条。 */
internal fun repayRemindersDue(record: Record, now: LocalDateTime): RepayRemindersDue {
    val due = !record.remindedRepay && record.repayAt?.let { !it.isAfter(now) } == true
    val custom = !record.remindedRepayCustom && record.repayRemindAt?.let { !it.isAfter(now) } == true
    return RepayRemindersDue(due = due, custom = custom && !due)
}
