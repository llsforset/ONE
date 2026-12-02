package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.Settlement
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.PersonVisibilityMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.ReviewAssignmentMapper
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.push.PushService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.YearMonth

@Service
class RecordService(
    private val recordMapper: RecordMapper,
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val memberMapper: MemberMapper,
    private val personVisibilityMapper: PersonVisibilityMapper,
    private val reviewAssignmentMapper: ReviewAssignmentMapper,
    private val fileStorageService: FileStorageService,
    private val pushService: PushService,
) {
    /**
     * V1.1 规则：
     * - BILL + 普通成员：金额 + 截图（人物/渠道/日期都不填），PENDING，待管理员审批
     * - BILL + 管理员：金额 + 日期 + 人物 + 渠道（花呗/信用卡），直接 APPROVED
     * - TODO：日期 + 事项描述，仅自己可见，永久保存
     */
    fun create(req: RecordRequest): RecordView {
        val type = parseType(req.type)
        val now = LocalDateTime.now()
        // 金额：账单必填；待办可空（按 0 存档）
        val amount = if (type == RecordType.TODO) {
            req.amount ?: java.math.BigDecimal.ZERO
        } else {
            req.amount ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写金额")
        }

        val record = Record().apply {
            memberId = SecurityUtils.memberId()
            this.type = type
            this.amount = amount
            reminded = false
            imagePath = req.imagePath?.takeIf { it.isNotBlank() }
            imageMime = imagePath?.let { fileStorageService.mimeOf(it) }
            remark = req.remark?.takeIf { it.isNotBlank() }
        }

        when {
            type == RecordType.TODO -> {
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "待办需填写计划日期")
                if (req.title.isNullOrBlank()) throw ApiException(ErrorCode.BAD_REQUEST, "待办需填写名称")
                record.title = req.title.trim().take(120)
                record.occurAt = occurAt
                // 跨天：结束时间不早于计划时间
                record.endAt = req.endAt?.takeIf { it.isAfter(occurAt) }
                // 提醒时间可独立设置；不填则默认计划时间
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.status = null
            }
            SecurityUtils.isAdmin() -> {
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "管理员记账需填写发生日期")
                record.personId = requirePerson(req.personId).id
                record.channelId = requireChannel(req.channelId).id
                record.occurAt = occurAt
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.status = RecordStatus.APPROVED
                record.approvedBy = SecurityUtils.memberId()
                record.approvedAt = now
            }
            else -> {
                if (record.imagePath.isNullOrBlank()) {
                    throw ApiException(ErrorCode.BAD_REQUEST, "提交账单必须上传转账截图")
                }
                // 成员选定渠道（花呗/信用卡）；人物与日期由管理员审批时确定
                record.channelId = requireChannel(req.channelId).id
                record.personId = null
                record.occurAt = null
                record.remindAt = null
                record.status = RecordStatus.PENDING
            }
        }

        recordMapper.insert(record)

        // 成员提交待审核 → 通知对应的审核管理员（未指派则通知全部管理员）；真推送在阶段3接入
        if (record.status == RecordStatus.PENDING) notifyReviewers(record)

        return toView(record, now)
    }

    /** 审批通过：管理员敲定日期 + 人物 + 渠道（可修正金额），生效进日历 */
    @Transactional
    fun approve(id: Long, req: ApproveRequest): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL) throw ApiException(ErrorCode.BAD_REQUEST, "待办无需审批")
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")

        val now = LocalDateTime.now()
        record.personId = requirePerson(req.personId).id
        record.channelId = requireChannel(req.channelId).id
        record.occurAt = req.occurAt
        req.amount?.let { record.amount = it }
        record.status = RecordStatus.APPROVED
        record.settlement = Settlement.UNSETTLED
        record.approvedBy = SecurityUtils.memberId()
        record.approvedAt = now
        record.rejectReason = null
        record.reminded = false
        record.remindAt = if (req.occurAt.isAfter(now)) (req.remindAt ?: req.occurAt) else null
        recordMapper.updateById(record)
        return toView(record, now)
    }

    /** 驳回：填写原因，提交人在「我的提交」可见并可重新提交 */
    @Transactional
    fun reject(id: Long, reason: String): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL) throw ApiException(ErrorCode.BAD_REQUEST, "待办无需审批")
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")

        record.status = RecordStatus.REJECTED
        record.rejectReason = reason.trim().take(255)
        recordMapper.updateById(record)
        return toView(record, LocalDateTime.now())
    }

    /** 结算状态切换（仅管理员，仅已审核账单） */
    @Transactional
    fun setSettlement(id: Long, settled: Boolean): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.status != RecordStatus.APPROVED) {
            throw ApiException(ErrorCode.BAD_REQUEST, "仅已审核通过的账单可标记结算")
        }
        record.settlement = if (settled) Settlement.SETTLED else Settlement.UNSETTLED
        recordMapper.updateById(record)
        return toView(record, now())
    }

    /**
     * 待审核列表（仅管理员）。
     * 可见性：被指派成员的提交只有其对应审核管理员可见；未指派成员的提交所有管理员可见。
     */
    fun pendingList(): List<RecordView> {
        requireAdmin()
        val me = SecurityUtils.memberId()
        val assignments = reviewAssignmentMapper.selectList(QueryWrapper<ReviewAssignment>())
            .associate { it.memberId to it.adminId }
        val pending = recordMapper.selectList(
            QueryWrapper<Record>().eq("status", RecordStatus.PENDING.name).orderByDesc("created_at")
        )
        return toViews(pending.filter { assignments[it.memberId] == null || assignments[it.memberId] == me }, now())
    }

    /** 已审核列表（仅管理员）：通过/驳回的项，所有管理员可见 */
    fun reviewedList(): List<RecordView> {
        requireAdmin()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", RecordType.BILL.name)
                    .and { w -> w.eq("status", RecordStatus.APPROVED.name).or().eq("status", RecordStatus.REJECTED.name) }
                    .orderByDesc("approved_at")
            ),
            now(),
        )
    }

    /** 我的提交（含待审批/驳回原因），成员查看自己的单子状态；管理员也可见自己的 */
    fun mine(): List<RecordView> =
        toViews(
            recordMapper.selectList(
                QueryWrapper<Record>().eq("member_id", SecurityUtils.memberId()).orderByDesc("created_at")
            ),
            now(),
        )

    /** 日历月视图：已通过账单（租户内） + 自己的待办（私有待办） */
    fun monthView(month: String): List<RecordView> {
        val ym = try {
            YearMonth.parse(month)
        } catch (_: DateTimeException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "月份格式应为 yyyy-MM")
        }
        val start = ym.atDay(1).atStartOfDay()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay()
        val me = SecurityUtils.memberId()
        val bills = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .ge("occur_at", start)
                .lt("occur_at", end)
        )
        // 待办：跨天待办只要与本月有交集就返回（occur_at < 月末 AND (end_at 为空时 occur_at >= 月初 OR end_at >= 月初)）
        val todos = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.TODO.name)
                .eq("member_id", me)
                .lt("occur_at", end)
                .and { w ->
                    w.and { q -> q.isNull("end_at").ge("occur_at", start) }
                        .or { q -> q.ge("end_at", start) }
                }
        )
        return toViews((bills + todos).sortedWith(compareBy({ it.occurAt }, { it.id })), now())
    }

    /** 未来列表：未来账单（租户内已通过） + 自己的待办 */
    fun futureList(): List<RecordView> {
        val now = LocalDateTime.now()
        val me = SecurityUtils.memberId()
        val bills = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .gt("occur_at", now)
        )
        val todos = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.TODO.name)
                .eq("member_id", me)
                .and { w ->
                    w.gt("end_at", now)
                        .or { q -> q.isNull("end_at").gt("occur_at", now) }
                }
        )
        return toViews((bills + todos).sortedWith(compareBy({ it.occurAt }, { it.id })), now)
    }

    fun detail(id: Long): RecordView =
        toView(
            recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND),
            now(),
        )

    /** 校验归属后返回账目实体（图片下载用） */
    fun getEntity(id: Long): Record =
        recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)

    fun delete(id: Long) {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        // 跨租户访问已被租户插件拦截（查不到即 404）；这里再校验「创建者本人或管理员」
        if (record.memberId != SecurityUtils.memberId() && !SecurityUtils.isAdmin()) {
            throw ApiException(ErrorCode.FORBIDDEN)
        }
        recordMapper.deleteById(id)
        record.imagePath?.let { fileStorageService.delete(it) }
    }

    // ---------- 内部实现 ----------

    private fun now(): LocalDateTime = LocalDateTime.now()

    private fun parseType(raw: String): RecordType =
        try {
            RecordType.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "type 仅支持 BILL / TODO")
        }

    /** 管理员可指定任意租户内人物；成员提交不走人物 */
    private fun requirePerson(personId: Long?) =
        personMapper.selectById(personId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择人物"))
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")

    private fun requireChannel(channelId: Long?) =
        channelMapper.selectById(channelId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择渠道"))
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "渠道不存在")

    /** 提交待审核时通知审核管理员（未指派 → 全部管理员） */
    private fun notifyReviewers(record: Record) {
        val tenantId = record.tenantId ?: return
        val assignment = reviewAssignmentMapper.selectList(
            QueryWrapper<ReviewAssignment>().eq("member_id", record.memberId)
        ).firstOrNull()
        val admins = memberMapper.selectList(
            QueryWrapper<com.lensen.one.server.entity.Member>()
                .eq("tenant_id", tenantId)
                .eq("role", "ADMIN")
        )
        val targets = assignment?.adminId
            ?.let { adminId -> admins.filter { it.id == adminId }.ifEmpty { admins } }
            ?: admins
        targets.forEach { admin ->
            pushService.sendToMember(
                admin,
                "ONE 审核提醒",
                "有新的账单提交待您审核（提交人 #${record.memberId}）",
            )
        }
    }

    private fun requireAdmin() {
        if (!SecurityUtils.isAdmin()) throw ApiException(ErrorCode.FORBIDDEN)
    }

    private fun toView(record: Record, now: LocalDateTime): RecordView =
        toViews(listOf(record), now).first()

    private fun toViews(records: List<Record>, now: LocalDateTime): List<RecordView> {
        if (records.isEmpty()) return emptyList()
        // 隐私规则：渠道由管理员审批时选定，普通成员（含提交人自己）不可见
        val viewerIsAdmin = SecurityUtils.isAdmin()
        val personIds = records.mapNotNull { it.personId }
        val channelIds = records.mapNotNull { it.channelId }
        val personNames = if (personIds.isEmpty()) emptyMap() else
            personMapper.selectBatchIds(personIds).associate { it.id!! to it.name }
        val channelNames = if (channelIds.isEmpty()) emptyMap() else
            channelMapper.selectBatchIds(channelIds).associate { it.id!! to it.name }
        val memberIds = records.flatMap { listOf(it.memberId, it.approvedBy) }.filterNotNull()
        val memberNames = memberMapper.selectBatchIds(memberIds)
            .associate { it.id!! to it.displayName }
        return records.map { r ->
            RecordView(
                id = r.id!!,
                type = r.type.name,
                title = r.title,
                status = r.status?.name,
                settlement = r.settlement?.name,
                personId = r.personId,
                personName = r.personId?.let { personNames[it] } ?: "-",
                channelId = if (viewerIsAdmin) r.channelId else null,
                channelName = if (viewerIsAdmin) (r.channelId?.let { channelNames[it] } ?: "-") else "",
                amount = r.amount,
                occurAt = r.occurAt,
                endAt = r.endAt,
                remindAt = r.remindAt,
                isFuture = r.occurAt?.isAfter(now) == true,
                remark = r.remark,
                rejectReason = r.rejectReason,
                imagePath = r.imagePath,
                submittedByMemberId = r.memberId,
                submittedByName = memberNames[r.memberId] ?: "-",
                approvedByName = r.approvedBy?.let { memberNames[it] },
                createdAt = r.createdAt ?: now,
            )
        }
    }
}
