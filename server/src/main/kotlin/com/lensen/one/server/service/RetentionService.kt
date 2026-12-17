package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.RetentionView
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.RecordType
import com.lensen.one.server.entity.Repayment
import com.lensen.one.server.entity.RetentionConfig
import com.lensen.one.server.entity.Settlement
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.RetentionConfigMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 一条账目/报销单在 cutoff 之前「已过期、可清理」的判定。
 * 设置页预估会删几笔和定时清理共用这一个函数，保证两边口径完全一致。
 *
 * 规则：除了未结清的和未审核（PENDING）的未完成态，其他超期的都要清理：
 * 1. 已审核且已结清的账单（结算 + 还款都完成）：按发生日期 occur_at < cutoff
 * 2. 已审核且已结清的报销单（已结算）：按发生日期 occur_at < cutoff
 * 3. 已驳回的单据（账单 / 报销单）：按创建时间 created_at < cutoff
 */
fun QueryWrapper<Record>.expiredBefore(cutoff: LocalDateTime): QueryWrapper<Record> =
    and { w ->
        w.and { q ->
            q.eq("type", RecordType.BILL.name)
                .eq("status", RecordStatus.APPROVED.name)
                .eq("settlement", Settlement.SETTLED.name)
                .eq("repayment", Repayment.REPAID.name)
                .lt("occur_at", cutoff)
        }.or { q ->
            q.eq("type", RecordType.EXPENSE.name)
                .eq("status", RecordStatus.APPROVED.name)
                .eq("settlement", Settlement.SETTLED.name)
                .lt("occur_at", cutoff)
        }.or { q ->
            q.eq("status", RecordStatus.REJECTED.name)
                .lt("created_at", cutoff)
        }
    }

/** 账目保留期配置：管理员可改（1/3/6/12 个月），默认 3 个月 */
@Service
class RetentionService(
    private val retentionConfigMapper: RetentionConfigMapper,
    private val recordMapper: RecordMapper,
) {
    fun get(): RetentionView {
        SecurityUtils.requireBillAccess()
        val cfg = retentionConfigMapper.selectList(QueryWrapper<RetentionConfig>()).firstOrNull()
        return RetentionView(cfg?.months ?: DEFAULT_MONTHS, affected())
    }

    @Transactional
    fun update(months: Int): RetentionView {
        SecurityUtils.requireBillAccess()
        if (months !in ALLOWED_MONTHS) {
            throw ApiException(ErrorCode.BAD_REQUEST, "保留月数仅支持 1 / 3 / 6 / 12")
        }
        val existing = retentionConfigMapper.selectList(QueryWrapper<RetentionConfig>()).firstOrNull()
        if (existing == null) {
            try {
                retentionConfigMapper.insert(RetentionConfig().apply {
                    this.months = months
                    updatedBy = SecurityUtils.memberId()
                })
            } catch (_: DuplicateKeyException) {
                retentionConfigMapper.selectList(QueryWrapper<RetentionConfig>()).firstOrNull()?.let { row ->
                    row.months = months
                    row.updatedBy = SecurityUtils.memberId()
                    retentionConfigMapper.updateById(row)
                }
            }
        } else {
            existing.months = months
            existing.updatedBy = SecurityUtils.memberId()
            retentionConfigMapper.updateById(existing)
        }
        return RetentionView(months, affected())
    }

    /** 各档保留期下、改过去之后会被清理的记录笔数（设置页确认弹窗用） */
    private fun affected(): Map<Int, Int> {
        val now = LocalDateTime.now()
        return ALLOWED_MONTHS.associateWith { months ->
            recordMapper.selectCount(
                QueryWrapper<Record>().expiredBefore(now.minusMonths(months.toLong())),
            )?.toInt() ?: 0
        }
    }

    companion object {
        const val DEFAULT_MONTHS = 3
        val ALLOWED_MONTHS = setOf(1, 3, 6, 12)
    }
}
