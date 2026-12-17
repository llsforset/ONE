package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Message
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.entity.Repayment
import com.lensen.one.server.entity.Role
import com.lensen.one.server.entity.Tenant
import com.lensen.one.server.entity.materials
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.MessageMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import com.lensen.one.server.mapper.RetentionConfigMapper
import com.lensen.one.server.mapper.TenantMapper
import com.lensen.one.server.push.PushService
import com.lensen.one.server.security.TenantContext
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 定时任务。线程无租户上下文 = 系统模式（租户插件自动跳过租户条件），
 * 因此这里可以跨租户扫描，但删除/更新必须自带精确条件，且写回标记只更新对应布尔列（绝不整行 updateById 覆盖并发修改）。
 */
@Component
class Jobs(
    private val recordMapper: RecordMapper,
    private val memberMapper: MemberMapper,
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val retentionConfigMapper: RetentionConfigMapper,
    private val tenantMapper: TenantMapper,
    private val messageMapper: MessageMapper,
    private val refreshTokenMapper: RefreshTokenMapper,
    private val fileStorageService: FileStorageService,
    private val pushService: PushService,
) {
    private val log = LoggerFactory.getLogger(Jobs::class.java)

    /** 每分钟扫描三类提醒：① remind_at；② occur_at；③ 账单还款提醒（到点 + 单独设的提醒时间） */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    fun scanDueRecords() = TenantContext.runAsSystem {
        scanDueRecordsInternal()
    }

    private fun scanDueRecordsInternal() {
        val now = LocalDateTime.now()
        val dueRemind = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("reminded", false)
                .isNotNull("remind_at")
                .le("remind_at", now)
                .eq("status", "APPROVED")
        )
        val dueOccur = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("reminded_at_occur", false)
                .isNotNull("occur_at")
                .le("occur_at", now)
                .eq("status", "APPROVED")
        )
        val dueRepay = recordMapper.selectList(repayDueRecords("reminded_repay", "repay_at", now))
        val dueRepayCustom = recordMapper.selectList(repayDueRecords("reminded_repay_custom", "repay_remind_at", now))
        if (dueRemind.isEmpty() && dueOccur.isEmpty() && dueRepay.isEmpty() && dueRepayCustom.isEmpty()) return
        log.info(
            "扫描到提醒：提醒时间 {} 条 / 转账时间 {} 条 / 还款时间 {} 条 / 单独设的还款提醒 {} 条",
            dueRemind.size, dueOccur.size, dueRepay.size, dueRepayCustom.size,
        )

        val all = (dueRemind + dueOccur + dueRepay + dueRepayCustom).associateBy { it.id!! }
        val personIds = all.values.mapNotNull { it.personId }.filter { it > 0 }.distinct()
        val persons = if (personIds.isEmpty()) emptyList() else personMapper.selectBatchIds(personIds)
        val channelIds = all.values.mapNotNull { it.channelId }.filter { it > 0 }.distinct()
        val channelNames = if (channelIds.isEmpty()) emptyMap()
            else channelMapper.selectBatchIds(channelIds).associate { it.id!! to it.name }

        val memberIds = (all.values.map { it.memberId } + persons.mapNotNull { it.memberId }).distinct()
        val membersById = if (memberIds.isEmpty()) emptyMap()
            else memberMapper.selectBatchIds(memberIds).associateBy { it.id!! }
        // 账号关联的人物取账号当前昵称（与 RecordService.toViews 一致）
        val personNames = persons.associate { p ->
            p.id!! to (p.memberId?.let { membersById[it]?.displayName } ?: p.name)
        }
        val adminsByTenant = all.values.mapNotNull { it.tenantId }.distinct().associateWith { tid ->
            memberMapper.selectList(QueryWrapper<Member>().eq("tenant_id", tid).eq("role", Role.ADMIN.name))
        }

        for (record in dueRemind) {
            runCatching {
                val r = all[record.id!!] ?: record
                val member = membersById[r.memberId]
                if (member == null || hidesBills(r, member)) {
                    markFlag(r.id!!, "reminded")
                    r.reminded = true
                    return@runCatching
                }
                if (remindersNearlySimultaneous(r.remindAt, r.occurAt) && r.remindedAtOccur && r.occurAt?.isAfter(now) != true) {
                    markFlag(r.id!!, "reminded")
                    r.reminded = true
                    return@runCatching
                }
                val content = describe(r, personNames, channelNames) + " · 到提醒时间了"
                if (pushService.sendToMember(member, "ONE 提醒", content)) {
                    val alsoMarkOccur = remindersNearlySimultaneous(r.remindAt, r.occurAt) && r.occurAt?.isAfter(now) != true
                    val wrap = UpdateWrapper<Record>().eq("id", r.id!!).eq("remind_at", r.remindAt).set("reminded", true)
                    if (alsoMarkOccur && r.occurAt != null) wrap.set("reminded_at_occur", true)
                    recordMapper.update(null, wrap)
                    r.reminded = true
                    if (alsoMarkOccur) r.remindedAtOccur = true
                }
            }.onFailure { log.warn("提醒发送异常 recordId={}: {}", record.id, it.message) }
        }

        for (record in dueOccur) {
            runCatching {
                val r = all[record.id!!] ?: record
                if (r.reminded && remindersNearlySimultaneous(r.remindAt, r.occurAt)) {
                    markFlag(r.id!!, "reminded_at_occur")
                    r.remindedAtOccur = true
                    return@runCatching
                }
                val member = membersById[r.memberId]
                if (member == null || hidesBills(r, member)) {
                    markFlag(r.id!!, "reminded_at_occur")
                    r.remindedAtOccur = true
                    return@runCatching
                }
                val content = describe(r, personNames, channelNames) + " · 已到计划时间"
                if (pushService.sendToMember(member, "ONE 到期", content)) {
                    val wrap = UpdateWrapper<Record>().eq("id", r.id!!).eq("occur_at", r.occurAt).set("reminded_at_occur", true)
                    recordMapper.update(null, wrap)
                    r.remindedAtOccur = true
                }
            }.onFailure { log.warn("到期提醒异常 recordId={}: {}", record.id, it.message) }
        }

        for (record in (dueRepay + dueRepayCustom).distinctBy { it.id }) {
            runCatching {
                val r = all[record.id!!] ?: record
                if (r.repayment == Repayment.REPAID) return@runCatching
                val flags = repayRemindersDue(r, now)
                if (!flags.due && !flags.custom) return@runCatching
                val tail = when {
                    flags.due -> " · 已到还款时间"
                    r.repayAt?.isAfter(now) == true -> " · 快到还款时间了"
                    else -> " · 已过还款时间，还没还款"
                }
                val content = describe(r, personNames, channelNames) + tail
                val admins = r.tenantId?.let { adminsByTenant[it] }.orEmpty()
                val approver = r.approvedBy?.let { id -> admins.firstOrNull { it.id == id } }
                val notifiees = if (approver != null) listOf(approver) else admins
                val delivered = notifiees.map { pushService.sendToMember(it, "ONE 还款提醒", content) }
                if (delivered.any { it }) {
                    val (markDue, markCustom) = repayFlagsToMark(r, flags, now)
                    val wrap = UpdateWrapper<Record>().eq("id", r.id!!)
                    if (markDue) wrap.eq("repay_at", r.repayAt).set("reminded_repay", true)
                    if (markCustom && r.repayRemindAt != null) wrap.eq("repay_remind_at", r.repayRemindAt).set("reminded_repay_custom", true)
                    if (markDue || markCustom) recordMapper.update(null, wrap)
                }
            }.onFailure { log.warn("还款提醒异常 recordId={}: {}", record.id, it.message) }
        }
    }

    private fun markFlag(id: Long, column: String) {
        recordMapper.update(null, UpdateWrapper<Record>().eq("id", id).set(column, true))
    }

    private fun repayDueRecords(flagColumn: String, timeColumn: String, now: LocalDateTime) = QueryWrapper<Record>()
        .eq(flagColumn, false)
        .eq("status", "APPROVED")
        .isNotNull(timeColumn)
        .le(timeColumn, now)
        .and { w -> w.isNull("repayment").or().ne("repayment", Repayment.REPAID.name) }

    private fun hidesBills(record: Record, member: Member): Boolean =
        record.type == RecordType.BILL && member.role != Role.ADMIN && member.simpleView

    private fun describe(
        record: Record,
        personNames: Map<Long, String>,
        channelNames: Map<Long, String>,
    ): String {
        if (record.type == RecordType.EXPENSE) {
            val title = record.title?.takeIf { it.isNotBlank() } ?: "报销"
            return "报销单（$title · ¥${record.amount.toPlainString()}）"
        }
        val person = record.personId?.let { personNames[it] } ?: "-"
        val channel = record.channelId?.let { channelNames[it] } ?: "-"
        val repay = record.repayAt?.let { "，还款 ${it.format(DAY_FMT)}" } ?: ""
        return "账单（$person · $channel · ¥${record.amount.toPlainString()}）转账 ${record.occurAt?.format(DAY_FMT)}$repay"
    }

    /**
     * 每小时清理：按各租户保留期硬删除所有超期终态记录（未保存过 retention_config 的租户按默认 3 个月）。
     * 分批条件删除（DELETE 再次校验 expiredBefore 防止期间被改回未结清），随后清理无引用物理文件与孤儿文件。
     */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 120_000)
    fun cleanupExpiredRecords() = TenantContext.runAsSystem {
        val monthsByTenant = retentionConfigMapper.selectList(QueryWrapper())
            .associate { it.tenantId!! to it.months }
        val tenantIds = tenantMapper.selectList(QueryWrapper<Tenant>().select("id")).mapNotNull { it.id }
        var deleted = 0L
        val filesToDelete = mutableListOf<String>()
        for (tid in tenantIds) {
            val months = monthsByTenant[tid] ?: RetentionService.DEFAULT_MONTHS
            val cutoff = LocalDateTime.now().minusMonths(months.toLong())
            for (i in 0 until MAX_BATCHES_PER_RUN) {
                val expired = recordMapper.selectList(
                    QueryWrapper<Record>()
                        .select("id", "image_path", "image_paths")
                        .eq("tenant_id", tid)
                        .expiredBefore(cutoff)
                        .last("LIMIT $DELETE_BATCH_SIZE")
                )
                if (expired.isEmpty()) break
                val ids = expired.mapNotNull { it.id }
                val n = recordMapper.delete(
                    QueryWrapper<Record>()
                        .`in`("id", ids)
                        .eq("tenant_id", tid)
                        .expiredBefore(cutoff)
                )
                deleted += n
                expired.forEach { filesToDelete += it.materials() }
                if (expired.size < DELETE_BATCH_SIZE) break
            }
        }
        val referenced = referencedFilePaths()
        filesToDelete.distinct().filter { it !in referenced }.forEach(fileStorageService::delete)
        if (deleted > 0) log.info("过期清理：删除 {} 条已完成/已驳回记录", deleted)

        val orphans = fileStorageService.deleteOrphans(referenced)
        if (orphans > 0) log.info("过期清理：删除 {} 个未使用的上传文件", orphans)
    }

    /** 聊天记录 3 个月硬清理（会话本身保留）；分批删除，先删库再删无引用物理文件 */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 180_000)
    fun cleanupChatMessages() = TenantContext.runAsSystem {
        val cutoff = LocalDateTime.now().minusMonths(3)
        var deleted = 0L
        val mediaPaths = mutableListOf<String>()
        for (i in 0 until MAX_BATCHES_PER_RUN) {
            val batch = messageMapper.selectList(
                QueryWrapper<Message>()
                    .select("id", "image_path")
                    .lt("created_at", cutoff)
                    .last("LIMIT $DELETE_BATCH_SIZE")
            )
            if (batch.isEmpty()) break
            val ids = batch.mapNotNull { it.id }
            mediaPaths += batch.mapNotNull { it.imagePath?.takeIf(String::isNotBlank) }
            deleted += messageMapper.delete(QueryWrapper<Message>().`in`("id", ids).lt("created_at", cutoff))
            if (batch.size < DELETE_BATCH_SIZE) break
        }
        if (mediaPaths.isNotEmpty()) {
            val stillReferenced = referencedFilePaths()
            mediaPaths.distinct().filter { it !in stillReferenced }.forEach(fileStorageService::delete)
        }
        if (deleted > 0) log.info("聊天记录清理：删除 {} 条消息", deleted)
    }

    /** 每日清理已过期的刷新令牌，防止 refresh_token 表无限膨胀 */
    @Scheduled(fixedDelay = 86_400_000, initialDelay = 300_000)
    fun cleanupExpiredRefreshTokens() = TenantContext.runAsSystem {
        val deleted = refreshTokenMapper.delete(
            QueryWrapper<RefreshToken>().lt("expires_at", LocalDateTime.now())
        )
        if (deleted > 0) log.info("令牌清理：删除 {} 条过期刷新令牌", deleted)
    }

    private fun referencedFilePaths(): Set<String> = (
        recordMapper.selectObjs<String>(
            QueryWrapper<Record>().select("image_path").isNotNull("image_path")
        ) + recordMapper.selectObjs<String>(
            QueryWrapper<Record>().select("image_paths").isNotNull("image_paths")
        ).flatMap { it.split(',') } + messageMapper.selectObjs<String>(
            QueryWrapper<Message>().select("image_path").isNotNull("image_path")
        )
    ).map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    private companion object {
        val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
        const val DELETE_BATCH_SIZE = 500
        const val MAX_BATCHES_PER_RUN = 50
    }
}

internal data class RepayRemindersDue(
    val due: Boolean,
    val custom: Boolean,
)

internal fun remindersNearlySimultaneous(remindAt: LocalDateTime?, occurAt: LocalDateTime?): Boolean {
    if (remindAt == null || occurAt == null) return false
    return Duration.between(remindAt, occurAt).abs() <= Duration.ofMinutes(1)
}

internal fun repayRemindersDue(record: Record, now: LocalDateTime): RepayRemindersDue {
    val due = !record.remindedRepay && record.repayAt?.let { !it.isAfter(now) } == true
    val custom = !record.remindedRepayCustom && record.repayRemindAt?.let { !it.isAfter(now) } == true
    return RepayRemindersDue(due = due, custom = custom && !due)
}

/** 根据这次发出的还款提醒，判断哪些标记应该置 true（推后到还款时间之后的单独提醒不得在还款日被提前吞掉） */
internal fun repayFlagsToMark(record: Record, flags: RepayRemindersDue, now: LocalDateTime): Pair<Boolean, Boolean> {
    val customAlsoDue = record.repayRemindAt?.let { !it.isAfter(now) } == true
    return flags.due to (flags.custom || (flags.due && customAlsoDue))
}
