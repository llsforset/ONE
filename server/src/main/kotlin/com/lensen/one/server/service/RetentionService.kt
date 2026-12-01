package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.RetentionView
import com.lensen.one.server.entity.RetentionConfig
import com.lensen.one.server.mapper.RetentionConfigMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** 账目保留期配置：管理员可改（1/3/6/12 个月），默认 3 个月 */
@Service
class RetentionService(
    private val retentionConfigMapper: RetentionConfigMapper,
) {
    fun get(): RetentionView {
        val cfg = retentionConfigMapper.selectList(QueryWrapper<RetentionConfig>()).firstOrNull()
        return RetentionView(cfg?.months ?: DEFAULT_MONTHS)
    }

    @Transactional
    fun update(months: Int): RetentionView {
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
        return RetentionView(months)
    }

    companion object {
        const val DEFAULT_MONTHS = 3
        val ALLOWED_MONTHS = setOf(1, 3, 6, 12)
    }
}
