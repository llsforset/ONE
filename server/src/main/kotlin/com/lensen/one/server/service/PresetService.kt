package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.PersonCreateRequest
import com.lensen.one.server.dto.PresetView
import com.lensen.one.server.entity.Channel
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.PersonVisibility
import com.lensen.one.server.entity.Record
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.PersonVisibilityMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 人物 / 渠道预设管理。
 * 人物支持按成员分配可见性（visibleAll=false 时仅名单内成员可见），防止联系人名单泄漏；
 * 渠道（支付宝/微信等）为租户级共享，不做可见性控制。
 */
@Service
class PresetService(
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val recordMapper: RecordMapper,
    private val personVisibilityMapper: PersonVisibilityMapper,
    private val memberMapper: MemberMapper,
) {
    fun listPersons(): List<PresetView> {
        val principal = SecurityUtils.principal()
        val all = personMapper.selectList(QueryWrapper<Person>().orderByAsc("id"))
        if (principal.role == "ADMIN") return all.map { PresetView(it.id!!, it.name) }
        // 普通成员：仅可见「全租户共享」+「分配给自己」的人物
        val myIds = personVisibilityMapper
            .selectList(QueryWrapper<PersonVisibility>().eq("member_id", principal.memberId))
            .map { it.personId }
            .toSet()
        return all.filter { it.visibleAll || it.id in myIds }.map { PresetView(it.id!!, it.name) }
    }

    /** 仅管理员可创建人物并分配可见范围 */
    fun createPerson(req: PersonCreateRequest): PresetView {
        val entity = Person().apply {
            name = req.name.trim()
            visibleAll = req.visibleAll
            createdBy = SecurityUtils.memberId()
        }
        val personId = try {
            personMapper.insert(entity)
            entity.id!!
        } catch (_: DuplicateKeyException) {
            throw ApiException(ErrorCode.ALREADY_EXISTS)
        }
        if (!req.visibleAll) {
            if (req.memberIds.isEmpty()) {
                throw ApiException(ErrorCode.BAD_REQUEST, "非共享人物需至少指定一名可见成员")
            }
            val tenantId = SecurityUtils.principal().tenantId
            val tenantMemberIds = memberMapper
                .selectList(QueryWrapper<Member>().eq("tenant_id", tenantId))
                .mapNotNull { it.id }
                .toSet()
            val invalid = req.memberIds.filter { it !in tenantMemberIds }
            if (invalid.isNotEmpty()) {
                throw ApiException(ErrorCode.BAD_REQUEST, "存在不属于本租户的成员")
            }
            req.memberIds.distinct().forEach { memberId ->
                personVisibilityMapper.insert(PersonVisibility().apply {
                    this.personId = personId
                    this.memberId = memberId
                })
            }
        }
        return PresetView(personId, entity.name)
    }

    @Transactional
    fun deletePerson(id: Long) {
        // 先按当前租户确认资源存在（跨租户访问在这里被租户插件拦成 404）
        personMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        requireNotReferenced("person_id", id)
        personMapper.deleteById(id)
    }

    fun listChannels(): List<PresetView> =
        channelMapper.selectList(QueryWrapper<Channel>().orderByAsc("id"))
            .map { PresetView(it.id!!, it.name) }

    fun createChannel(name: String): PresetView {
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
        channelMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        requireNotReferenced("channel_id", id)
        channelMapper.deleteById(id)
    }

    /** 预设被账目引用时禁止删除（DB 外键同样兜底） */
    private fun requireNotReferenced(column: String, presetId: Long) {
        val usage = recordMapper.selectCount(
            QueryWrapper<Record>().eq(column, presetId)
        ) ?: 0L
        if (usage > 0) throw ApiException(ErrorCode.PRESET_IN_USE)
    }
}
