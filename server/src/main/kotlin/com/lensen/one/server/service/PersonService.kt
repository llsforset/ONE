package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.dto.PersonSuggestion
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.Record
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RecordMapper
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
        val persons = personMapper.selectList(QueryWrapper<Person>())
        // 账号人物的显示名来自账号当前的昵称
        val names = if (persons.any { it.memberId != null }) {
            memberMapper.selectList(QueryWrapper<Member>()).associate { it.id!! to it.displayName }
        } else emptyMap()
        return persons.map { p ->
            PersonSuggestion(id = p.id!!, name = p.memberId?.let { names[it] } ?: p.name, memberId = p.memberId)
        }.sortedWith(compareByDescending<PersonSuggestion> { lastUsed[it.id] ?: LocalDateTime.MIN }.thenBy { it.name })
    }
}
