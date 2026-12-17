package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordUpdateRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Message
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordMaterials
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.Repayment
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.entity.Role
import com.lensen.one.server.entity.Settlement
import com.lensen.one.server.entity.addedDirectly
import com.lensen.one.server.entity.materials
import com.lensen.one.server.entity.setMaterials
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.MessageMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.ReviewAssignmentMapper
import com.lensen.one.server.push.PushService
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.security.TenantContext
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.YearMonth

@Service
class RecordService(
    private val recordMapper: RecordMapper,
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val memberMapper: MemberMapper,
    private val messageMapper: MessageMapper,
    private val reviewAssignmentMapper: ReviewAssignmentMapper,
    private val fileStorageService: FileStorageService,
    private val payeeService: PayeeService,
    private val pushService: PushService,
    private val rateLimiter: LoginRateLimiter,
) {
    /**
     * 记一条：
     * - 提交审核（普通用户）：渠道 + 金额 + 转账时间（不填默认当前时刻），材料选填
     * - 直接添加（管理员）：关联人（已有账号或手写姓名）+ 渠道 + 金额 + 转账时间 + 还款时间，直接 APPROVED
     * - 报销单：报销事由 + 金额 + 日期，提交审核，通过后待结算
     */
    @Transactional
    fun create(req: RecordRequest): RecordView {
        val tenantId = SecurityUtils.principal().tenantId
        rateLimiter.checkWriteAllowed(SecurityUtils.memberId())
        val relatedMemberId = req.relatedMemberId
        val personName = req.personName?.trim().orEmpty()
        val type = parseType(req.type)
        if (type == RecordType.BILL) SecurityUtils.requireBillAccess()
        val now = LocalDateTime.now()
        val given = req.amount ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写金额")
        if (given.signum() <= 0) throw ApiException(ErrorCode.BAD_REQUEST, "金额必须大于 0")

        val rawMaterials = RecordMaterials.normalize(req.imagePaths).orEmpty()
        if (rawMaterials.size > RecordMaterials.MAX) {
            throw ApiException(ErrorCode.BAD_REQUEST, "材料最多 ${RecordMaterials.MAX} 张")
        }
        val materials = rawMaterials.map { path ->
            fileStorageService.requireUploadedFile(path, tenantId, MediaKind.IMAGE, "图片不存在，请重新上传")
        }

        val record = Record().apply {
            memberId = SecurityUtils.memberId()
            this.type = type
            this.amount = given
            this.reminded = false
            setMaterials(materials)
            imageMime = imagePath?.let { fileStorageService.mimeOf(it) }
            if (type == RecordType.BILL) payee = payeeService.normalize(req.payee)
        }

        when {
            type == RecordType.EXPENSE -> {
                if (req.title.isNullOrBlank()) throw ApiException(ErrorCode.BAD_REQUEST, "请填写报销事由")
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写日期")
                record.title = req.title.trim().take(120)
                record.occurAt = occurAt
                record.reminded = true
                record.remindedAtOccur = true
                record.status = RecordStatus.PENDING
            }
            relatedMemberId != null || personName.isNotEmpty() -> {
                requireAdmin()
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写转账时间")
                val repayAt = req.repayAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写还款时间")
                if (repayAt.isBefore(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "还款时间不能早于转账时间")
                record.personId = (if (relatedMemberId != null) accountPerson(relatedMemberId) else manualPerson(personName)).id
                record.channelId = requireChannel(req.channelId).id
                record.occurAt = occurAt
                record.repayAt = repayAt
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.remindedAtOccur = !occurAt.isAfter(now)
                record.repayRemindAt = req.repayRemindAt
                record.remindedRepay = !repayAt.isAfter(now)
                record.remindedRepayCustom = req.repayRemindAt?.let { !it.isAfter(now) } ?: true
                record.status = RecordStatus.APPROVED
                record.settlement = Settlement.UNSETTLED
                record.repayment = Repayment.UNPAID
                record.approvedBy = SecurityUtils.memberId()
                record.approvedAt = now
            }
            else -> {
                val occurAt = req.occurAt ?: now
                record.channelId = requireChannel(req.channelId).id
                record.personId = accountPerson(SecurityUtils.memberId()).id
                record.occurAt = occurAt
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.remindedAtOccur = !occurAt.isAfter(now)
                record.status = RecordStatus.PENDING
            }
        }

        record.tenantId = tenantId
        recordMapper.insert(record)
        // 仅已审核通过的账单写入公共收款方名单，避免未审核 PENDING 账单污染共享列表
        if (record.status == RecordStatus.APPROVED) {
            record.payee?.let { payeeService.touch(it) }
        }

        if (record.status == RecordStatus.PENDING) notifyReviewers(record)
        syncChanged(record)

        return toView(record, now)
    }

    /** 审批通过：管理员填写还款时间（必填），可修正转账时间、渠道、金额；并发安全（条件更新 status=PENDING） */
    @Transactional
    fun approve(id: Long, req: ApproveRequest): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")
        if (!canReview(record.memberId)) throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.EXPENSE) return approveExpense(record)

        val now = LocalDateTime.now()
        val repayAt = req.repayAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写还款时间")
        val channelId = req.channelId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择渠道")
        req.amount?.let {
            if (it.signum() <= 0) throw ApiException(ErrorCode.BAD_REQUEST, "金额必须大于 0")
            if (it > MAX_AMOUNT) throw ApiException(ErrorCode.BAD_REQUEST, "金额超出范围")
        }
        val person = when {
            req.personId != null -> requirePerson(req.personId)
            record.personId != null ->
                personMapper.selectById(record.personId) ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")
            else -> accountPerson(record.memberId)
        }
        val occurAt = req.occurAt ?: record.occurAt ?: now
        if (repayAt.isBefore(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "还款时间不能早于转账时间")

        val resolvedChannelId = requireChannel(channelId).id
        val newAmount = req.amount ?: record.amount
        val remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
        val remindedAtOccur = !occurAt.isAfter(now)
        val remindedRepay = !repayAt.isAfter(now)
        val remindedRepayCustom = req.repayRemindAt?.let { !it.isAfter(now) } ?: true
        val approver = SecurityUtils.memberId()

        // 原子条件更新：防止两管理员并发审批/驳回覆盖，同时显式写回可能为 null 的 remind_at / reject_reason
        val updated = recordMapper.update(
            null,
            UpdateWrapper<Record>()
                .eq("id", id)
                .eq("status", RecordStatus.PENDING.name)
                .set("person_id", person.id)
                .set("channel_id", resolvedChannelId)
                .set("occur_at", occurAt)
                .set("repay_at", repayAt)
                .set("amount", newAmount)
                .set("status", RecordStatus.APPROVED.name)
                .set("settlement", Settlement.UNSETTLED.name)
                .set("repayment", Repayment.UNPAID.name)
                .set("approved_by", approver)
                .set("approved_at", now)
                .set("reject_reason", null)
                .set("reminded", false)
                .set("reminded_at_occur", remindedAtOccur)
                .set("reminded_repay", remindedRepay)
                .set("reminded_repay_custom", remindedRepayCustom)
                .set("repay_remind_at", req.repayRemindAt)
                .set("remind_at", remindAt),
        )
        if (updated != 1) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")

        val fresh = recordMapper.selectById(id) ?: record
        fresh.payee?.let { payeeService.touch(it) }
        syncChanged(fresh)
        return toView(fresh, now)
    }

    /** 驳回：填写原因并记录审核人/时间；并发安全（条件更新 status=PENDING） */
    @Transactional
    fun reject(id: Long, reason: String): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")
        if (!canReview(record.memberId)) throw ApiException(ErrorCode.NOT_FOUND)

        val now = LocalDateTime.now()
        val trimmed = reason.trim().take(255)
        val updated = recordMapper.update(
            null,
            UpdateWrapper<Record>()
                .eq("id", id)
                .eq("status", RecordStatus.PENDING.name)
                .set("status", RecordStatus.REJECTED.name)
                .set("reject_reason", trimmed)
                .set("approved_by", SecurityUtils.memberId())
                .set("approved_at", now),
        )
        if (updated != 1) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")

        val fresh = recordMapper.selectById(id) ?: record
        syncChanged(fresh)
        return toView(fresh, now)
    }

    /**
     * 管理员修改已审核账单（账目详情页）：渠道、金额、转账/还款时间、结算状态、还款状态、材料、关联人、收款方。
     * 结算状态和还款状态完全独立，互不联动。
     */
    @Transactional
    fun update(id: Long, req: RecordUpdateRequest): RecordView {
        requireAdmin()
        val tenantId = SecurityUtils.principal().tenantId
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.EXPENSE) return updateExpense(record, req)
        if (record.type != RecordType.BILL) throw ApiException(ErrorCode.BAD_REQUEST, "仅账单可修改")
        SecurityUtils.requireBillAccess()
        if (record.status != RecordStatus.APPROVED) throw ApiException(ErrorCode.BAD_REQUEST, "仅已审核通过的账单可修改")

        val now = LocalDateTime.now()
        val oldOccur = record.occurAt ?: now
        val occurAt = req.occurAt ?: oldOccur
        val repayAt = req.repayAt ?: record.repayAt ?: occurAt
        if (repayAt.isBefore(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "还款时间不能早于转账时间")
        if (req.clearRepayRemind && req.repayRemindAt != null) throw ApiException(ErrorCode.BAD_REQUEST, "不能同时设置和清除还款提醒")
        req.amount?.let {
            if (it.signum() <= 0) throw ApiException(ErrorCode.BAD_REQUEST, "金额必须大于 0")
            if (it > MAX_AMOUNT) throw ApiException(ErrorCode.BAD_REQUEST, "金额超出范围")
        }
        val settlement = req.settlement?.let { raw ->
            try {
                Settlement.valueOf(raw.trim().uppercase())
            } catch (_: IllegalArgumentException) {
                throw ApiException(ErrorCode.BAD_REQUEST, "结算状态仅支持 SETTLED / UNSETTLED")
            }
        }
        val repayment = req.repayment?.let { raw ->
            try {
                Repayment.valueOf(raw.trim().uppercase())
            } catch (_: IllegalArgumentException) {
                throw ApiException(ErrorCode.BAD_REQUEST, "还款状态仅支持 REPAID / UNPAID")
            }
        }

        val oldMaterials = record.materials()
        val rawNewMaterials = RecordMaterials.normalize(req.imagePaths) ?: oldMaterials
        if (rawNewMaterials.size > RecordMaterials.MAX) {
            throw ApiException(ErrorCode.BAD_REQUEST, "材料最多 ${RecordMaterials.MAX} 张")
        }
        val newMaterials = rawNewMaterials.map { path ->
            if (path in oldMaterials) path
            else fileStorageService.requireUploadedFile(path, tenantId, MediaKind.IMAGE, "材料不存在，请重新上传")
        }

        val oldPersonId = record.personId
        val personMembers = changePerson(record, req)

        // 仅按本次变更的列执行 UpdateWrapper，避免整行 updateById 覆盖并发结算/还款修改或定时任务 reminded* 标记
        val wrap = UpdateWrapper<Record>().eq("id", record.id).eq("status", RecordStatus.APPROVED.name)
        var dirty = false
        if (record.personId != oldPersonId) {
            wrap.set("person_id", record.personId)
            dirty = true
        }
        req.channelId?.let {
            val resolved = requireChannel(it).id
            if (resolved != record.channelId) {
                wrap.set("channel_id", resolved)
                dirty = true
            }
        }
        req.amount?.let {
            if (it.compareTo(record.amount) != 0) {
                wrap.set("amount", it)
                dirty = true
            }
        }
        if (occurAt != oldOccur) {
            val customized = record.remindAt != null && record.remindAt != oldOccur
            val remindAt = if (customized) record.remindAt else occurAt.takeIf { it.isAfter(now) }
            if (remindAt != record.remindAt) {
                wrap.set("remind_at", remindAt).set("reminded", false)
            }
            wrap.set("reminded_at_occur", !occurAt.isAfter(now)).set("occur_at", occurAt)
            dirty = true
        }
        val oldRepayAt = record.repayAt
        val oldCustomRemind = record.repayRemindAt
        val repayRemindCleared = req.clearRepayRemind && oldCustomRemind != null
        val nextCustomRemind = when {
            repayRemindCleared -> null
            req.repayRemindAt != null -> req.repayRemindAt
            else -> oldCustomRemind
        }
        if (repayAt != oldRepayAt) {
            wrap.set("repay_at", repayAt).set("reminded_repay", !repayAt.isAfter(now))
            dirty = true
        }
        if (repayRemindCleared) {
            wrap.set("repay_remind_at", null).set("reminded_repay_custom", true)
            dirty = true
        } else if (nextCustomRemind != null && nextCustomRemind != oldCustomRemind) {
            wrap.set("repay_remind_at", nextCustomRemind).set("reminded_repay_custom", !nextCustomRemind.isAfter(now))
            dirty = true
        }
        settlement?.takeIf { it != record.settlement }?.let {
            wrap.set("settlement", it.name)
            dirty = true
        }
        repayment?.takeIf { it != record.repayment }?.let {
            wrap.set("repayment", it.name)
            dirty = true
        }

        val materialsChanged = newMaterials != oldMaterials
        if (materialsChanged) {
            record.setMaterials(newMaterials)
            record.imageMime = record.imagePath?.let { fileStorageService.mimeOf(it) }
            wrap.set("image_path", record.imagePath)
                .set("image_mime", record.imageMime)
                .set("image_paths", record.imagePaths)
            dirty = true
        }
        val nextPayee = if (req.payee != null) payeeService.normalize(req.payee) else record.payee
        if (req.payee != null && nextPayee != record.payee) {
            wrap.set("payee", nextPayee)
            dirty = true
        }
        if (dirty) {
            recordMapper.update(null, wrap)
        }
        if (req.payee != null && nextPayee != null) {
            payeeService.touch(nextPayee)
        }
        // 等事务真正提交后，再删除不再被任何记录引用的物理文件
        val removedFiles = oldMaterials.filter { it !in newMaterials }
        if (removedFiles.isNotEmpty()) {
            pushAfterCommit { deleteUnreferencedFiles(removedFiles) }
        }
        val fresh = if (dirty) (recordMapper.selectById(id) ?: record) else record
        if (dirty || personMembers.isNotEmpty()) {
            syncChanged(fresh, personMembers)
        }
        return toView(fresh, now, withPersonCount = true)
    }

    /** 待审核列表（仅管理员）：悬空指派给非在任管理员的视为未指派 */
    fun pendingList(): List<RecordView> {
        requireAdmin()
        val activeAdminIds = activeAdminIds(SecurityUtils.principal().tenantId)
        val assignments = reviewAssignmentMapper.selectList(QueryWrapper<ReviewAssignment>())
            .filter { it.adminId in activeAdminIds }
            .associate { it.memberId to it.adminId }
        val pending = recordMapper.selectList(
            QueryWrapper<Record>().eq("status", RecordStatus.PENDING.name).orderByDesc("created_at").last("LIMIT $LIST_LIMIT")
        )
        return toViews(pending.filter { canReview(it.memberId, assignments) }, now())
    }

    /** 已审核列表（仅管理员）：提交上来、审过的单子（通过 / 驳回），不含直接添加的单 */
    fun reviewedList(): List<RecordView> {
        requireAdmin()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .typesVisibleToMe()
                    .and { w -> w.eq("status", RecordStatus.APPROVED.name).or().eq("status", RecordStatus.REJECTED.name) }
                    .orderByDesc("approved_at")
                    .orderByDesc("created_at")
                    .last("LIMIT $LIST_LIMIT")
            ).filterNot { it.addedDirectly() },
            now(),
        )
    }

    /** 我的提交（含待审批/驳回原因） */
    fun mine(): List<RecordView> {
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .typesVisibleToMe()
                    .eq("member_id", SecurityUtils.memberId())
                    .orderByDesc("created_at")
                    .last("LIMIT $LIST_LIMIT")
            ),
            now(),
        )
    }

    private fun QueryWrapper<Record>.typesVisibleToMe(): QueryWrapper<Record> =
        if (!SecurityUtils.hasBillView()) eq("type", RecordType.EXPENSE.name)
        else and { w -> w.eq("type", RecordType.BILL.name).or().eq("type", RecordType.EXPENSE.name) }

    /** 日历月视图：已通过账单（转账日或还款日落在本月）+ 已通过的报销单 */
    fun monthView(month: String): List<RecordView> {
        val ym = try {
            YearMonth.parse(month)
        } catch (_: DateTimeException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "月份格式应为 yyyy-MM")
        }
        val start = ym.atDay(1).atStartOfDay()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay()
        val includeRepay = SecurityUtils.isAdmin()
        val bills = if (!SecurityUtils.hasBillView()) emptyList() else recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .ownBillsOnly()
                .and { w ->
                    if (includeRepay) {
                        w.and { q -> q.ge("occur_at", start).lt("occur_at", end) }
                            .or { q -> q.ge("repay_at", start).lt("repay_at", end) }
                    } else {
                        w.ge("occur_at", start).lt("occur_at", end)
                    }
                }
                .last("LIMIT $MONTH_LIMIT"),
        )
        val expenses = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.EXPENSE.name)
                .eq("status", RecordStatus.APPROVED.name)
                .ownExpensesOnly()
                .ge("occur_at", start)
                .lt("occur_at", end)
                .last("LIMIT $MONTH_LIMIT")
        )
        return toViews((bills + expenses).sortedWith(compareBy({ it.occurAt }, { it.id })), now())
    }

    /** 未来列表：未来账单 */
    fun futureList(): List<RecordView> {
        val now = LocalDateTime.now()
        val bills = if (!SecurityUtils.hasBillView()) emptyList() else recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .gt("occur_at", now)
                .ownBillsOnly()
                .last("LIMIT $LIST_LIMIT"),
        )
        return toViews(bills.sortedWith(compareBy({ it.occurAt }, { it.id })), now())
    }

    /** 账目总览用的全部已审核账单（不分月份） */
    fun allBills(): List<RecordView> {
        SecurityUtils.requireBillAccess()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", RecordType.BILL.name)
                    .eq("status", RecordStatus.APPROVED.name)
                    .ownBillsOnly()
                    .orderByDesc("occur_at")
                    .last("LIMIT $LIST_LIMIT")
            ),
            now(),
        )
    }

    /** 报销总览用的全部已通过报销单（不分月份） */
    fun allExpenses(): List<RecordView> {
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", RecordType.EXPENSE.name)
                    .eq("status", RecordStatus.APPROVED.name)
                    .ownExpensesOnly()
                    .orderByDesc("occur_at")
                    .last("LIMIT $LIST_LIMIT")
            ),
            now(),
        )
    }

    /** 记录详情（条目详情页，附带 personRecordCount 供管理员改关联人提示） */
    fun detail(id: Long): RecordView = toView(readable(id), now(), withPersonCount = true)

    fun readable(id: Long): Record {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (!SecurityUtils.isAdmin() && !isOwnRecord(record)) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        if (SecurityUtils.isAdmin() &&
            (record.type == RecordType.BILL || record.type == RecordType.EXPENSE) &&
            record.status == RecordStatus.PENDING &&
            record.memberId != SecurityUtils.memberId() &&
            !canReview(record.memberId)
        ) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        return record
    }

    /**
     * 删除记录：
     * - 管理员可删本租户内自己有权限看到的记录
     * - 普通成员仅允许删除自己提交的、且尚未审核通过（PENDING / REJECTED）的记录；已通过的正式财务记录仅管理员可删
     */
    @Transactional
    fun delete(id: Long) {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        val isAdmin = SecurityUtils.isAdmin()
        val me = SecurityUtils.memberId()
        if (!isAdmin && !isOwnRecord(record)) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (!isAdmin && record.memberId != me) {
            throw ApiException(ErrorCode.FORBIDDEN)
        }
        if (!isAdmin && record.status !in setOf(RecordStatus.PENDING, RecordStatus.REJECTED)) {
            throw ApiException(ErrorCode.FORBIDDEN, "已审核通过的记录仅管理员可删除")
        }
        if ((record.type == RecordType.BILL || record.type == RecordType.EXPENSE) &&
            record.status == RecordStatus.PENDING &&
            isAdmin && record.memberId != me && !canReview(record.memberId)
        ) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        if (isAdmin) {
            recordMapper.deleteById(id)
        } else {
            // 原子条件删除：防止与管理员并发 approve() 产生 TOCTOU 竞态
            val deleted = recordMapper.delete(
                QueryWrapper<Record>()
                    .eq("id", id)
                    .eq("member_id", me)
                    .`in`("status", listOf(RecordStatus.PENDING.name, RecordStatus.REJECTED.name)),
            )
            if (deleted != 1) throw ApiException(ErrorCode.FORBIDDEN, "已审核通过的记录仅管理员可删除")
        }
        val files = record.materials()
        if (files.isNotEmpty()) {
            pushAfterCommit { deleteUnreferencedFiles(files) }
        }
        syncChanged(record)
    }

    // ---------- 内部实现 ----------

    private fun deleteUnreferencedFiles(paths: List<String>) {
        // 跨租户核对引用（保护历史无前缀存量文件不被误删）
        TenantContext.runAsSystem {
            paths.distinct().forEach { path ->
                val usedByRecord = (recordMapper.selectCount(
                    QueryWrapper<Record>()
                        .eq("image_path", path)
                        .or()
                        .apply("FIND_IN_SET({0}, image_paths) > 0", path)
                ) ?: 0L) > 0L
                val usedByChat = (messageMapper.selectCount(
                    QueryWrapper<Message>().eq("image_path", path)
                ) ?: 0L) > 0L
                if (!usedByRecord && !usedByChat) {
                    fileStorageService.delete(path)
                }
            }
        }
    }

    private fun syncChanged(record: Record, extraMembers: List<Long> = emptyList()) {
        val tenantId = SecurityUtils.principal().tenantId
        val personMember = record.personId?.let { id -> personMapper.selectById(id)?.memberId }
        val related = (listOfNotNull(record.memberId, personMember) + extraMembers).distinct()
        pushAfterCommit { pushService.recordsChanged(tenantId, related) }
    }

    private fun changePerson(record: Record, req: RecordUpdateRequest): List<Long> {
        val useAccount = req.relatedMemberId != null
        val typedName = req.personName?.trim().orEmpty()
        if (!useAccount && typedName.isEmpty()) return emptyList()
        val source = record.personId?.let { personMapper.selectById(it) }
        val target: Person = when {
            useAccount -> accountPerson(req.relatedMemberId!!)
            else -> {
                // 手写姓名只复用同样为手写的人物（member_id IS NULL），避免成员改昵称后误把外部账单挂进已有账号
                val existing = personMapper.selectOne(
                    QueryWrapper<Person>().eq("name", typedName).isNull("member_id")
                )
                when {
                    existing != null -> {
                        if (existing.hidden) {
                            existing.hidden = false
                            personMapper.updateById(existing)
                        }
                        existing
                    }
                    source != null && source.memberId == null -> {
                        source.name = typedName.take(64)
                        source.hidden = false
                        try {
                            personMapper.updateById(source)
                        } catch (_: DuplicateKeyException) {
                            throw ApiException(ErrorCode.ALREADY_EXISTS, "该关联人名称已被使用")
                        }
                        return emptyList()
                    }
                    else -> manualPerson(typedName)
                }
            }
        }
        if (target.id == record.personId) return emptyList()
        record.personId?.let { old ->
            recordMapper.update(
                null,
                UpdateWrapper<Record>()
                    .eq("person_id", old)
                    .eq("type", RecordType.BILL.name)
                    .eq("status", RecordStatus.APPROVED.name)
                    .set("person_id", target.id),
            )
        }
        record.personId = target.id
        return listOfNotNull(source?.memberId, target.memberId)
    }

    private fun now(): LocalDateTime = LocalDateTime.now()

    private fun parseType(raw: String): RecordType =
        try {
            RecordType.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "type 仅支持 BILL / EXPENSE")
        }

    private fun requirePerson(personId: Long?) =
        personMapper.selectById(personId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择人物"))
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")

    private fun QueryWrapper<Record>.ownBillsOnly(): QueryWrapper<Record> {
        if (SecurityUtils.isAdmin()) return this
        val me = SecurityUtils.memberId()
        val personId = personMapper.selectOne(QueryWrapper<Person>().eq("member_id", me))?.id
        and { w ->
            w.eq("member_id", me)
            if (personId != null) w.or { q -> q.eq("person_id", personId) }
        }
        return this
    }

    private fun isOwnRecord(record: Record): Boolean {
        val me = SecurityUtils.memberId()
        if (record.memberId == me) return true
        val personId = record.personId ?: return false
        return personMapper.selectById(personId)?.memberId == me
    }

    private fun QueryWrapper<Record>.ownExpensesOnly(): QueryWrapper<Record> {
        if (SecurityUtils.isAdmin()) return this
        return eq("member_id", SecurityUtils.memberId())
    }

    private fun accountPerson(memberId: Long): Person {
        val member = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == SecurityUtils.principal().tenantId }
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "关联的账号不存在")
        personMapper.selectOne(QueryWrapper<Person>().eq("member_id", memberId))?.let { return it }

        val created = Person().apply {
            name = member.displayName.take(64)
            visibleAll = true
            createdBy = SecurityUtils.memberId()
            this.memberId = memberId
        }
        return try {
            personMapper.insert(created)
            created
        } catch (_: DuplicateKeyException) {
            personMapper.selectOne(QueryWrapper<Person>().eq("member_id", memberId))?.let { return it }
            val suffix = "（${member.username}）"
            created.name = member.displayName.take((64 - suffix.length).coerceAtLeast(1)) + suffix
            personMapper.insert(created)
            created
        }
    }

    private fun manualPerson(rawName: String): Person {
        val name = rawName.trim().take(64)
        if (name.isEmpty()) throw ApiException(ErrorCode.BAD_REQUEST, "请填写关联人")
        personMapper.selectOne(QueryWrapper<Person>().eq("name", name).isNull("member_id"))?.let {
            if (it.hidden) {
                it.hidden = false
                personMapper.updateById(it)
            }
            return it
        }
        val created = Person().apply {
            this.name = name
            visibleAll = true
            createdBy = SecurityUtils.memberId()
        }
        return try {
            personMapper.insert(created)
            created
        } catch (_: DuplicateKeyException) {
            personMapper.selectOne(QueryWrapper<Person>().eq("name", name).isNull("member_id"))
                ?: throw ApiException(ErrorCode.ALREADY_EXISTS, "该关联人名称与已有账号重名，请直接选择对应账号或换个名字")
        }
    }

    private fun requireChannel(channelId: Long?) =
        channelMapper.selectById(channelId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择渠道"))
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "渠道不存在")

    private fun notifyReviewers(record: Record) {
        val tenantId = record.tenantId ?: return
        val assignment = reviewAssignmentMapper.selectList(
            QueryWrapper<ReviewAssignment>().eq("member_id", record.memberId)
        ).firstOrNull()
        val admins = memberMapper.selectList(
            QueryWrapper<Member>()
                .eq("tenant_id", tenantId)
                .eq("role", Role.ADMIN.name)
        )
        val targets = assignment?.adminId
            ?.let { adminId -> admins.filter { it.id == adminId }.ifEmpty { admins } }
            ?: admins
        val submitterName = memberMapper.selectById(record.memberId)?.displayName ?: "#${record.memberId}"
        pushAfterCommit {
            targets.forEach { admin ->
                pushService.sendToMemberAsync(
                    admin,
                    "ONE 审核提醒",
                    if (record.type == RecordType.EXPENSE) {
                        "有新的报销单待您审核（提交人：$submitterName）"
                    } else {
                        "有新的账单提交待您审核（提交人：$submitterName）"
                    },
                )
            }
        }
    }

    private fun updateExpense(record: Record, req: RecordUpdateRequest): RecordView {
        if (record.status != RecordStatus.APPROVED) {
            throw ApiException(ErrorCode.BAD_REQUEST, "仅已审核通过的报销单可修改")
        }
        val settlement = req.settlement?.let { raw ->
            try {
                Settlement.valueOf(raw.trim().uppercase())
            } catch (_: IllegalArgumentException) {
                throw ApiException(ErrorCode.BAD_REQUEST, "结算状态仅支持 SETTLED / UNSETTLED")
            }
        }
        if (settlement != null && settlement != record.settlement) {
            recordMapper.update(
                null,
                UpdateWrapper<Record>()
                    .eq("id", record.id)
                    .eq("status", RecordStatus.APPROVED.name)
                    .set("settlement", settlement.name),
            )
            record.settlement = settlement
            syncChanged(record)
        }
        return toView(record, LocalDateTime.now())
    }

    private fun approveExpense(record: Record): RecordView {
        val now = LocalDateTime.now()
        val updated = recordMapper.update(
            null,
            UpdateWrapper<Record>()
                .eq("id", record.id)
                .eq("status", RecordStatus.PENDING.name)
                .set("status", RecordStatus.APPROVED.name)
                .set("settlement", Settlement.UNSETTLED.name)
                .set("approved_by", SecurityUtils.memberId())
                .set("approved_at", now)
                .set("reject_reason", null),
        )
        if (updated != 1) throw ApiException(ErrorCode.BAD_REQUEST, "该报销单不在待审批状态")
        val fresh = recordMapper.selectById(record.id) ?: record
        syncChanged(fresh)
        return toView(fresh, now)
    }

    private fun requireAdmin() {
        if (!SecurityUtils.isAdmin()) throw ApiException(ErrorCode.FORBIDDEN)
    }

    private fun activeAdminIds(tenantId: Long): Set<Long> =
        memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", Role.ADMIN.name)
        ).mapNotNull { it.id }.toSet()

    private fun canReview(submitterId: Long, assignments: Map<Long, Long>? = null): Boolean {
        val me = SecurityUtils.memberId()
        val assigned = if (assignments != null) {
            if (submitterId !in assignments) return true
            assignments[submitterId]
        } else {
            val raw = reviewAssignmentMapper.selectOne(
                QueryWrapper<ReviewAssignment>().eq("member_id", submitterId)
            )?.adminId ?: return true
            val admin = memberMapper.selectById(raw)
            // 被指派管理员若已不存在或已降级为普通成员，视为未指派，放开给全体在任管理员
            if (admin == null || admin.tenantId != SecurityUtils.principal().tenantId || admin.role != Role.ADMIN) {
                return true
            }
            raw
        }
        return assigned == null || assigned == me
    }

    private fun toView(record: Record, now: LocalDateTime, withPersonCount: Boolean = false): RecordView =
        toViews(listOf(record), now, withPersonCount).first()

    private fun toViews(records: List<Record>, now: LocalDateTime, withPersonCount: Boolean = false): List<RecordView> {
        if (records.isEmpty()) return emptyList()
        val personIds = records.mapNotNull { it.personId }.distinct()
        val channelIds = records.mapNotNull { it.channelId }.distinct()
        val persons = if (personIds.isEmpty()) emptyList() else personMapper.selectBatchIds(personIds)
        val personById = persons.associateBy { it.id!! }
        val channelNames = if (channelIds.isEmpty()) emptyMap() else
            channelMapper.selectBatchIds(channelIds).associate { it.id!! to it.name }
        val memberIds = (records.flatMap { listOf(it.memberId, it.approvedBy) } + persons.mapNotNull { it.memberId })
            .filterNotNull().distinct()
        val membersById = if (memberIds.isEmpty()) emptyMap() else memberMapper.selectBatchIds(memberIds)
            .associateBy { it.id!! }
        val memberNames = membersById.mapValues { it.value.displayName }
        val realNames = if (SecurityUtils.isAdmin()) {
            membersById.mapValues { it.value.realName?.takeIf { name -> name.isNotBlank() } }
        } else emptyMap()
        val personCounts = if (!withPersonCount || personIds.isEmpty()) emptyMap() else recordMapper.selectMaps(
            QueryWrapper<Record>()
                .select("person_id AS pid, COUNT(*) AS cnt")
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .`in`("person_id", personIds)
                .groupBy("person_id")
        ).mapNotNull { row ->
            (row["pid"] as? Number)?.toLong()?.let { it to ((row["cnt"] as? Number)?.toInt() ?: 0) }
        }.toMap()
        val showRepay = SecurityUtils.isAdmin()
        val showRealName = SecurityUtils.isAdmin()
        fun personName(personId: Long?): String {
            val person = personId?.let { personById[it] } ?: return "-"
            return person.memberId?.let { memberNames[it] } ?: person.name
        }
        return records.map { r ->
            RecordView(
                id = r.id!!,
                type = r.type.name,
                title = r.title,
                status = r.status?.name,
                settlement = if (showRepay || r.type == RecordType.EXPENSE) r.settlement?.name else null,
                repayment = if (showRepay) r.repayment?.name else null,
                personId = r.personId,
                personName = if (r.type == RecordType.EXPENSE) (r.title ?: "报销") else personName(r.personId),
                personRealName = if (showRealName) r.personId?.let { personById[it]?.memberId }?.let { realNames[it] } else null,
                personMemberId = r.personId?.let { personById[it]?.memberId },
                personRecordCount = r.personId?.let { personCounts[it] } ?: 0,
                channelId = r.channelId,
                channelName = r.channelId?.let { channelNames[it] } ?: "-",
                amount = r.amount,
                occurAt = r.occurAt,
                repayAt = if (showRepay) r.repayAt else null,
                repayRemindAt = if (showRepay) r.repayRemindAt else null,
                remindAt = r.remindAt,
                isFuture = r.occurAt?.isAfter(now) == true,
                remark = r.remark,
                payee = r.payee,
                rejectReason = r.rejectReason,
                imagePaths = r.materials(),
                submittedByMemberId = r.memberId,
                submittedByName = memberNames[r.memberId] ?: "-",
                submittedByRealName = if (showRealName) realNames[r.memberId] else null,
                approvedByName = r.approvedBy?.let { memberNames[it] },
                approvedByRealName = if (showRealName) r.approvedBy?.let { realNames[it] } else null,
                createdAt = r.createdAt ?: now,
            )
        }
    }

    private companion object {
        val MAX_AMOUNT = BigDecimal("99999999.99")
        const val LIST_LIMIT = 1000
        const val MONTH_LIMIT = 500
    }
}
