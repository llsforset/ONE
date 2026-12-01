package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.entity.Record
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

    /** 每分钟扫描到期未提醒的未来账 → 推送 → 标记已提醒（防重复推送） */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    fun scanDueRecords() {
        val due = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("reminded", false)
                .isNotNull("remind_at")
                .le("remind_at", LocalDateTime.now())
        )
        if (due.isEmpty()) return
        log.info("扫描到 {} 条到期提醒", due.size)

        val personNames = personMapper.selectBatchIds(due.map { it.personId }).associate { it.id!! to it.name }
        val channelNames = channelMapper.selectBatchIds(due.map { it.channelId }).associate { it.id!! to it.name }
        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")

        for (record in due) {
            val member = memberMapper.selectById(record.memberId)
            if (member == null) {
                // 成员已不存在（理论上级联删除会带走账目），直接标记防止反复扫描
                record.reminded = true
                recordMapper.updateById(record)
                continue
            }
            val personName = personNames[record.personId] ?: "-"
            val channelName = channelNames[record.channelId] ?: "-"
            val dir = if (record.direction.name == "IN") "收入" else "支出"
            val title = "ONE 记账提醒"
            val content = "${personName} 经 ${channelName} 的${dir} ¥${record.amount.toPlainString()} 将于 ${record.occurAt?.format(fmt)} 到期"

            val delivered = pushService.sendToMember(member, title, content)
            if (delivered) {
                record.reminded = true
                recordMapper.updateById(record)
            }
        }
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
