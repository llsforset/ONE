package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.RetentionView
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RecordStatus
import com.lensen.one.server.entity.Repayment
import com.lensen.one.server.entity.RetentionConfig
import com.lensen.one.server.entity.Settlement
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.mapper.RetentionConfigMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 一笔账单在 cutoff 之前「已过期、可清理」的判定。
 * 设置页预估会删几笔和定时清理共用这一个函数，保证两边口径一致。
 * - 已审核的按发生日期过期；待审核/被驳回的按创建时间过期（补录一笔很久以前的转账来审核，不该没审就被删）
 * - 结算和还款都完成的才清理：只要还有一个没完成（钱还没回来，或者账上还没结清），记录就不能先没了
 */
fun QueryWrapper<Record>.expiredBefore(cutoff: LocalDateTime): QueryWrapper<Record> =
    and { w ->
        w.and { q -> q.eq("status", RecordStatus.APPROVED.name).lt("occur_at", cutoff) }
            .or { q -> q.ne("status", RecordStatus.APPROVED.name).lt("created_at", cutoff) }
    }.and { w -> w.eq("settlement", Settlement.SETTLED.name).eq("repayment", Repayment.REPAID.name) }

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
            retentionConfigMapper.insert(RetentionConfig().apply {
                this.months = months
                updatedBy = SecurityUtils.memberId()
            })
        } else {
            existing.months = months
            existing.updatedBy = SecurityUtils.memberId()
            retentionConfigMapper.updateById(existing)
        }
        return RetentionView(months, affected())
    }

    /** 各档保留期下、改过去之后会被清理的账单笔数（设置页确认弹窗用） */
    private fun affected(): Map<Int, Int> {
        val now = LocalDateTime.now()
        return ALLOWED_MONTHS.associateWith { months ->
            recordMapper.selectCount(
                QueryWrapper<Record>().eq("type", "BILL").expiredBefore(now.minusMonths(months.toLong())),
            )?.toInt() ?: 0
        }
    }

    companion object {
        const val DEFAULT_MONTHS = 3
        val ALLOWED_MONTHS = setOf(1, 3, 6, 12)
    }
}
