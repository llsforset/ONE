package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ConversationView
import com.lensen.one.server.dto.MessageView
import com.lensen.one.server.entity.Conversation
import com.lensen.one.server.entity.ConversationRead
import com.lensen.one.server.entity.Message
import com.lensen.one.server.mapper.ConversationMapper
import com.lensen.one.server.mapper.ConversationReadMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.MessageMapper
import com.lensen.one.server.push.PushService
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.security.SecurityUtils
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 聊天：按对方 chat_id 建立会话；会话永久保留；
 * 消息 3 个月由定时任务硬清理（客户端每次从服务端拉取，本地不落库 → 服务器清空即本地清空）。
 * 保密：生产环境全链路 HTTPS；服务器仅转发存储且定期清空。
 */
@Service
class ChatService(
    private val conversationMapper: ConversationMapper,
    private val messageMapper: MessageMapper,
    private val conversationReadMapper: ConversationReadMapper,
    private val memberMapper: MemberMapper,
    private val pushService: PushService,
) {
    /** 会话列表（按最近消息时间倒序），带未读数 = 对方发来、在我已读位置之后的消息 */
    fun conversations(): List<ConversationView> {
        val me = SecurityUtils.memberId()
        val convs = conversationMapper.selectList(
            QueryWrapper<Conversation>()
                .and { w -> w.eq("member_low", me).or().eq("member_high", me) }
                .orderByDesc("created_at")
        )
        if (convs.isEmpty()) return emptyList()
        val peerIds = convs.map { if (it.memberLow == me) it.memberHigh else it.memberLow }
        val peers = memberMapper.selectBatchIds(peerIds).associate { it.id!! to it }
        val lastMessages = messageMapper.selectList(
            QueryWrapper<Message>().`in`("conversation_id", convs.map { it.id!! }).orderByDesc("id")
        ).groupBy { it.conversationId }.mapValues { (_, list) -> list.maxBy { it.id!! } }

        // 未读：只取「对方发的、且晚于我各个会话里最早的已读位置」的消息，再按会话各自的已读位置过滤
        val readOf = conversationReadMapper.selectList(QueryWrapper<ConversationRead>().eq("member_id", me))
            .associate { it.conversationId to it.lastReadId }
        val unreadOf: Map<Long, Int> =
            messageMapper.selectList(
                QueryWrapper<Message>()
                    .`in`("conversation_id", convs.map { it.id!! })
                    .ne("sender_id", me)
                    .gt("id", readOf.values.minOrNull() ?: 0L)
            ).groupBy { it.conversationId }
                .mapValues { (cid, list) -> list.count { it.id!! > (readOf[cid] ?: 0L) } }

        return convs.map { conv ->
            val peerId = if (conv.memberLow == me) conv.memberHigh else conv.memberLow
            val peer = peers[peerId]
            val last = lastMessages[conv.id!!]
            ConversationView(
                id = conv.id!!,
                peerMemberId = peerId,
                peerName = peer?.displayName ?: "未知用户",
                peerChatId = peer?.chatId ?: "-",
                lastMessage = last?.content?.take(30),
                lastMessageAt = last?.createdAt ?: conv.createdAt,
                lastMessageId = last?.id,
                unread = unreadOf[conv.id!!] ?: 0,
            )
        }.sortedByDescending { it.lastMessageAt ?: java.time.LocalDateTime.MIN }
    }

    /** 标记「我在这个会话里读到了 messageId」（只往前挪，不回退） */
    @Transactional
    fun markRead(conversationId: Long, messageId: Long) {
        val me = SecurityUtils.memberId()
        val conv = requireParticipant(conversationId, me)
        val existing = conversationReadMapper.selectOne(
            QueryWrapper<ConversationRead>().eq("conversation_id", conv.id!!).eq("member_id", me)
        )
        if (existing == null) {
            try {
                conversationReadMapper.insert(ConversationRead().apply {
                    this.conversationId = conv.id!!
                    memberId = me
                    lastReadId = messageId
                })
            } catch (_: org.springframework.dao.DuplicateKeyException) {
                // 并发下已被建出：再更新一次
                conversationReadMapper.selectOne(
                    QueryWrapper<ConversationRead>().eq("conversation_id", conv.id!!).eq("member_id", me)
                )?.let { row ->
                    if (messageId > row.lastReadId) {
                        row.lastReadId = messageId
                        conversationReadMapper.updateById(row)
                    }
                }
            }
        } else if (messageId > existing.lastReadId) {
            existing.lastReadId = messageId
            conversationReadMapper.updateById(existing)
        }
    }

    /** 按对方聊天 ID 建立会话（已存在则直接返回） */
    @Transactional
    fun getOrCreateConversation(peerChatIdRaw: String): ConversationView {
        val me = SecurityUtils.memberId()
        val peerChatId = peerChatIdRaw.trim().uppercase()
        val peer = memberMapper.selectOne(
            QueryWrapper<com.lensen.one.server.entity.Member>().eq("chat_id", peerChatId)
        ) ?: throw ApiException(ErrorCode.NOT_FOUND, "该聊天 ID 不存在")
        if (peer.id == me) throw ApiException(ErrorCode.BAD_REQUEST, "不能和自己建立会话")
        if (peer.tenantId != SecurityUtils.principal().tenantId) {
            throw ApiException(ErrorCode.NOT_FOUND, "该聊天 ID 不存在") // 跨租户等同不存在，防枚举
        }

        val low = minOf(me, peer.id!!)
        val high = maxOf(me, peer.id!!)
        var conv = conversationMapper.selectOne(
            QueryWrapper<Conversation>().eq("member_low", low).eq("member_high", high)
        )
        if (conv == null) {
            conv = Conversation().apply {
                memberLow = low
                memberHigh = high
            }
            conversationMapper.insert(conv)
        }
        return ConversationView(
            id = conv.id!!,
            peerMemberId = peer.id!!,
            peerName = peer.displayName,
            peerChatId = peer.chatId ?: "-",
            lastMessage = null,
            lastMessageAt = conv.createdAt,
        )
    }

    /** 拉取消息（增量：sinceId 之后的内容）；校验自己是会话参与者 */
    fun messages(conversationId: Long, sinceId: Long): List<MessageView> {
        val me = SecurityUtils.memberId()
        val conv = requireParticipant(conversationId, me)
        val rows = messageMapper.selectList(
            QueryWrapper<Message>()
                .eq("conversation_id", conv.id!!)
                .gt("id", sinceId)
                .orderByAsc("id")
        )
        return rows.map {
            MessageView(
                id = it.id!!,
                conversationId = conversationId,
                senderId = it.senderId,
                mine = it.senderId == me,
                content = it.content,
                createdAt = it.createdAt,
            )
        }
    }

    /** 发送消息 + 推送提醒（通知不带内容） */
    @Transactional
    fun send(conversationId: Long, content: String): MessageView {
        val me = SecurityUtils.memberId()
        val conv = requireParticipant(conversationId, me)
        val peerId = if (conv.memberLow == me) conv.memberHigh else conv.memberLow

        val message = Message().apply {
            this.conversationId = conv.id!!
            senderId = me
            this.content = content.trim().take(500)
        }
        messageMapper.insert(message)

        memberMapper.selectById(peerId)?.let { peer ->
            val senderName = memberMapper.selectById(me)?.displayName ?: "好友"
            // 通知只提示「谁发来消息」，绝不带内容（隐私）；点开通知直接进到这个会话。
            // 等事务提交后再推：对方收到通知就来拉新消息，提交前推的话还拉不到
            pushAfterCommit {
                pushService.sendToMember(
                    peer,
                    "ONE 新消息",
                    "$senderName 给你发了一条消息",
                    clickData = mapOf("conversationId" to conversationId.toString()),
                )
            }
        }
        return MessageView(
            id = message.id!!,
            conversationId = conversationId,
            senderId = me,
            mine = true,
            content = message.content,
            createdAt = message.createdAt,
        )
    }

    private fun requireParticipant(conversationId: Long, memberId: Long): Conversation {
        val conv = conversationMapper.selectById(conversationId)
            ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (conv.memberLow != memberId && conv.memberHigh != memberId) {
            // 非参与者视为不存在（跨租户/越权一致处理），租户插件同样兜底
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        return conv
    }
}
