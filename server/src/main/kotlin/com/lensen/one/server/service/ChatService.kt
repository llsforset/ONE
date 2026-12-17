package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ConversationView
import com.lensen.one.server.dto.MessageView
import com.lensen.one.server.dto.SendMessageBody
import com.lensen.one.server.entity.Conversation
import com.lensen.one.server.entity.ConversationRead
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Message
import com.lensen.one.server.mapper.ConversationMapper
import com.lensen.one.server.mapper.ConversationReadMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.MessageMapper
import com.lensen.one.server.push.PushService
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 聊天：按对方用户 ID 建立会话；会话永久保留；消息 3 个月由定时任务硬清理。
 * 只有会话的两个人看得到：所有读写都先过 [requireParticipant]，管理员和别的成员一律按「不存在」处理。
 */
@Service
class ChatService(
    private val conversationMapper: ConversationMapper,
    private val messageMapper: MessageMapper,
    private val conversationReadMapper: ConversationReadMapper,
    private val memberMapper: MemberMapper,
    private val pushService: PushService,
    private val fileStorageService: FileStorageService,
    private val rateLimiter: LoginRateLimiter,
) {

    /** 会话列表（按最近消息时间倒序），带未读数 = 对方发来、在我已读位置之后的消息 */
    fun conversations(): List<ConversationView> {
        val me = SecurityUtils.memberId()
        val tenantId = SecurityUtils.principal().tenantId
        val isAdmin = SecurityUtils.isAdmin()
        val convs = conversationMapper.selectList(
            QueryWrapper<Conversation>()
                .and { w -> w.eq("member_low", me).or().eq("member_high", me) }
                .orderByDesc("created_at")
                .last("LIMIT $CONV_LIMIT")
        )
        if (convs.isEmpty()) return emptyList()
        val convIds = convs.mapNotNull { it.id }
        val peerIds = convs.map { if (it.memberLow == me) it.memberHigh else it.memberLow }.distinct()
        val peers = if (peerIds.isEmpty()) emptyMap() else memberMapper.selectBatchIds(peerIds).associateBy { it.id!! }

        // 批量查每个会话的最后一条消息 ID，再一次性 selectBatchIds，消除 N+1
        val lastMsgIds = messageMapper.selectMaps(
            QueryWrapper<Message>()
                .select("conversation_id AS cid, MAX(id) AS max_id")
                .`in`("conversation_id", convIds)
                .groupBy("conversation_id")
        ).mapNotNull { row ->
            val cid = (row["cid"] as? Number)?.toLong() ?: return@mapNotNull null
            val maxId = (row["max_id"] as? Number)?.toLong() ?: return@mapNotNull null
            cid to maxId
        }.toMap()
        val lastByMsgId = if (lastMsgIds.isEmpty()) emptyMap() else
            messageMapper.selectBatchIds(lastMsgIds.values.distinct()).associateBy { it.id!! }
        val lastMessages = lastMsgIds.mapValues { (_, mid) -> lastByMsgId[mid] }

        val unreadOf = messageMapper.countUnreadByMember(tenantId, me).mapNotNull { row ->
            val cid = (row["cid"] as? Number)?.toLong() ?: return@mapNotNull null
            val cnt = (row["cnt"] as? Number)?.toInt() ?: return@mapNotNull null
            cid to cnt
        }.toMap()

        return convs.map { conv ->
            val peerId = if (conv.memberLow == me) conv.memberHigh else conv.memberLow
            val peer = peers[peerId]
            val last = lastMessages[conv.id!!]
            ConversationView(
                id = conv.id!!,
                peerMemberId = peerId,
                peerName = peer?.displayName ?: "未知用户",
                peerRealName = if (isAdmin) peer?.realName?.takeIf { it.isNotBlank() } else null,
                peerChatId = peer?.chatId ?: "-",
                lastMessage = last?.preview()?.take(30),
                lastMessageAt = last?.createdAt ?: conv.createdAt,
                lastMessageId = last?.id,
                unread = unreadOf[conv.id!!] ?: 0,
            )
        }.sortedByDescending { it.lastMessageAt ?: LocalDateTime.MIN }
    }

    /** 标记「我在这个会话里读到了 messageId」（原子单调递增，不回退，且钳制在当前会话最大消息 ID 以内） */
    @Transactional
    fun markRead(conversationId: Long, messageId: Long) {
        if (messageId <= 0L) return
        val me = SecurityUtils.memberId()
        val conv = requireParticipant(conversationId, me)
        // 钳制上限：防止客户端传入异常大值（如 Long.MAX_VALUE）导致未来所有未读永久归零
        val maxInConv = messageMapper.selectList(
            QueryWrapper<Message>().select("id").eq("conversation_id", conv.id!!).orderByDesc("id").last("LIMIT 1")
        ).firstOrNull()?.id ?: return
        val targetId = minOf(messageId, maxInConv)

        val existing = conversationReadMapper.selectOne(
            QueryWrapper<ConversationRead>().eq("conversation_id", conv.id!!).eq("member_id", me)
        )
        if (existing == null) {
            try {
                conversationReadMapper.insert(ConversationRead().apply {
                    this.conversationId = conv.id!!
                    memberId = me
                    lastReadId = targetId
                })
            } catch (_: DuplicateKeyException) {
                advanceRead(conv.id!!, me, targetId)
            }
        } else if (targetId > existing.lastReadId) {
            advanceRead(conv.id!!, me, targetId)
        }
    }

    private fun advanceRead(conversationId: Long, memberId: Long, targetId: Long) {
        conversationReadMapper.update(
            null,
            UpdateWrapper<ConversationRead>()
                .eq("conversation_id", conversationId)
                .eq("member_id", memberId)
                .lt("last_read_id", targetId)
                .set("last_read_id", targetId),
        )
    }

    /** 按对方用户 ID 建立会话（已存在则直接返回；并发建会话安全复用） */
    @Transactional
    fun getOrCreateConversation(peerChatIdRaw: String): ConversationView {
        val me = SecurityUtils.memberId()
        rateLimiter.checkChatConversationAllowed(me)
        val peerChatId = peerChatIdRaw.trim().uppercase()
        val notFound = ApiException(ErrorCode.NOT_FOUND, "该用户 ID 不存在")
        val peer = memberMapper.selectOne(
            QueryWrapper<Member>().eq("chat_id", peerChatId)
        ) ?: throw notFound
        if (peer.id == me) throw ApiException(ErrorCode.BAD_REQUEST, "不能和自己建立会话")
        if (peer.tenantId != SecurityUtils.principal().tenantId) throw notFound
        if (peer.idProtected && memberMapper.selectById(me)?.idProtected != true) throw notFound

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
            try {
                conversationMapper.insert(conv)
            } catch (_: DuplicateKeyException) {
                conv = conversationMapper.selectOne(
                    QueryWrapper<Conversation>().eq("member_low", low).eq("member_high", high)
                ) ?: throw ApiException(ErrorCode.SYSTEM_ERROR)
            }
        }
        return ConversationView(
            id = conv.id!!,
            peerMemberId = peer.id!!,
            peerName = peer.displayName,
            peerRealName = if (SecurityUtils.isAdmin()) peer.realName?.takeIf { it.isNotBlank() } else null,
            peerChatId = peer.chatId ?: "-",
            lastMessage = null,
            lastMessageAt = conv.createdAt,
        )
    }

    /** 拉取消息（sinceId<=0 取最新 [MSG_LIMIT] 条；sinceId>0 取其后最多 [MSG_LIMIT] 条）；校验自己是会话参与者 */
    fun messages(conversationId: Long, sinceId: Long): List<MessageView> {
        val me = SecurityUtils.memberId()
        val conv = requireParticipant(conversationId, me)
        val rows = if (sinceId <= 0L) {
            messageMapper.selectList(
                QueryWrapper<Message>()
                    .eq("conversation_id", conv.id!!)
                    .orderByDesc("id")
                    .last("LIMIT $MSG_LIMIT")
            ).asReversed()
        } else {
            messageMapper.selectList(
                QueryWrapper<Message>()
                    .eq("conversation_id", conv.id!!)
                    .gt("id", sinceId)
                    .orderByAsc("id")
                    .last("LIMIT $MSG_LIMIT")
            )
        }
        return rows.map { toView(it, me) }
    }

    /** 发一条消息（文字、图片或语音，可以引用这个会话里的另一条）+ 异步推送提醒 */
    @Transactional
    fun send(conversationId: Long, req: SendMessageBody): MessageView {
        val me = SecurityUtils.memberId()
        rateLimiter.checkWriteAllowed(me)
        val tenantId = SecurityUtils.principal().tenantId
        val conv = requireParticipant(conversationId, me)
        val peerId = if (conv.memberLow == me) conv.memberHigh else conv.memberLow

        val msgType = req.type.trim().uppercase()
        if (msgType !in ALLOWED_TYPES) {
            throw ApiException(ErrorCode.BAD_REQUEST, "不支持的消息类型")
        }
        val isImage = msgType == "IMAGE"
        val isVoice = msgType == "VOICE"
        val content = if (isImage || isVoice) "" else req.content.trim().also {
            if (it.isEmpty()) throw ApiException(ErrorCode.BAD_REQUEST, "消息内容不能为空")
            if (it.length > CONTENT_MAX) throw ApiException(ErrorCode.BAD_REQUEST, "消息最多 $CONTENT_MAX 个字")
        }
        val filePath = if (isImage || isVoice) {
            val path = req.imagePath?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "语音消息缺少语音" else "图片消息缺少图片")
            fileStorageService.requireUploadedFile(
                relativePath = path,
                tenantId = tenantId,
                kind = if (isVoice) MediaKind.VOICE else MediaKind.IMAGE,
                notFoundMsg = if (isVoice) "语音不存在，请重新发送" else "图片不存在，请重新发送",
            )
        } else null
        val audioSec = if (isVoice) {
            (req.audioSec ?: throw ApiException(ErrorCode.BAD_REQUEST, "语音消息缺少时长"))
                .also { if (it !in 1..VOICE_MAX_SEC) throw ApiException(ErrorCode.BAD_REQUEST, "语音时长需在 1–$VOICE_MAX_SEC 秒") }
        } else null

        var quoteId: Long? = null
        var quoteName: String? = null
        var quoteText: String? = null
        req.quoteId?.let { qid ->
            val quoted = messageMapper.selectById(qid)
            if (quoted == null || quoted.conversationId != conv.id) {
                throw ApiException(ErrorCode.BAD_REQUEST, "引用的消息不在这个会话里")
            }
            quoteId = qid
            quoteName = memberMapper.selectById(quoted.senderId)?.displayName ?: "未知用户"
            quoteText = quoted.preview().take(QUOTE_MAX)
        }

        val message = Message().apply {
            this.conversationId = conv.id!!
            senderId = me
            this.content = content
            this.msgType = msgType
            this.imagePath = filePath
            this.audioSec = audioSec
            imageW = req.imageW?.takeIf { it in 1..MAX_DIM }
            imageH = req.imageH?.takeIf { it in 1..MAX_DIM }
            this.quoteId = quoteId
            this.quoteName = quoteName
            this.quoteText = quoteText
        }
        messageMapper.insert(message)
        message.createdAt = messageMapper.selectById(message.id)?.createdAt

        memberMapper.selectById(peerId)?.let { peer ->
            val senderName = memberMapper.selectById(me)?.displayName ?: "好友"
            pushAfterCommit {
                pushService.sendToMemberAsync(
                    peer,
                    "ONE 新消息",
                    "$senderName 给你发了一条消息",
                    clickData = mapOf("conversationId" to conversationId.toString()),
                )
            }
        }
        return toView(message, me)
    }

    fun messageImage(id: Long): String {
        val message = messageMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        requireParticipant(message.conversationId, SecurityUtils.memberId())
        if (!message.isImage) throw ApiException(ErrorCode.NOT_FOUND)
        return message.imagePath ?: throw ApiException(ErrorCode.NOT_FOUND)
    }

    fun messageAudio(id: Long): String {
        val message = messageMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        requireParticipant(message.conversationId, SecurityUtils.memberId())
        if (!message.isVoice) throw ApiException(ErrorCode.NOT_FOUND)
        return message.imagePath ?: throw ApiException(ErrorCode.NOT_FOUND)
    }

    private fun requireParticipant(conversationId: Long, memberId: Long): Conversation {
        val conv = conversationMapper.selectById(conversationId)
            ?: throw ApiException(ErrorCode.NOT_FOUND)
        if (conv.memberLow != memberId && conv.memberHigh != memberId) {
            throw ApiException(ErrorCode.NOT_FOUND)
        }
        return conv
    }

    private fun toView(m: Message, me: Long): MessageView = MessageView(
        id = m.id!!,
        conversationId = m.conversationId,
        senderId = m.senderId,
        mine = m.senderId == me,
        content = m.content,
        createdAt = m.createdAt,
        type = m.msgType,
        imageW = m.imageW,
        imageH = m.imageH,
        audioSec = m.audioSec,
        quoteId = m.quoteId,
        quoteName = m.quoteName,
        quoteText = m.quoteText,
    )

    private companion object {
        val ALLOWED_TYPES = setOf("TEXT", "IMAGE", "VOICE")
        const val CONTENT_MAX = 500
        const val QUOTE_MAX = 200
        const val MAX_DIM = 20_000
        const val VOICE_MAX_SEC = 60
        const val CONV_LIMIT = 200
        const val MSG_LIMIT = 500
    }
}
