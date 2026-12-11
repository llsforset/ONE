package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.PersonSuggestion
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.Record
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.stereotype.Service
import java.sql.Timestamp
import java.time.LocalDateTime

/**
 * 关联人的预选名单（记一笔、改账单时选关联人用）：这个团队里出现过的关联人，
 * 账号人物的显示名取账号当前的昵称。最近记过账的排在前面
 */
@Service
class PersonService(
    private val personMapper: PersonMapper,
    private val recordMapper: RecordMapper,
    private val memberMapper: MemberMapper,
) {

    fun suggestions(): List<PersonSuggestion> {
        SecurityUtils.requireBillAccess()
        // 从预选里删掉过的手写姓名不列
        // 每个人物最近一次记账的时间：用来排序
        val lastUsed: Map<Long, LocalDateTime> = recordMapper.selectMaps(
            QueryWrapper<Record>().select("person_id AS pid, MAX(created_at) AS t").isNotNull("person_id").groupBy("person_id")
        ).mapNotNull { row ->
            val pid = (row["pid"] as? Number)?.toLong() ?: return@mapNotNull null
            pid to when (val t = row["t"]) {
                is LocalDateTime -> t
                is Timestamp -> t.toLocalDateTime()
                else -> LocalDateTime.MIN
            }
        }.toMap()
        val persons = personMapper.selectList(QueryWrapper<Person>().eq("hidden", false))
        // 账号人物的显示名来自账号当前的昵称。member 表不走租户插件，只查这批人物挂着的账号
        val memberIds = persons.mapNotNull { it.memberId }.distinct()
        val names = if (memberIds.isEmpty()) emptyMap() else memberMapper.selectList(
            QueryWrapper<Member>().`in`("id", memberIds)
        ).associate { it.id!! to it.displayName }
        return persons.map { p ->
            PersonSuggestion(id = p.id!!, name = p.memberId?.let { names[it] } ?: p.name, memberId = p.memberId)
        }.sortedWith(compareByDescending<PersonSuggestion> { lastUsed[it.id] ?: LocalDateTime.MIN }.thenBy { it.name })
    }

    /**
     * 从关联人预选里删掉一个手写的姓名（账号对应的删不了）。账单上记着的关联人不变；
     * 以后再输入一次这个姓名，它会回到名单（见 RecordService.manualPerson）
     */
    fun remove(id: Long) {
        SecurityUtils.requireBillAccess()
        val person = personMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (person.memberId != null) throw ApiException(ErrorCode.BAD_REQUEST, "账号对应的关联人不能从名单里删掉")
        person.hidden = true
        personMapper.updateById(person)
    }
}
