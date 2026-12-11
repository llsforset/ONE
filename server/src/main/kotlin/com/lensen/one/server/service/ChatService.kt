package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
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
import com.lensen.one.server.security.SecurityUtils
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.file.Files

/**
 * 聊天：按对方用户 ID 建立会话；会话永久保留；
 * 消息 3 个月由定时任务硬清理（客户端每次从服务端拉取，本地不落库 → 服务器清空即本地清空）。
 * 消息有文字、图片、语音三种，都可以带一条引用。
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
        // 最后一条、未读数都按会话各自查。消息 id 是全局自增的，不能拿「所有会话里最小的已读位置」去滤，
        // 否则一个已经读到很大 id 的新会话会把另一个还没打开过的旧会话的未读全部滤掉
        val lastMessages = convs.associate { conv ->
            conv.id!! to messageMapper.selectList(
                QueryWrapper<Message>()
                    .eq("conversation_id", conv.id!!)
                    .orderByDesc("id")
                    .last("LIMIT 1")
            ).firstOrNull()
        }
        val readOf = conversationReadMapper.selectList(QueryWrapper<ConversationRead>().eq("member_id", me))
            .associate { it.conversationId to it.lastReadId }
        val unreadOf = convs.associate { conv ->
            val since = readOf[conv.id!!] ?: 0L
            conv.id!! to (messageMapper.selectCount(
                QueryWrapper<Message>()
                    .eq("conversation_id", conv.id!!)
                    .ne("sender_id", me)
                    .gt("id", since)
            ) ?: 0L).toInt()
        }

        return convs.map { conv ->
            val peerId = if (conv.memberLow == me) conv.memberHigh else conv.memberLow
            val peer = peers[peerId]
            val last = lastMessages[conv.id!!]
            ConversationView(
                id = conv.id!!,
                peerMemberId = peerId,
                peerName = peer?.displayName ?: "未知用户",
                peerRealName = if (com.lensen.one.server.security.SecurityUtils.isAdmin()) {
                    peer?.realName?.takeIf { it.isNotBlank() }
                } else null,
                peerChatId = peer?.chatId ?: "-",
                // 最后一条是图片的话写「[图片]」，不漏内容
                lastMessage = last?.preview()?.take(30),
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

    /**
     * 按对方用户 ID 建立会话（已存在则直接返回）。
     * 对方在用户 ID 保护名单里、而自己不在：回答和「不存在」一模一样（名单里的人互相不受限制）
     */
    @Transactional
    fun getOrCreateConversation(peerChatIdRaw: String): ConversationView {
        val me = SecurityUtils.memberId()
        val peerChatId = peerChatIdRaw.trim().uppercase()
        val notFound = ApiException(ErrorCode.NOT_FOUND, "该用户 ID 不存在")
        val peer = memberMapper.selectOne(
            QueryWrapper<Member>().eq("chat_id", peerChatId)
        ) ?: throw notFound
        if (peer.id == me) throw ApiException(ErrorCode.BAD_REQUEST, "不能和自己建立会话")
        if (peer.tenantId != SecurityUtils.principal().tenantId) {
            throw notFound // 跨租户等同不存在，防枚举
        }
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
        return rows.map { toView(it, me) }
    }

    /**
     * 发一条消息（文字、图片或语音，可以引用这个会话里的另一条）+ 推送提醒。
     * 通知不带内容，只提示「谁发来消息」
     */
    @Transactional
    fun send(conversationId: Long, req: SendMessageBody): MessageView {
        val me = SecurityUtils.memberId()
        val conv = requireParticipant(conversationId, me)
        val peerId = if (conv.memberLow == me) conv.memberHigh else conv.memberLow

        val isImage = req.type.equals("IMAGE", ignoreCase = true)
        val isVoice = req.type.equals("VOICE", ignoreCase = true)
        // 文字消息：去掉首尾空白后不能为空；图片、语音消息没有文字内容
        val content = if (isImage || isVoice) "" else req.content.trim().also {
            if (it.isEmpty()) throw ApiException(ErrorCode.BAD_REQUEST, "消息内容不能为空")
            if (it.length > CONTENT_MAX) throw ApiException(ErrorCode.BAD_REQUEST, "消息最多 $CONTENT_MAX 个字")
        }
        // 图片、语音只能是已经传到本服务器的文件：路径必须是上传目录里真实存在的
        val filePath = if (isImage || isVoice) {
            val path = req.imagePath?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "语音消息缺少语音" else "图片消息缺少图片")
            val exists = try {
                Files.exists(fileStorageService.open(path))
            } catch (_: ApiException) {
                false
            }
            if (!exists) throw ApiException(ErrorCode.BAD_REQUEST, if (isVoice) "语音不存在，请重新发送" else "图片不存在，请重新发送")
            path
        } else null
        // 语音时长：1–60 秒。客户端是按住说话，录不出负数和几分钟，给个范围就行
        val audioSec = if (isVoice) {
            (req.audioSec ?: throw ApiException(ErrorCode.BAD_REQUEST, "语音消息缺少时长"))
                .also { if (it !in 1..VOICE_MAX_SEC) throw ApiException(ErrorCode.BAD_REQUEST, "语音时长需在 1–$VOICE_MAX_SEC 秒") }
        } else null
        // 引用：只能引用这个会话里的消息。记下当时的快照，原消息以后被清理了引用也看得懂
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
            msgType = when {
                isImage -> "IMAGE"
                isVoice -> "VOICE"
                else -> "TEXT"
            }
            this.imagePath = filePath
            this.audioSec = audioSec
            // 宽高只用来让客户端先留好位置，给个合理的范围就行
            imageW = req.imageW?.takeIf { it in 1..MAX_DIM }
            imageH = req.imageH?.takeIf { it in 1..MAX_DIM }
            this.quoteId = quoteId
            this.quoteName = quoteName
            this.quoteText = quoteText
        }
        messageMapper.insert(message)
        // 发送时间在库里是默认值（CURRENT_TIMESTAMP），插完对象上还没有：取回来带上。
        // 客户端发完直接用这条返回的消息画气泡（不再另拉一次列表），没有它就不显示时间、日期分隔线也排不进去
        message.createdAt = messageMapper.selectById(message.id)?.createdAt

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
        return toView(message, me)
    }

    /** 取一条消息的图片：先校验自己是会话参与者 */
    fun messageImage(id: Long): String {
        val message = messageMapper.selectById(id) ?: throw ApiException(ErrorCode.NOT_FOUND)
        requireParticipant(message.conversationId, SecurityUtils.memberId())
        if (!message.isImage) throw ApiException(ErrorCode.NOT_FOUND)
        return message.imagePath ?: throw ApiException(ErrorCode.NOT_FOUND)
    }

    /** 取一条消息的语音：同样先校验自己是会话参与者 */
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
            // 非参与者视为不存在（跨租户/越权一致处理），租户插件同样兜底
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
        const val CONTENT_MAX = 500
        /** 引用摘要的长度上限 */
        const val QUOTE_MAX = 200
        /** 图片宽高的上限（像素）：再大就是乱填的 */
        const val MAX_DIM = 20_000
        /** 语音最长多少秒（和微信一样 60 秒） */
        const val VOICE_MAX_SEC = 60
    }
}
