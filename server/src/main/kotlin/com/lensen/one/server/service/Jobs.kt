package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.Settlement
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
     *  ③ 按单独设置的还款提醒时间（repay_remind_at）触发，没设就到还款时间再提醒。 */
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
        // ③ 账单还款提醒到点
        val dueRepay = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("reminded_repay", false)
                .eq("status", "APPROVED")
                .isNotNull("repay_at")
                .apply("COALESCE(repay_remind_at, repay_at) <= {0}", now)
        )
        if (dueRemind.isEmpty() && dueOccur.isEmpty() && dueRepay.isEmpty()) return
        log.info(
            "扫描到提醒：提醒时间 {} 条 / 计划时间 {} 条 / 还款时间 {} 条",
            dueRemind.size, dueOccur.size, dueRepay.size,
        )

        val allIds = (dueRemind + dueOccur + dueRepay).map { it.id!! }.distinct()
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
            val title = "ONE 提醒"
            val content = describe(r, personNames, channelNames, fmt) + " · 到提醒时间了"
            if (pushService.sendToMember(member, title, content)) {
                r.reminded = true
                recordMapper.updateById(r)
            }
        }

        for (record in dueOccur) {
            val r = all[record.id!!] ?: record
            // remind_at 提醒与计划时间提醒若几乎同时到点，只推一次（避免重复打扰）
            val remindJustFired = r.remindAt != null && !r.reminded &&
                !r.remindAt!!.isBefore(now.minusMinutes(1))
            val member = memberMapper.selectById(r.memberId)
            if (member == null) {
                r.remindedAtOccur = true
                recordMapper.updateById(r)
                continue
            }
            if (remindJustFired) {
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

        for (record in dueRepay) {
            val r = all[record.id!!] ?: record
            // 已结算的账单到还款时间不再提醒
            if (r.settlement == Settlement.SETTLED) {
                r.remindedRepay = true
                recordMapper.updateById(r)
                continue
            }
            val title = "ONE 还款提醒"
            // 单独设的提醒可能早于还款时间：提前提醒和到点提醒措辞分开
            val due = r.repayAt?.let { !it.isAfter(now) } == true
            val content = describe(r, personNames, channelNames, fmt) + if (due) " · 已到还款时间" else " · 快到还款时间了"
            if (repaymentNotifiees(r).any { pushService.sendToMember(it, title, content) }) {
                r.remindedRepay = true
                recordMapper.updateById(r)
            }
        }
    }

    /** 还款提醒只发给管理员（还款时间是管理员填的，成员端不展示）：优先审批人，没有则发给本租户全部管理员 */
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
        val repay = record.repayAt?.let { "，还款 ${it.format(fmt)}" } ?: ""
        return "$what（$person · $channel · ¥${record.amount.toPlainString()}）$whenLabel ${record.occurAt?.format(fmt)}$repay"
    }

    /** 每小时清理：按各租户保留期硬删除过期「账单」（待办 TODO 永久保存，不清理）。
     *  已生效账单按发生日期过期；待审批/被驳回（无日期）按创建时间过期——痕迹一并清除。 */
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
                    .and { w -> w.lt("occur_at", cutoff).or().lt("created_at", cutoff) }
            )
            if (expired.isEmpty()) continue
            // 截图文件连带物理删除
            expired.forEach { it.imagePath?.let(fileStorageService::delete) }
            deleted += recordMapper.deleteByIds(expired.map { it.id!! })
        }
        if (deleted > 0) log.info("过期清理：删除 {} 条账单", deleted)

        // 选了材料却没保存表单的上传文件没有任何账目引用，没人删它，一起清掉
        val referenced = recordMapper.selectObjs<String>(
            QueryWrapper<Record>().select("image_path").isNotNull("image_path")
        ).toSet()
        val orphans = fileStorageService.deleteOrphans(referenced)
        if (orphans > 0) log.info("过期清理：删除 {} 个未使用的上传文件", orphans)
    }

    /** 聊天记录 3 个月硬清理（会话本身保留）；客户端每次从服务端拉取，本地随服务器同步消失 */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 180_000)
    fun cleanupChatMessages() {
        val cutoff = LocalDateTime.now().minusMonths(3)
        val deleted = messageMapper.delete(
            QueryWrapper<com.lensen.one.server.entity.Message>().lt("created_at", cutoff)
        )
        if (deleted > 0) log.info("聊天记录清理：删除 {} 条消息", deleted)
    }
}
