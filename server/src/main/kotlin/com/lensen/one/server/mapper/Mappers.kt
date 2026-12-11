package com.lensen.one.server.mapper

import com.baomidou.mybatisplus.core.mapper.BaseMapper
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

interface TenantMapper : BaseMapper<Tenant>

interface MemberMapper : BaseMapper<Member>

interface PersonMapper : BaseMapper<Person>

interface PayeeMapper : BaseMapper<Payee>

interface ChannelMapper : BaseMapper<Channel>

interface RecordMapper : BaseMapper<Record>

interface RetentionConfigMapper : BaseMapper<RetentionConfig>

interface RefreshTokenMapper : BaseMapper<RefreshToken>

interface ReviewAssignmentMapper : BaseMapper<ReviewAssignment>

interface ConversationMapper : BaseMapper<Conversation>

interface MessageMapper : BaseMapper<Message>

interface ConversationReadMapper : BaseMapper<ConversationRead>

interface FeedbackMapper : BaseMapper<Feedback>

interface FeedbackSeenMapper : BaseMapper<FeedbackSeen>
