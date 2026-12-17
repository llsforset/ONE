package com.lensen.one.server.mapper

import com.baomidou.mybatisplus.annotation.InterceptorIgnore
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param
import org.apache.ibatis.annotations.Select
import com.lensen.one.server.entity.Channel
import com.lensen.one.server.entity.Conversation
import com.lensen.one.server.entity.ConversationRead
import com.lensen.one.server.entity.Feedback
import com.lensen.one.server.entity.FeedbackSeen
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Message
import com.lensen.one.server.entity.Payee
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.Record
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.entity.RetentionConfig
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.entity.Tenant

interface TenantMapper : BaseMapper<Tenant> {
    /** 串行化本租户的管理员变更操作（防止并发降级/删除导致租户变为 0 管理员） */
    @Select("SELECT id FROM tenant WHERE id = #{id} FOR UPDATE")
    fun lockById(id: Long): Long?
}

interface MemberMapper : BaseMapper<Member>

interface PersonMapper : BaseMapper<Person>

interface PayeeMapper : BaseMapper<Payee>

interface ChannelMapper : BaseMapper<Channel>

interface RecordMapper : BaseMapper<Record>

interface RetentionConfigMapper : BaseMapper<RetentionConfig>

interface RefreshTokenMapper : BaseMapper<RefreshToken>

interface ReviewAssignmentMapper : BaseMapper<ReviewAssignment>

interface ConversationMapper : BaseMapper<Conversation>

interface MessageMapper : BaseMapper<Message> {
    /** 批量统计指定成员在每个会话中的未读消息数（消除会话列表 N+1 COUNT） */
    @InterceptorIgnore(tenantLine = "true")
    @Select(
        """
        SELECT m.conversation_id AS cid, COUNT(*) AS cnt
        FROM message m
        JOIN conversation c ON c.id = m.conversation_id
        LEFT JOIN conversation_read r
          ON r.conversation_id = m.conversation_id AND r.member_id = #{memberId} AND r.tenant_id = #{tenantId}
        WHERE m.tenant_id = #{tenantId}
          AND c.tenant_id = #{tenantId}
          AND (c.member_low = #{memberId} OR c.member_high = #{memberId})
          AND m.sender_id <> #{memberId}
          AND m.id > COALESCE(r.last_read_id, 0)
        GROUP BY m.conversation_id
        """
    )
    fun countUnreadByMember(@Param("tenantId") tenantId: Long, @Param("memberId") memberId: Long): List<Map<String, Any>>
}

interface ConversationReadMapper : BaseMapper<ConversationRead>

interface FeedbackMapper : BaseMapper<Feedback>

interface FeedbackSeenMapper : BaseMapper<FeedbackSeen>
