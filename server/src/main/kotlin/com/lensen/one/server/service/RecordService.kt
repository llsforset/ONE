package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordUpdateRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.Settlement
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.ReviewAssignmentMapper
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.push.PushService
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.file.Files
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.YearMonth

@Service
class RecordService(
    private val recordMapper: RecordMapper,
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val memberMapper: MemberMapper,
    private val reviewAssignmentMapper: ReviewAssignmentMapper,
    private val fileStorageService: FileStorageService,
    private val pushService: PushService,
) {
    /**
     * 账单：
     * - 提交审核（普通用户）：渠道 + 金额 + 转账时间（不填默认当前时刻），截图选填；
     *   这笔账自动归属提交人的账号，还款时间由管理员审批时填写
     * - 直接添加（管理员）：关联人（已有账号或手写姓名）+ 渠道 + 金额 + 转账时间 + 还款时间，直接 APPROVED
     * - TODO：名称 + 描述 + 日期，仅自己可见，永久保存
     */
    @Transactional
    fun create(req: RecordRequest): RecordView {
        val relatedMemberId = req.relatedMemberId
        val personName = req.personName?.trim().orEmpty()
        val type = parseType(req.type)
        val now = LocalDateTime.now()
        // 金额：账单必填且大于 0；待办不填（按 0 存档，早期 App 会传 0）
        val amount = if (type == RecordType.TODO) {
            req.amount?.takeIf { it.signum() > 0 } ?: java.math.BigDecimal.ZERO
        } else {
            val given = req.amount ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写金额")
            if (given.signum() <= 0) throw ApiException(ErrorCode.BAD_REQUEST, "金额必须大于 0")
            given
        }

        // 材料：必须是上传过且还在的文件（选了又没保存的上传会被定时清理掉）
        val material = req.imagePath?.trim()?.takeIf { it.isNotEmpty() }
        if (material != null && !Files.exists(fileStorageService.open(material))) {
            throw ApiException(ErrorCode.BAD_REQUEST, "图片不存在，请重新上传")
        }

        val record = Record().apply {
            memberId = SecurityUtils.memberId()
            this.type = type
            this.amount = amount
            reminded = false
            imagePath = material
            imageMime = material?.let { fileStorageService.mimeOf(it) }
            remark = req.remark?.takeIf { it.isNotBlank() }
            if (type == RecordType.TODO) note = req.note?.trim()?.takeIf { it.isNotEmpty() }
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
                // 时间点已经过去的不再提醒（补录的历史待办不该下一分钟就弹"已到期"）
                record.remindedAtOccur = !occurAt.isAfter(now)
                record.status = null
            }
            relatedMemberId != null || personName.isNotEmpty() -> {
                // 直接添加：仅管理员；关联人、渠道、转账时间、还款时间必填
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
                // 还款提醒：没单独设时间就到还款时间再提醒
                record.repayRemindAt = req.repayRemindAt
                record.remindedRepay = !(req.repayRemindAt ?: repayAt).isAfter(now)
                record.status = RecordStatus.APPROVED
                record.settlement = Settlement.UNSETTLED
                record.approvedBy = SecurityUtils.memberId()
                record.approvedAt = now
            }
            else -> {
                // 提交审核：渠道由提交人选定；人物自动绑定提交人的账号；转账时间不填默认当前时刻；
                // 还款时间不由提交人填写（带了也忽略），由管理员审批时填
                val occurAt = req.occurAt ?: now
                record.channelId = requireChannel(req.channelId).id
                record.personId = accountPerson(SecurityUtils.memberId()).id
                record.occurAt = occurAt
                record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                record.remindedAtOccur = !occurAt.isAfter(now)
                record.status = RecordStatus.PENDING
            }
        }

        recordMapper.insert(record)

        // 成员提交待审核 → 通知对应的审核管理员（未指派则通知全部管理员）；真推送在阶段3接入
        if (record.status == RecordStatus.PENDING) notifyReviewers(record)

        return toView(record, now)
    }

    /** 审批通过：管理员填写还款时间（必填），可修正转账时间、渠道、金额；人物沿用提交时绑定的账号 */
    @Transactional
    fun approve(id: Long, req: ApproveRequest): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL) throw ApiException(ErrorCode.BAD_REQUEST, "待办无需审批")
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")

        val now = LocalDateTime.now()
        // 人物：沿用提交时绑定的账号；早期没有人物的提交按提交人账号补上；显式指定时以指定为准
        val person = when {
            req.personId != null -> requirePerson(req.personId)
            record.personId != null ->
                personMapper.selectById(record.personId) ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")
            else -> accountPerson(record.memberId)
        }
        // 转账时间：沿用提交时的值，没有则取当前时刻
        val occurAt = req.occurAt ?: record.occurAt ?: now
        if (req.repayAt.isBefore(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "还款时间不能早于转账时间")
        record.personId = person.id
        record.channelId = requireChannel(req.channelId).id
        record.occurAt = occurAt
        record.repayAt = req.repayAt
        req.amount?.let { record.amount = it }
        record.status = RecordStatus.APPROVED
        record.settlement = Settlement.UNSETTLED
        record.approvedBy = SecurityUtils.memberId()
        record.approvedAt = now
        record.rejectReason = null
        record.reminded = false
        // 时间点已经过去的不再提醒（补录的历史转账不该审批完下一分钟就弹"已到期"）
        record.remindedAtOccur = !occurAt.isAfter(now)
        record.remindedRepay = !(req.repayRemindAt ?: req.repayAt).isAfter(now)
        record.repayRemindAt = req.repayRemindAt
        record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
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
     * 管理员修改已审核账单（账目详情页）：渠道、金额、转账/还款时间、结算状态、材料，不传的保持不变。
     * 时间改动后重算提醒：默认跟随转账时间的提醒一起挪，已经过去的时间点不再提醒。
     */
    @Transactional
    fun update(id: Long, req: RecordUpdateRequest): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL) throw ApiException(ErrorCode.BAD_REQUEST, "仅账单可修改")
        if (record.status != RecordStatus.APPROVED) throw ApiException(ErrorCode.BAD_REQUEST, "仅已审核通过的账单可修改")

        val now = LocalDateTime.now()
        val oldOccur = record.occurAt ?: now
        val occurAt = req.occurAt ?: oldOccur
        val repayAt = req.repayAt ?: record.repayAt ?: occurAt
        if (repayAt.isBefore(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "还款时间不能早于转账时间")
        if (req.clearRepayRemind && req.repayRemindAt != null) throw ApiException(ErrorCode.BAD_REQUEST, "不能同时设置和清除还款提醒")
        req.amount?.let {
            if (it.signum() <= 0) throw ApiException(ErrorCode.BAD_REQUEST, "金额必须大于 0")
        }
        val settlement = req.settlement?.let { raw ->
            try {
                Settlement.valueOf(raw.trim().uppercase())
            } catch (_: IllegalArgumentException) {
                throw ApiException(ErrorCode.BAD_REQUEST, "结算状态仅支持 SETTLED / UNSETTLED")
            }
        }
        val newImage = req.imagePath?.trim()?.takeIf { it.isNotEmpty() }
        if (newImage != null && req.removeImage) throw ApiException(ErrorCode.BAD_REQUEST, "不能同时更换和移除材料")
        if (newImage != null && newImage != record.imagePath && !Files.exists(fileStorageService.open(newImage))) {
            throw ApiException(ErrorCode.BAD_REQUEST, "材料不存在，请重新上传")
        }

        req.channelId?.let { record.channelId = requireChannel(it).id }
        req.amount?.let { record.amount = it }
        if (occurAt != oldOccur) {
            // 提醒时间默认跟随转账时间：没有单独设过的跟着一起挪
            val customized = record.remindAt != null && record.remindAt != oldOccur
            val remindAt = if (customized) record.remindAt else occurAt.takeIf { it.isAfter(now) }
            if (remindAt != record.remindAt) {
                record.remindAt = remindAt
                record.reminded = false
            }
            record.remindedAtOccur = !occurAt.isAfter(now)
            record.occurAt = occurAt
        }
        // 还款提醒：单独设的时间优先，没设就到还款时间再提醒；提醒时间变了就重新判断要不要提醒
        val oldTrigger = record.repayRemindAt ?: record.repayAt
        var repayRemindCleared = false
        if (req.clearRepayRemind && record.repayRemindAt != null) {
            record.repayRemindAt = null
            repayRemindCleared = true
        }
        req.repayRemindAt?.let { record.repayRemindAt = it }
        record.repayAt = repayAt
        val trigger = record.repayRemindAt ?: repayAt
        if (trigger != oldTrigger) record.remindedRepay = !trigger.isAfter(now)
        settlement?.let { record.settlement = it }
        val oldImage = record.imagePath
        var imageRemoved = false
        when {
            newImage != null && newImage != oldImage -> {
                oldImage?.let { fileStorageService.delete(it) }
                record.imagePath = newImage
                record.imageMime = fileStorageService.mimeOf(newImage)
            }
            req.removeImage && oldImage != null -> {
                fileStorageService.delete(oldImage)
                record.imagePath = null
                record.imageMime = null
                imageRemoved = true
            }
        }
        recordMapper.updateById(record)
        if (imageRemoved || repayRemindCleared) {
            // updateById 会跳过 null 字段，清空材料 / 还款提醒要显式置空
            val wrap = UpdateWrapper<Record>().eq("id", record.id)
            if (imageRemoved) wrap.set("image_path", null).set("image_mime", null)
            if (repayRemindCleared) wrap.set("repay_remind_at", null)
            recordMapper.update(null, wrap)
        }
        return toView(record, now)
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

    /** 日历月视图：已通过账单（转账日或还款日落在本月） + 自己的待办（私有待办） */
    fun monthView(month: String): List<RecordView> {
        val ym = try {
            YearMonth.parse(month)
        } catch (_: DateTimeException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "月份格式应为 yyyy-MM")
        }
        val start = ym.atDay(1).atStartOfDay()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay()
        val me = SecurityUtils.memberId()
        // 账单：管理员能看到还款日，转账日或还款日任一落在本月即返回，两个日期在日历上各显示一个事件；
        // 成员端不展示还款日期，只按转账日返回，而且只有自己名下的账单
        val includeRepay = SecurityUtils.isAdmin()
        val bills = recordMapper.selectList(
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

    /** 未来列表：未来账单（租户内已通过；成员只有自己名下的） + 自己的待办 */
    fun futureList(): List<RecordView> {
        val now = LocalDateTime.now()
        val me = SecurityUtils.memberId()
        val bills = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .gt("occur_at", now)
                .ownBillsOnly()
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

    /** 记录详情（条目详情页） */
    fun detail(id: Long): RecordView = toView(readable(id), now())

    /**
     * 校验可见性后返回记录实体（详情 / 图片下载用）。
     * 跨租户已被租户插件拦截（查不到即 404）；成员只能读自己的记录，别人名下的账单即使已审核也读不到。
     */
    fun readable(id: Long): Record {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (!SecurityUtils.isAdmin() && !isOwnRecord(record)) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        return record
    }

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

    /** 管理员显式指定人物时使用（仅限本租户，跨租户 ID 查不到） */
    private fun requirePerson(personId: Long?) =
        personMapper.selectById(personId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择人物"))
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")

    /**
     * 成员只能看自己的账单：自己提交的，或挂在自己账号人物下的（管理员直接添加给他的）。
     * 管理员看全租户，不加条件。
     */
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

    /** 是不是当前成员自己的记录：自己提交的，或挂在自己账号人物下的账单 */
    private fun isOwnRecord(record: Record): Boolean {
        val me = SecurityUtils.memberId()
        if (record.memberId == me) return true
        val personId = record.personId ?: return false
        return personMapper.selectById(personId)?.memberId == me
    }

    /**
     * 账号对应的「人物」：每个账号在本租户内只对应一条，首次使用时自动建立。
     * member 表不受租户插件过滤，这里显式校验账号属于当前租户。
     */
    private fun accountPerson(memberId: Long): Person {
        val member = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == SecurityUtils.principal().tenantId }
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "关联的账号不存在")
        personMapper.selectOne(QueryWrapper<Person>().eq("member_id", memberId))?.let { return it }

        val created = Person().apply {
            name = member.displayName
            visibleAll = true
            createdBy = SecurityUtils.memberId()
            this.memberId = memberId
        }
        return try {
            personMapper.insert(created)
            created
        } catch (_: DuplicateKeyException) {
            // 并发下已被建出：直接复用
            personMapper.selectOne(QueryWrapper<Person>().eq("member_id", memberId))?.let { return it }
            // 昵称与手工人物重名：加用户名区分
            created.name = "${member.displayName}（${member.username}）"
            personMapper.insert(created)
            created
        }
    }

    /** 管理员直接添加时手写的关联人：按姓名复用本租户已有的人物，没有则新建一条手工人物 */
    private fun manualPerson(rawName: String): Person {
        val name = rawName.trim()
        if (name.isEmpty()) throw ApiException(ErrorCode.BAD_REQUEST, "请填写关联人")
        personMapper.selectOne(QueryWrapper<Person>().eq("name", name))?.let { return it }
        val created = Person().apply {
            this.name = name
            visibleAll = true
            createdBy = SecurityUtils.memberId()
        }
        return try {
            personMapper.insert(created)
            created
        } catch (_: DuplicateKeyException) {
            personMapper.selectOne(QueryWrapper<Person>().eq("name", name))
                ?: throw ApiException(ErrorCode.ALREADY_EXISTS)
        }
    }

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
        val submitterName = memberMapper.selectById(record.memberId)?.displayName ?: "#${record.memberId}"
        targets.forEach { admin ->
            pushService.sendToMember(
                admin,
                "ONE 审核提醒",
                "有新的账单提交待您审核（提交人：$submitterName）",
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
        // 渠道由提交人选定，对成员可见
        val personIds = records.mapNotNull { it.personId }.distinct()
        val channelIds = records.mapNotNull { it.channelId }.distinct()
        val persons = if (personIds.isEmpty()) emptyList() else personMapper.selectBatchIds(personIds)
        val personById = persons.associateBy { it.id!! }
        val channelNames = if (channelIds.isEmpty()) emptyMap() else
            channelMapper.selectBatchIds(channelIds).associate { it.id!! to it.name }
        // 账号关联的人物取账号当前昵称，手工预设取预设名
        val memberIds = (records.flatMap { listOf(it.memberId, it.approvedBy) } + persons.mapNotNull { it.memberId })
            .filterNotNull().distinct()
        val memberNames = if (memberIds.isEmpty()) emptyMap() else memberMapper.selectBatchIds(memberIds)
            .associate { it.id!! to it.displayName }
        // 还款时间是管理员填的，成员端不展示
        val showRepay = SecurityUtils.isAdmin()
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
                settlement = r.settlement?.name,
                personId = r.personId,
                personName = personName(r.personId),
                channelId = r.channelId,
                channelName = r.channelId?.let { channelNames[it] } ?: "-",
                amount = r.amount,
                occurAt = r.occurAt,
                endAt = r.endAt,
                repayAt = if (showRepay) r.repayAt else null,
                repayRemindAt = if (showRepay) r.repayRemindAt else null,
                remindAt = r.remindAt,
                isFuture = r.occurAt?.isAfter(now) == true,
                remark = r.remark,
                note = r.note,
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
