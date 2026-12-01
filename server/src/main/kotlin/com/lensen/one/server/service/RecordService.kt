package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.entity.Direction
import com.lensen.one.server.entity.PersonVisibility
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.PersonVisibilityMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.security.SecurityUtils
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
    private val fileStorageService: FileStorageService,
) {
    /**
     * 记录类型与规则：
     * - BILL + 管理员：自带日期直接生效（APPROVED）
     * - BILL + 普通成员：截图必填，无日期（审批时管理员补），进入 PENDING
     * - TODO：任何人直接生效，永久保存（不参与保留期清理），同日历同提醒
     */
    fun create(req: RecordRequest): RecordView {
        val type = parseType(req.type)
        val person = requireVisiblePerson(req.personId)
        val channel = channelMapper.selectById(req.channelId)
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "渠道不存在")
        val direction = parseDirection(req.direction)
        val now = LocalDateTime.now()

        val record = Record().apply {
            memberId = SecurityUtils.memberId()
            this.type = type
            personId = person.id!!
            channelId = channel.id!!
            this.direction = direction
            amount = req.amount
            reminded = false
            remark = req.remark?.takeIf { it.isNotBlank() }
            imagePath = req.imagePath?.takeIf { it.isNotBlank() }
            imageMime = imagePath?.let { fileStorageService.mimeOf(it) }
        }

        when {
            type == RecordType.TODO -> {
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "待办需填写计划日期")
                record.occurAt = occurAt
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.status = null
            }
            SecurityUtils.isAdmin() -> {
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "管理员记账需填写发生日期")
                record.occurAt = occurAt
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.status = RecordStatus.APPROVED
                record.approvedBy = SecurityUtils.memberId()
                record.approvedAt = now
            }
            else -> {
                // 普通成员提交账单：截图必填，日期由管理员审批时补
                if (record.imagePath.isNullOrBlank()) {
                    throw ApiException(ErrorCode.BAD_REQUEST, "提交账单必须上传转账截图")
                }
                record.occurAt = null
                record.remindAt = null
                record.status = RecordStatus.PENDING
            }
        }

        recordMapper.insert(record)
        return toView(record, now)
    }

    /** 审批通过：管理员敲定日期（可顺带修正人物/渠道/金额/备注），生效进日历 */
    @Transactional
    fun approve(id: Long, req: ApproveRequest): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL) throw ApiException(ErrorCode.BAD_REQUEST, "待办无需审批")
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")

        val now = LocalDateTime.now()
        record.occurAt = req.occurAt
        req.personId?.let { record.personId = personMapper.selectById(it)?.id!! }
        req.channelId?.let { record.channelId = channelMapper.selectById(it)?.id!! }
        req.amount?.let { record.amount = it }
        req.remark?.takeIf { it.isNotBlank() }?.let { record.remark = it }
        record.status = RecordStatus.APPROVED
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

    /** 待审批列表（仅管理员：成员不能看到他人提交的单子） */
    fun pendingList(): List<RecordView> {
        requireAdmin()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>().eq("status", RecordStatus.PENDING.name).orderByDesc("created_at")
            ),
            LocalDateTime.now(),
        )
    }

    /** 我的提交（含待审批/驳回原因），成员查看自己的单子状态 */
    fun mine(): List<RecordView> =
        toViews(
            recordMapper.selectList(
                QueryWrapper<Record>().eq("member_id", SecurityUtils.memberId()).orderByDesc("created_at")
            ),
            LocalDateTime.now(),
        )

    /** 日历月视图：仅已生效记录（已通过账单 + 待办）；PENDING/REJECTED 无日期自然不进日历 */
    fun monthView(month: String): List<RecordView> {
        val ym = try {
            YearMonth.parse(month)
        } catch (_: DateTimeException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "月份格式应为 yyyy-MM")
        }
        val start = ym.atDay(1).atStartOfDay()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay()
        val records = recordMapper.selectList(
            QueryWrapper<Record>()
                .ge("occur_at", start)
                .lt("occur_at", end)
                .orderByAsc("occur_at")
                .orderByAsc("id")
        )
        return toViews(records, LocalDateTime.now())
    }

    /** 未来列表（未来账单 + 待办） */
    fun futureList(): List<RecordView> =
        toViews(
            recordMapper.selectList(
                QueryWrapper<Record>().gt("occur_at", LocalDateTime.now()).orderByAsc("occur_at")
            ),
            LocalDateTime.now(),
        )

    fun detail(id: Long): RecordView =
        toView(
            recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND),
            LocalDateTime.now(),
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
        // 连带删除截图文件（无痕迹）
        record.imagePath?.let { fileStorageService.delete(it) }
    }

    // ---------- 内部实现 ----------

    private fun parseType(raw: String): RecordType =
        try {
            RecordType.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "type 仅支持 BILL / TODO")
        }

    private fun parseDirection(raw: String): Direction =
        try {
            Direction.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "direction 仅支持 IN / OUT")
        }

    /** 成员只能选「全租户共享」或「分配给自己」的人物；管理员不受限 */
    private fun requireVisiblePerson(personId: Long) =
        personMapper.selectById(personId)?.also { person ->
            val principal = SecurityUtils.principal()
            if (principal.role != "ADMIN" && !person.visibleAll) {
                val visible = personVisibilityMapper.selectCount(
                    QueryWrapper<PersonVisibility>()
                        .eq("person_id", personId)
                        .eq("member_id", principal.memberId)
                ) ?: 0L
                if (visible == 0L) throw ApiException(ErrorCode.NOT_FOUND, "人物不存在")
            }
        } ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")

    private fun requireAdmin() {
        if (!SecurityUtils.isAdmin()) throw ApiException(ErrorCode.FORBIDDEN)
    }

    private fun toView(record: Record, now: LocalDateTime): RecordView =
        toViews(listOf(record), now).first()

    private fun toViews(records: List<Record>, now: LocalDateTime): List<RecordView> {
        if (records.isEmpty()) return emptyList()
        val personNames = personMapper.selectBatchIds(records.map { it.personId })
            .associate { it.id!! to it.name }
        val channelNames = channelMapper.selectBatchIds(records.map { it.channelId })
            .associate { it.id!! to it.name }
        val memberIds = records.flatMap { listOf(it.memberId, it.approvedBy) }.filterNotNull()
        val memberNames = memberMapper.selectBatchIds(memberIds)
            .associate { it.id!! to it.displayName }
        return records.map { r ->
            RecordView(
                id = r.id!!,
                type = r.type.name,
                status = r.status?.name,
                personId = r.personId,
                personName = personNames[r.personId] ?: "-",
                channelId = r.channelId,
                channelName = channelNames[r.channelId] ?: "-",
                direction = r.direction.name,
                amount = r.amount,
                occurAt = r.occurAt,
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
