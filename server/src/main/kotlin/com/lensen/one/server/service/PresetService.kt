package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.PresetRequest
import com.lensen.one.server.dto.PresetView
import com.lensen.one.server.entity.Channel
import com.lensen.one.server.entity.Record
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 渠道（花呗、信用卡等）：租户级共享。
 * 人物不在这里维护：账目的人物就是账号，管理员直接添加时手写的姓名由 RecordService 自动建档。
 */
@Service
class PresetService(
    private val channelMapper: ChannelMapper,
    private val recordMapper: RecordMapper,
) {
    fun listChannels(): List<PresetView> {
        SecurityUtils.requireBillAccess()
        return channelMapper.selectList(QueryWrapper<Channel>().orderByAsc("id"))
            .map { PresetView(it.id!!, it.name) }
    }

    fun createChannel(name: String): PresetView {
        SecurityUtils.requireBillAccess()
        val entity = Channel().apply {
            this.name = name.trim()
            createdBy = SecurityUtils.memberId()
        }
        return try {
            channelMapper.insert(entity)
            PresetView(entity.id!!, entity.name)
        } catch (_: DuplicateKeyException) {
            throw ApiException(ErrorCode.ALREADY_EXISTS)
        }
    }

    @Transactional
    fun deleteChannel(id: Long) {
        SecurityUtils.requireBillAccess()
        channelMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        requireNotReferenced("channel_id", id)
        channelMapper.deleteById(id)
    }

    /** 渠道被账目引用时禁止删除（DB 外键同样兜底） */
    private fun requireNotReferenced(column: String, presetId: Long) {
        val usage = recordMapper.selectCount(
            QueryWrapper<Record>().eq(column, presetId)
        ) ?: 0L
        if (usage > 0) throw ApiException(ErrorCode.PRESET_IN_USE)
    }
}
