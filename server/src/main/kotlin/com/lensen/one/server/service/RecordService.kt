package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.OutstandingView
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordUpdateRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.dto.TodoUpdateRequest
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordMaterials
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.Repeat
import com.lensen.one.server.entity.Repayment
import com.lensen.one.server.entity.Settlement
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.entity.materials
import com.lensen.one.server.entity.setMaterials
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.ReviewAssignmentMapper
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.push.PushService
import com.lensen.one.server.push.pushAfterCommit
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.file.Files
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.Duration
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
    private val payeeService: PayeeService,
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
        // 没有账目视图的账号不能记账（报销视图的成员）；报销和待办照常
        if (type == RecordType.BILL) SecurityUtils.requireBillAccess()
        val now = LocalDateTime.now()
        // 金额：账单必填且大于 0；待办不填（按 0 存档，早期 App 会传 0）
        val amount = if (type == RecordType.TODO) {
            req.amount?.takeIf { it.signum() > 0 } ?: java.math.BigDecimal.ZERO
        } else {
            val given = req.amount ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写金额")
            if (given.signum() <= 0) throw ApiException(ErrorCode.BAD_REQUEST, "金额必须大于 0")
            given
        }

        // 材料：可以是多张（新版 App 传 imagePaths；旧版 App 只传 imagePath 这一张）。
        // 每一张都必须是上传过且还在的文件（选了又没保存的上传会被定时清理掉）
        val materials = RecordMaterials.normalize(req.imagePaths)
            ?: listOfNotNull(req.imagePath?.trim()?.takeIf { it.isNotEmpty() })
        if (materials.size > RecordMaterials.MAX) {
            throw ApiException(ErrorCode.BAD_REQUEST, "材料最多 ${RecordMaterials.MAX} 张")
        }
        materials.forEach { path ->
            if (!Files.exists(fileStorageService.open(path))) {
                throw ApiException(ErrorCode.BAD_REQUEST, "图片不存在，请重新上传")
            }
        }

        val record = Record().apply {
            memberId = SecurityUtils.memberId()
            this.type = type
            this.amount = amount
            reminded = false
            setMaterials(materials)
            imageMime = imagePath?.let { fileStorageService.mimeOf(it) }
            remark = req.remark?.takeIf { it.isNotBlank() }
            // 收款方：账单才有，选填
            if (type == RecordType.BILL) payee = payeeService.normalize(req.payee)
            if (type == RecordType.TODO) note = req.note?.trim()?.takeIf { it.isNotEmpty() }
        }

        when {
            type == RecordType.EXPENSE -> {
                if (req.title.isNullOrBlank()) throw ApiException(ErrorCode.BAD_REQUEST, "请填写报销事由")
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写日期")
                record.title = req.title.trim().take(64)
                record.occurAt = occurAt
                record.reminded = true
                record.remindedAtOccur = true
                record.status = RecordStatus.PENDING
            }
            type == RecordType.TODO -> {
                val occurAt = req.occurAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "待办需填写计划日期")
                if (req.title.isNullOrBlank()) throw ApiException(ErrorCode.BAD_REQUEST, "待办需填写名称")
                record.title = req.title.trim().take(120)
                record.occurAt = occurAt
                // 跨天：结束时间不早于计划时间
                record.endAt = req.endAt?.takeIf { it.isAfter(occurAt) }
                record.remindedAtOccur = !occurAt.isAfter(now)
                record.repeatRule = parseRepeat(req.repeat)
                record.doneDates = ""
                if (record.repeatRule == "NONE") {
                    // 提醒时间可独立设置；不填则默认计划时间
                    record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
                } else {
                    // 重复待办：每一次只在提醒时间提醒一次，提醒指针随着每次提醒往后挪；
                    // 「已到计划时间」那条不再单独发（否则只有第一次会响）。整串都已过去的不再提醒
                    record.remindedAtOccur = true
                    record.remindAt = repeatingRemindAt(occurAt, req.remindAt ?: occurAt, record.repeatRule, now)
                }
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
                // 还款提醒两条各算各的：到还款时间一条，单独设了提醒时间的再一条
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

        // 租户列平时由租户插件自动填进 SQL，实体对象里不会带上值；下面通知审核人要按它找管理员，这里显式写上
        // （和插件填的是同一个值；insert 里已经有了这一列，插件不会再加一次）
        record.tenantId = SecurityUtils.principal().tenantId
        recordMapper.insert(record)
        // 用到了收款方：记进名单（已有的挪到最上面）
        record.payee?.let { payeeService.touch(it) }

        // 成员提交待审核 → 通知对应的审核管理员（未指派则通知全部管理员）
        if (record.status == RecordStatus.PENDING) notifyReviewers(record)
        // 其他人的 App 马上能看到这条新记录
        syncChanged(record)

        return toView(record, now)
    }

    /**
     * 修改待办（仅创建者；待办只对自己可见）：名称、描述、开始/结束时间、提醒时间、备注、重复规则，不传的保持不变。
     * 提醒时间不传且开始时间改了：原来跟着开始时间走的提醒一起挪，单独设过的保持不动。
     */
    @Transactional
    fun updateTodo(id: Long, req: TodoUpdateRequest): RecordView {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.TODO) throw ApiException(ErrorCode.BAD_REQUEST, "仅待办可用此接口修改")
        if (record.memberId != SecurityUtils.memberId()) throw ApiException(ErrorCode.FORBIDDEN, "只能修改自己的待办")

        val now = LocalDateTime.now()
        val oldOccur = record.occurAt ?: now
        val occurAt = req.occurAt ?: oldOccur
        val repeat = req.repeat?.let { parseRepeat(it) } ?: record.repeatRule
        if (req.title != null && req.title.isBlank()) throw ApiException(ErrorCode.BAD_REQUEST, "待办需填写名称")
        val endAt: LocalDateTime? = when {
            req.clearEnd -> null
            req.endAt != null -> req.endAt
            // 开始时间挪到了原结束时间之后：原来的跨天结束时间作废
            else -> record.endAt?.takeIf { it.isAfter(occurAt) }
        }
        if (endAt != null && !endAt.isAfter(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "结束时间需晚于开始时间")

        // 这次的提醒时间以什么为基准：没传就沿用原来的偏移（默认 = 开始时间，提前过的保持提前量）
        val oldRemind = record.remindAt
        val remindBase = when {
            req.clearRemind -> null
            req.remindAt != null -> req.remindAt
            oldRemind == null -> null
            else -> occurAt.plus(Duration.between(oldOccur, oldRemind))
        }
        // 已经过去的时间点不再提醒（改完不该下一分钟就弹"已到期"）；重复待办则把指针落到下一次还在未来的提醒上
        val finalRemindAt = if (repeat == "NONE") {
            remindBase?.takeIf { it.isAfter(now) }
        } else {
            remindBase?.let { repeatingRemindAt(occurAt, it, repeat, now) }
        }

        val oldEnd = record.endAt
        val oldRemark = record.remark
        val oldNote = record.note
        req.title?.let { record.title = it.trim().take(120) }
        req.remark?.let { record.remark = it.trim().take(255).takeIf { s -> s.isNotEmpty() } }
        req.note?.let { record.note = it.trim().take(255).takeIf { s -> s.isNotEmpty() } }
        record.occurAt = occurAt
        record.endAt = endAt
        record.repeatRule = repeat
        val remindChanged = finalRemindAt != oldRemind
        record.remindAt = finalRemindAt
        if (remindChanged) record.reminded = false
        record.remindedAtOccur = if (repeat == "NONE") !occurAt.isAfter(now) else true
        recordMapper.updateById(record)
        // updateById 会跳过 null 字段，这次被清空的列要显式置空
        val cleared = buildList {
            if (oldRemark != null && record.remark == null) add("remark")
            if (oldNote != null && record.note == null) add("note")
            if (oldEnd != null && endAt == null) add("end_at")
            if (oldRemind != null && finalRemindAt == null) add("remind_at")
        }
        if (cleared.isNotEmpty()) {
            val wrap = UpdateWrapper<Record>().eq("id", record.id)
            cleared.forEach { wrap.set(it, null) }
            recordMapper.update(null, wrap)
        }
        syncChanged(record)
        return toView(record, now)
    }

    /** 待办完成 / 取消完成：按「这一次的起始日期」记，重复待办勾掉一次不影响其他次 */
    @Transactional
    fun setDone(id: Long, date: String, done: Boolean): RecordView {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.TODO) throw ApiException(ErrorCode.BAD_REQUEST, "只有待办可以标记完成")
        if (record.memberId != SecurityUtils.memberId()) throw ApiException(ErrorCode.FORBIDDEN, "只能操作自己的待办")
        val day = try {
            java.time.LocalDate.parse(date)
        } catch (_: DateTimeException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "日期格式应为 yyyy-MM-dd")
        }
        val dates = Repeat.doneDates(record.doneDates).toMutableSet()
        if (done) dates += day.toString() else dates -= day.toString()
        record.doneDates = dates.sorted().joinToString(",")
        recordMapper.updateById(record)
        syncChanged(record)
        return toView(record, now())
    }

    /** 审批通过：管理员填写还款时间（必填），可修正转账时间、渠道、金额；人物沿用提交时绑定的账号 */
    @Transactional
    fun approve(id: Long, req: ApproveRequest): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL && record.type != RecordType.EXPENSE) {
            throw ApiException(ErrorCode.BAD_REQUEST, "待办无需审批")
        }
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")
        if (!canReview(record.memberId)) throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.EXPENSE) return approveExpense(record)

        val now = LocalDateTime.now()
        val repayAt = req.repayAt ?: throw ApiException(ErrorCode.BAD_REQUEST, "请填写还款时间")
        val channelId = req.channelId ?: throw ApiException(ErrorCode.BAD_REQUEST, "请选择渠道")
        // 人物：沿用提交时绑定的账号；早期没有人物的提交按提交人账号补上；显式指定时以指定为准
        val person = when {
            req.personId != null -> requirePerson(req.personId)
            record.personId != null ->
                personMapper.selectById(record.personId) ?: throw ApiException(ErrorCode.BAD_REQUEST, "人物不存在")
            else -> accountPerson(record.memberId)
        }
        // 转账时间：沿用提交时的值，没有则取当前时刻
        val occurAt = req.occurAt ?: record.occurAt ?: now
        if (repayAt.isBefore(occurAt)) throw ApiException(ErrorCode.BAD_REQUEST, "还款时间不能早于转账时间")
        record.personId = person.id
        record.channelId = requireChannel(channelId).id
        record.occurAt = occurAt
        record.repayAt = repayAt
        req.amount?.let { record.amount = it }
        record.status = RecordStatus.APPROVED
        record.settlement = Settlement.UNSETTLED
        record.repayment = Repayment.UNPAID
        record.approvedBy = SecurityUtils.memberId()
        record.approvedAt = now
        record.rejectReason = null
        record.reminded = false
        // 时间点已经过去的不再提醒（补录的历史转账不该审批完下一分钟就弹"已到期"）
        record.remindedAtOccur = !occurAt.isAfter(now)
        // 还款提醒两条各算各的：到还款时间一条，单独设了提醒时间的再一条。时间点已经过去的不再提醒
        record.remindedRepay = !repayAt.isAfter(now)
        record.remindedRepayCustom = req.repayRemindAt?.let { !it.isAfter(now) } ?: true
        record.repayRemindAt = req.repayRemindAt
        record.remindAt = if (occurAt.isAfter(now)) (req.remindAt ?: occurAt) else null
        recordMapper.updateById(record)
        // 提交人那边「我的提交」马上更新
        syncChanged(record)
        return toView(record, now)
    }

    /** 驳回：填写原因，提交人在「我的提交」可见并可重新提交 */
    @Transactional
    fun reject(id: Long, reason: String): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type != RecordType.BILL && record.type != RecordType.EXPENSE) {
            throw ApiException(ErrorCode.BAD_REQUEST, "待办无需审批")
        }
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (record.status != RecordStatus.PENDING) throw ApiException(ErrorCode.BAD_REQUEST, "该账单不在待审批状态")
        if (!canReview(record.memberId)) throw ApiException(ErrorCode.NOT_FOUND)

        record.status = RecordStatus.REJECTED
        record.rejectReason = reason.trim().take(255)
        recordMapper.updateById(record)
        syncChanged(record)
        return toView(record, LocalDateTime.now())
    }

    /**
     * 结算状态切换（仅管理员，仅已审核账单）。只有旧版 App 在用：旧版里「已结」就是钱还了，
     * 所以这里结算和还款一起改。新版 App 走 PUT /{id}，两个状态各管各的。
     */
    @Transactional
    fun setSettlement(id: Long, settled: Boolean): RecordView {
        requireAdmin()
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (record.status != RecordStatus.APPROVED) {
            throw ApiException(ErrorCode.BAD_REQUEST, "仅已审核通过的账单可标记结算")
        }
        record.settlement = if (settled) Settlement.SETTLED else Settlement.UNSETTLED
        // 报销单没有「还款」这一说，只改结算
        if (record.type != RecordType.EXPENSE) {
            record.repayment = if (settled) Repayment.REPAID else Repayment.UNPAID
        }
        recordMapper.updateById(record)
        syncChanged(record)
        return toView(record, now())
    }

    /**
     * 管理员修改已审核账单（账目详情页）：渠道、金额、转账/还款时间、结算状态、还款状态、材料、关联人，不传的保持不变。
     * 改关联人时这个人物名下的所有账单一起改（见 [changePerson]）。
     * 时间改动后重算提醒：默认跟随转账时间的提醒一起挪，已经过去的时间点不再提醒。
     */
    @Transactional
    fun update(id: Long, req: RecordUpdateRequest): RecordView {
        requireAdmin()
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
        // 旧版 App 只传结算状态（那时「已结」= 钱还了）：还款状态跟着一起改。新版 App 会把 repayment 原样带上，互不影响
        val finalRepayment = repayment ?: settlement?.let { if (it == Settlement.SETTLED) Repayment.REPAID else Repayment.UNPAID }
        val newImage = req.imagePath?.trim()?.takeIf { it.isNotEmpty() }
        if (newImage != null && req.removeImage) throw ApiException(ErrorCode.BAD_REQUEST, "不能同时更换和移除材料")

        // 材料：新版 App 传改完之后的整份清单（imagePaths，全删掉就是一份空清单）；
        // 旧版 App 只认一张：imagePath 是换成这一张，removeImage 是删掉
        val oldMaterials = record.materials()
        val newMaterials = RecordMaterials.normalize(req.imagePaths) ?: (when {
            newImage != null -> listOf(newImage)
            req.removeImage -> emptyList()
            else -> oldMaterials
        })
        if (newMaterials.size > RecordMaterials.MAX) {
            throw ApiException(ErrorCode.BAD_REQUEST, "材料最多 ${RecordMaterials.MAX} 张")
        }
        // 新加进来的每一张都必须是上传过且还在的文件；原来就有的那几张不用再查
        newMaterials.filter { it !in oldMaterials }.forEach { path ->
            if (!Files.exists(fileStorageService.open(path))) {
                throw ApiException(ErrorCode.BAD_REQUEST, "材料不存在，请重新上传")
            }
        }

        // 改关联人：这笔账所在人物名下的账单一起挪到新的人物下
        val personMembers = changePerson(record, req)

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
        // 还款提醒两条各算各的（到还款时间、单独设的提醒时间）：时间没动就不动标记；动了就重新判断，已经过去的时间点不再提醒
        val oldRepayAt = record.repayAt
        val oldCustomRemind = record.repayRemindAt
        var repayRemindCleared = false
        if (req.clearRepayRemind && record.repayRemindAt != null) {
            record.repayRemindAt = null
            repayRemindCleared = true
        }
        req.repayRemindAt?.let { record.repayRemindAt = it }
        record.repayAt = repayAt
        if (repayAt != oldRepayAt) record.remindedRepay = !repayAt.isAfter(now)
        val customRemindAt = record.repayRemindAt
        when {
            // 关掉了单独提醒就没有这一条
            repayRemindCleared -> record.remindedRepayCustom = true
            customRemindAt != null && customRemindAt != oldCustomRemind ->
                record.remindedRepayCustom = !customRemindAt.isAfter(now)
        }
        settlement?.let { record.settlement = it }
        finalRepayment?.let { record.repayment = it }
        // 材料有没有动：没动就不碰这几列
        val materialsChanged = newMaterials != oldMaterials
        if (materialsChanged) {
            record.setMaterials(newMaterials)
            record.imageMime = record.imagePath?.let { fileStorageService.mimeOf(it) }
        }
        // 收款方：不传不动；传空串 = 清掉；传名字 = 改成它，并记进名单
        val payeeCleared = req.payee != null && payeeService.normalize(req.payee) == null
        if (req.payee != null) record.payee = payeeService.normalize(req.payee)
        recordMapper.updateById(record)
        record.payee?.takeIf { req.payee != null }?.let { payeeService.touch(it) }
        if (materialsChanged || repayRemindCleared || payeeCleared) {
            // updateById 会跳过 null 字段：材料清空了（或者多张减成一张，image_paths 要变回空）、还款提醒、收款方要显式写
            val wrap = UpdateWrapper<Record>().eq("id", record.id)
            if (materialsChanged) {
                wrap.set("image_path", record.imagePath).set("image_mime", record.imageMime).set("image_paths", record.imagePaths)
            }
            if (repayRemindCleared) wrap.set("repay_remind_at", null)
            if (payeeCleared) wrap.set("payee", null)
            recordMapper.update(null, wrap)
        }
        // 换掉、去掉的那些材料文件：账目存好之后再删（以前是写库之前就删，写库要是失败了，图已经没了找不回来）
        oldMaterials.filter { it !in newMaterials }.forEach(fileStorageService::delete)
        syncChanged(record, personMembers)
        return toView(record, now)
    }

    /**
     * 待审核列表（仅管理员）。账单、报销单都返回，显不显示哪种由 App 按当前视图定。
     * 可见性：被指派成员的提交只有其对应审核管理员可见；未指派成员的提交所有管理员可见
     */
    fun pendingList(): List<RecordView> {
        requireAdmin()
        val assignments = reviewAssignmentMapper.selectList(QueryWrapper<ReviewAssignment>())
            .associate { it.memberId to it.adminId }
        val pending = recordMapper.selectList(
            QueryWrapper<Record>().eq("status", RecordStatus.PENDING.name).orderByDesc("created_at")
        )
        return toViews(pending.filter { canReview(it.memberId, assignments) }, now())
    }

    /** 已审核列表（仅管理员）：通过/驳回的项，所有管理员可见 */
    fun reviewedList(): List<RecordView> {
        requireAdmin()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .typesVisibleToMe()
                    .and { w -> w.eq("status", RecordStatus.APPROVED.name).or().eq("status", RecordStatus.REJECTED.name) }
                    .orderByDesc("approved_at")
            ),
            now(),
        )
    }

    /** 我的提交（含待审批/驳回原因），成员查看自己的单子状态；管理员也可见自己的。报销视图的账号只有报销单 */
    fun mine(): List<RecordView> {
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .typesVisibleToMe()
                    .eq("member_id", SecurityUtils.memberId())
                    .orderByDesc("created_at")
            ),
            now(),
        )
    }

    /**
     * 这个人看得到哪几种单子：有账目视图的是账单 + 报销单，只有报销视图的（成员）只有报销单
     * （「待办」不在这里管，各处自己加）
     */
    private fun QueryWrapper<Record>.typesVisibleToMe(): QueryWrapper<Record> =
        if (!SecurityUtils.hasBillView()) eq("type", RecordType.EXPENSE.name)
        else and { w -> w.eq("type", RecordType.BILL.name).or().eq("type", RecordType.EXPENSE.name) }

    /** 日历月视图：已通过账单（转账日或还款日落在本月）+ 已通过的报销单 + 自己的待办（私有待办） */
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
        // 只有报销视图的成员只要待办和报销，不查账单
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
                },
        )
        // 报销单（已通过，按报销日期）：管理员全租户的；成员只有自己提交的。
        // 谁都查：管理员和有账目视图的成员能在两种视图之间来回切，显不显示由 App 按当前视图定
        val expenses = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.EXPENSE.name)
                .eq("status", RecordStatus.APPROVED.name)
                .ownExpensesOnly()
                .ge("occur_at", start)
                .lt("occur_at", end)
        )
        // 待办：跨天待办只要与本月有交集就返回（occur_at < 月末 AND (end_at 为空时 occur_at >= 月初 OR end_at >= 月初)）；
        // 重复待办只要已经开始就返回（日历端按重复规则把落在当月的每一次展开）
        val todos = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.TODO.name)
                .eq("member_id", me)
                .lt("occur_at", end)
                .and { w ->
                    w.and { q -> q.isNull("end_at").ge("occur_at", start).or().ge("end_at", start) }
                        .or { q -> q.ne("repeat_rule", "NONE") }
                }
        )
        return toViews((bills + expenses + todos).sortedWith(compareBy({ it.occurAt }, { it.id })), now())
    }

    /** 未来列表：未来账单（租户内已通过；成员只有自己名下的） + 自己的待办（重复待办只要没停就一直算） */
    fun futureList(): List<RecordView> {
        val now = LocalDateTime.now()
        val me = SecurityUtils.memberId()
        // 只有报销视图的成员只要待办，不查账单
        val bills = if (!SecurityUtils.hasBillView()) emptyList() else recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .gt("occur_at", now)
                .ownBillsOnly(),
        )
        val todos = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.TODO.name)
                .eq("member_id", me)
                .and { w ->
                    w.and { q -> q.gt("end_at", now).or { qq -> qq.isNull("end_at").gt("occur_at", now) } }
                        .or { q -> q.ne("repeat_rule", "NONE") }
                }
        )
        return toViews((bills + todos).sortedWith(compareBy({ it.occurAt }, { it.id })), now())
    }

    /**
     * 每个人当前还没还的账（已审核 + 未还款，不分月份）：对方还没还的总额，和结算状态无关。
     * 管理员看全租户；成员只看自己名下的。overdueCount = 其中还款日已经过了还没还的笔数。
     */
    fun outstanding(): List<OutstandingView> {
        SecurityUtils.requireBillAccess()
        val now = now()
        val rows = recordMapper.selectList(
            QueryWrapper<Record>()
                .eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .eq("repayment", Repayment.UNPAID.name)
                .ownBillsOnly()
        )
        if (rows.isEmpty()) return emptyList()
        val views = toViews(rows, now).associateBy { it.id }
        return rows.groupBy { it.personId?.toString() ?: "name:${views[it.id]?.personName}" }.map { (_, group) ->
            val first = views[group.first().id]!!
            OutstandingView(
                personId = first.personId,
                personName = first.personName,
                count = group.size,
                amount = group.fold(BigDecimal.ZERO) { acc, r -> acc + r.amount },
                overdueCount = group.count { r -> r.repayAt?.isBefore(now) == true },
            )
        }.sortedWith(compareByDescending<OutstandingView> { it.amount }.thenBy { it.personName })
    }

    /**
     * 账目总览用的全部账单（已审核，不分月份）：管理员全租户；成员只有自己名下的，而且照旧拿不到还款时间和状态
     * （有账目视图的成员也是这样：全部账目只有管理员看得到）。
     * 周期（上月 29 日 ~ 本月 28 日）、总的、按人、按天 / 按渠道的统计都在 App 里从这一份算
     */
    fun allBills(): List<RecordView> {
        SecurityUtils.requireBillAccess()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", RecordType.BILL.name)
                    .eq("status", RecordStatus.APPROVED.name)
                    .ownBillsOnly()
                    .orderByDesc("occur_at")
            ),
            now(),
        )
    }

    /**
     * 报销总览用的全部报销单（已通过，不分月份）：管理员全租户；成员只有自己提交的。
     * 周期（和账目总览一样：上月 29 日 ~ 本月 28 日）、总的、按人的统计都在 App 里从这一份算。
     * 待审核、被驳回的不在这里，在待审核 / 已审核 / 我的提交里
     */
    fun allExpenses(): List<RecordView> {
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", RecordType.EXPENSE.name)
                    .eq("status", RecordStatus.APPROVED.name)
                    .ownExpensesOnly()
                    .orderByDesc("occur_at")
            ),
            now(),
        )
    }

    /** 当前所有还没还的账单（同 outstanding 的口径，不分月份）：总览里点某个人之后看是哪几笔 */
    fun unpaidBills(): List<RecordView> {
        SecurityUtils.requireBillAccess()
        val now = now()
        return toViews(
            recordMapper.selectList(
                QueryWrapper<Record>()
                    .eq("type", RecordType.BILL.name)
                    .eq("status", RecordStatus.APPROVED.name)
                    .eq("repayment", Repayment.UNPAID.name)
                    .ownBillsOnly()
            ),
            now,
        )
    }

    /** 记录详情（条目详情页） */
    fun detail(id: Long): RecordView = toView(readable(id), now())

    /**
     * 校验可见性后返回记录实体（详情 / 图片下载用）。
     * 跨租户已被租户插件拦截（查不到即 404）；成员只能读自己的记录，别人名下的账单即使已审核也读不到。
     */
    fun readable(id: Long): Record {
        val record = recordMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        // 没有账目视图的账号不看账单（报销单、待办的详情照常）
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        if (!SecurityUtils.isAdmin() && !isOwnRecord(record)) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        // 待审核的账单、报销单和待审核列表同一条规则：未指派的所有管理员可见，已指派的只有对应管理员可见
        if (SecurityUtils.isAdmin() &&
            (record.type == RecordType.BILL || record.type == RecordType.EXPENSE) &&
            record.status == RecordStatus.PENDING && !canReview(record.memberId)
        ) {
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
        // 待审核的账单、报销单，没被指派的管理员不能删（提交人自己删自己的不受这个限制）
        if ((record.type == RecordType.BILL || record.type == RecordType.EXPENSE) &&
            record.status == RecordStatus.PENDING &&
            SecurityUtils.isAdmin() && record.memberId != SecurityUtils.memberId() && !canReview(record.memberId)
        ) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        // 没有账目视图的账号不删账单（报销单、待办照常）
        if (record.type == RecordType.BILL) SecurityUtils.requireBillAccess()
        recordMapper.deleteById(id)
        record.materials().forEach(fileStorageService::delete)
        syncChanged(record)
    }

    // ---------- 内部实现 ----------

    /**
     * 账单 / 待办改动之后：让相关的人的 App 马上重新拉数据（实时同步）。
     * 账单发给同租户在线的管理员，加上这笔账名下的成员和提交它的人；待办只有创建者自己看得到，只通知他自己（别的设备上同步）。
     * extraMembers 是改动中「被换掉」的那一方（比如账单从某个账号的人物下挪走了）。
     * 在事务里就等提交之后再发：对方收到通知就来拉数据，提交前发的话还拉不到
     */
    private fun syncChanged(record: Record, extraMembers: List<Long> = emptyList()) {
        val tenantId = SecurityUtils.principal().tenantId
        val isTodo = record.type == RecordType.TODO
        val personMember = record.personId?.let { id -> personMapper.selectById(id)?.memberId }
        val related = (listOfNotNull(record.memberId, personMember) + extraMembers).distinct()
        pushAfterCommit { pushService.recordsChanged(tenantId, related, includeAdmins = !isTodo) }
    }

    /**
     * 改关联人（管理员）：选了账号就挂到那个账号的人物下；手写了姓名就挂到同名人物下（没有则新建）。
     * 改的是「这个人物名下的所有账单」，不只是当前这一笔——同一个人的账要一起走，不然同一个人会被拆成两份。
     * 手写人物改成一个新的姓名时直接给人物改名（人物还是原来那条）；账号人物的显示名来自账号，改不了名字，
     * 只能把账单挪到新建的手写人物下。
     * 返回受影响的账号（原人物的、新人物的），用来通知他们的 App 刷新。
     */
    private fun changePerson(record: Record, req: RecordUpdateRequest): List<Long> {
        val useAccount = req.relatedMemberId != null
        val typedName = req.personName?.trim().orEmpty()
        if (!useAccount && typedName.isEmpty()) return emptyList()
        val source = record.personId?.let { personMapper.selectById(it) }
        val target: Person = when {
            useAccount -> accountPerson(req.relatedMemberId!!)
            else -> {
                val existing = personMapper.selectOne(QueryWrapper<Person>().eq("name", typedName))
                when {
                    existing != null -> existing
                    source != null && source.memberId == null -> {
                        source.name = typedName
                        personMapper.updateById(source)
                        return listOfNotNull(source.memberId)
                    }
                    // 这笔账原来挂在某个账号的人物下：账号人物改不了名字，账单挪到新建的手写人物下
                    else -> manualPerson(typedName)
                }
            }
        }
        if (target.id == record.personId) return emptyList()
        // 这个人物名下的所有账单一起挪到新的人物下
        record.personId?.let { old ->
            recordMapper.update(null, UpdateWrapper<Record>().eq("person_id", old).set("person_id", target.id))
        }
        record.personId = target.id
        return listOfNotNull(source?.memberId, target.memberId)
    }

    private fun now(): LocalDateTime = LocalDateTime.now()

    private fun parseType(raw: String): RecordType =
        try {
            RecordType.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "type 仅支持 BILL / TODO")
        }

    private fun parseRepeat(raw: String?): String {
        val v = raw?.trim()?.uppercase().orEmpty().ifEmpty { "NONE" }
        if (v !in Repeat.ALL) throw ApiException(ErrorCode.BAD_REQUEST, "重复规则仅支持 NONE / DAILY / WEEKLY / MONTHLY / YEARLY")
        return v
    }

    /**
     * 重复待办的提醒指针：每一次的提醒 = 该次开始时刻 + 固定偏移（默认 0，提前提醒就是负的）。
     * 返回第一个还没到的提醒时刻；整串都已经过去则返回 null（不再提醒）。
     */
    private fun repeatingRemindAt(
        occurAt: LocalDateTime,
        remind: LocalDateTime,
        repeat: String,
        now: LocalDateTime,
    ): LocalDateTime? {
        val offset = Duration.between(occurAt, remind)
        var k = 0
        while (k < 100_000) {
            val at = Repeat.add(occurAt, repeat, k).plus(offset)
            if (at.isAfter(now)) return at
            k++
        }
        return null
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

    /** 成员只能看自己提交的报销单；管理员看全租户，不加条件 */
    private fun QueryWrapper<Record>.ownExpensesOnly(): QueryWrapper<Record> {
        if (SecurityUtils.isAdmin()) return this
        return eq("member_id", SecurityUtils.memberId())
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
        personMapper.selectOne(QueryWrapper<Person>().eq("name", name))?.let {
            // 从预选里删掉过的姓名又输了一次：回到名单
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
        // 管理员两种视图都有：账单、报销单都提醒（按指派挑人）
        val reviewers = admins
        val targets = assignment?.adminId
            ?.let { adminId -> reviewers.filter { it.id == adminId }.ifEmpty { reviewers } }
            ?: reviewers
        val submitterName = memberMapper.selectById(record.memberId)?.displayName ?: "#${record.memberId}"
        // 等事务提交后再推：管理员收到通知就来拉待审核列表，提交前推的话还拉不到
        pushAfterCommit {
            targets.forEach { admin ->
                pushService.sendToMember(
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

    /** 报销单只改结算状态，不写渠道、还款时间，也不改还款状态 */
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
        settlement?.let { record.settlement = it }
        recordMapper.updateById(record)
        syncChanged(record)
        return toView(record, LocalDateTime.now())
    }

    /** 报销单通过：不填渠道和还款时间，通过后是待结算 */
    private fun approveExpense(record: Record): RecordView {
        val now = LocalDateTime.now()
        record.status = RecordStatus.APPROVED
        record.settlement = Settlement.UNSETTLED
        record.approvedBy = SecurityUtils.memberId()
        record.approvedAt = now
        record.rejectReason = null
        recordMapper.updateById(record)
        syncChanged(record)
        return toView(record, now)
    }

    private fun requireAdmin() {
        if (!SecurityUtils.isAdmin()) throw ApiException(ErrorCode.FORBIDDEN)
    }

    /**
     * 这条待审核账单当前管理员能不能看、能不能审。
     * 没有指派记录：所有管理员都可以；有指派：只有被指派的那位。
     * [assignments] 是待审核列表已经查好的「提交人 → 审核人」，单条操作不传，现查一条。
     */
    private fun canReview(submitterId: Long, assignments: Map<Long, Long>? = null): Boolean {
        val me = SecurityUtils.memberId()
        val assigned = if (assignments != null) {
            if (submitterId !in assignments) return true
            assignments[submitterId]
        } else {
            reviewAssignmentMapper.selectOne(
                QueryWrapper<ReviewAssignment>().eq("member_id", submitterId)
            )?.adminId
        }
        return assigned == null || assigned == me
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
        val membersById = if (memberIds.isEmpty()) emptyMap() else memberMapper.selectBatchIds(memberIds)
            .associateBy { it.id!! }
        val memberNames = membersById.mapValues { it.value.displayName }
        val realNames = if (SecurityUtils.isAdmin()) {
            membersById.mapValues { it.value.realName?.takeIf { name -> name.isNotBlank() } }
        } else emptyMap()
        // 每个人物名下一共几笔账单：改关联人时它们会一起改，界面据此先说清楚
        val personCounts = if (personIds.isEmpty()) emptyMap() else recordMapper.selectMaps(
            QueryWrapper<Record>().select("person_id AS pid, COUNT(*) AS cnt").`in`("person_id", personIds).groupBy("person_id")
        ).mapNotNull { row ->
            (row["pid"] as? Number)?.toLong()?.let { it to ((row["cnt"] as? Number)?.toInt() ?: 0) }
        }.toMap()
        // 还款时间和两个状态（结算、还款）都只给管理员：成员端不展示还款日，也不展示状态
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
                endAt = r.endAt,
                repayAt = if (showRepay) r.repayAt else null,
                repayRemindAt = if (showRepay) r.repayRemindAt else null,
                remindAt = r.remindAt,
                isFuture = r.occurAt?.isAfter(now) == true,
                remark = r.remark,
                note = r.note,
                payee = r.payee,
                rejectReason = r.rejectReason,
                imagePath = r.imagePath,
                imagePaths = r.materials(),
                submittedByMemberId = r.memberId,
                submittedByName = memberNames[r.memberId] ?: "-",
                submittedByRealName = if (showRealName) realNames[r.memberId] else null,
                approvedByName = r.approvedBy?.let { memberNames[it] },
                approvedByRealName = if (showRealName) r.approvedBy?.let { realNames[it] } else null,
                createdAt = r.createdAt ?: now,
                repeat = r.repeatRule,
                doneDates = Repeat.doneDates(r.doneDates),
            )
        }
    }
}
