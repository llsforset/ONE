package com.lensen.one.data

import io.ktor.http.HttpMethod
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.time.Clock

/**
 * 阴阳界面的「假服务器」。
 *
 * 在解锁页输入保护密码之后进来的，是一套看起来一模一样的界面，但数据全在这里生成，
 * 增删改都只改内存里的这份，**一个请求都不发给真服务器**（ApiClient 在 [active] 的时候把所有接口转到这里）。
 *
 * 假界面照的是「报销视图」的样子（只有报销；和只有报销视图的成员一样，没有切换视图的按钮，
 * 底下只有「费用报销」一个按钮），而且除了聊天，别的地方都是空的：没有报销单、没有反馈，总览和审核页也都是空的。
 * 聊天还是原来那几段假对话（周洁 / 吴强 / 郑楠，按存在本机的种子生成，每次进来看到的都是同一批）。
 * 在假界面里提的报销单、提的反馈只进内存，退出去就没了。
 * 账单相关的接口（记一笔、提交账单、渠道、关联人、保留期）一律拒绝，看不出这是个记账的工具。
 *
 * 没锁屏的时候假界面里照样收真通知（长连接不断）。配戏的是周洁那个会话：最后一条永远是她「刚刚」发来的
 * 「一会儿有空不」，真通知一来它就重新算没看过——打开假 App 看到的是一条刚到的新消息，和通知对得上
 */
object DecoyBackend {
    /** 现在是不是假界面 */
    @kotlin.concurrent.Volatile
    var active = false
        private set

    private val mutex = Mutex()
    @kotlin.concurrent.Volatile
    private var world: DecoyWorld? = null

    /** 进假界面。identity 是真实账号的样子（昵称、角色、聊天 ID 照着显示，数据不照） */
    suspend fun enter(store: TokenStore, identity: MemberInfo?) = mutex.withLock {
        val seed = store.readDecoySeed() ?: Random.nextLong().also { store.writeDecoySeed(it) }
        // 拿到了真实账号就照着它重新生成一份；没拿到（启动时离线）就沿用上一次的
        if (identity != null || world == null) world = DecoyWorld(seed, identity)
        active = true
    }

    suspend fun leave() = mutex.withLock {
        active = false
        world = null
        uploads.clear()
    }

    /** 假界面里的「我」 */
    fun me(): MemberInfo = world?.me ?: DecoyWorld(0L, null).me

    /** 回答一个接口请求；出错和真服务器一样抛 ApiException */
    suspend fun request(method: HttpMethod, path: String, body: String?): JsonElement = mutex.withLock {
        (world ?: DecoyWorld(0L, null)).handle(method, path, body)
    }

    /** 假界面里收到真的通知了：那条「刚刚」发来的消息重新算没看过 */
    suspend fun onNotice() = mutex.withLock { world?.pokeLure() }

    /** 点开真通知时假界面里该打开的会话：就是那条「一会儿有空不」所在的（还没进过假界面就没有） */
    fun lureConversationId(): Long? = world?.lureConversationId()

    /** 假界面里自己上传的文件（比如按住说话录的那段、发的图片、报销材料）：按路径记在内存里，退出假界面清空 */
    private val uploads = mutableMapOf<String, ByteArray>()

    suspend fun keepUpload(path: String, bytes: ByteArray) = mutex.withLock {
        uploads[path] = bytes
    }

    /** 假界面里的文件：按消息/单据关联的上传路径原样返回；查不到时返回占位单据图 */
    suspend fun bytes(path: String): ByteArray = mutex.withLock {
        val resolved = world?.resolveMediaPath(path) ?: path
        uploads[resolved] ?: uploads[path] ?: RECEIPT_PNG
    }
}

/** 假界面里的全部数据 + 每个接口怎么答（都在内存里） */
private class DecoyWorld(val seed: Long, identity: MemberInfo?) {
    private val admin = identity?.role == "ADMIN"

    var me = MemberInfo(
        id = ME_ID,
        username = identity?.username ?: "me001",
        displayName = identity?.displayName ?: "我",
        role = if (admin) "ADMIN" else "MEMBER",
        tenantId = TENANT_ID,
        tenantName = identity?.tenantName ?: "我的账本",
        chatId = identity?.chatId ?: "K7M2X9PQ",
        // 邀请码是假的：拿着它去真服务器加入不了
        joinCode = if (admin) randomCode(Random(seed xor 0x5ea1)) else null,
        // 「我」是报销视图（member.simpleView）：新账号的默认样子，界面上没有切换视图的按钮
        simpleView = true,
        // 推送走哪条路照真实账号的来：进出假界面时通知的路数不能变（变了会掉一阵通知）
        pushSse = identity?.pushSse ?: false,
        emasPush = identity?.emasPush ?: false,
    )

    // 另外三个人是为了那几段假聊天；名单里都是报销视图（新账号的默认样子）。
    // 用户 ID 和假聊天里显示的是同一个（用户管理里能直接看到）
    private val chatIds = mapOf(
        MEMBER_ZHOU to randomCode(Random(seed xor 11)),
        MEMBER_WU to randomCode(Random(seed xor 12)),
        MEMBER_ZHENG to randomCode(Random(seed xor 13)),
    )

    private val members = mutableListOf(
        MemberBrief(ME_ID, me.username, me.displayName, me.role, simpleView = true, chatId = me.chatId),
        MemberBrief(MEMBER_ZHOU, "zhoujie", "周洁", "MEMBER", simpleView = true, chatId = chatIds[MEMBER_ZHOU]),
        MemberBrief(MEMBER_WU, "wuqiang", "吴强", "MEMBER", simpleView = true, chatId = chatIds[MEMBER_WU]),
        MemberBrief(MEMBER_ZHENG, "zhengnan", "郑楠", "MEMBER", simpleView = true, chatId = chatIds[MEMBER_ZHENG]),
    )

    /** 报销单：进来的时候是空的，假界面里自己提的才进来 */
    private val records = mutableListOf<RecordView>()
    private var nextId = 910_000_000L

    /** 审核分配：成员 → 审他的管理员；没有记录 = 不指派（所有管理员都能审） */
    private val reviewers = mutableMapOf<Long, Long>()

    /** 假界面里提的反馈：进来的时候也是空的 */
    private val feedback = mutableListOf<FeedbackView>()
    private var nextFeedbackId = 940_000_000L

    private class Chat(val id: Long, val peerId: Long, val messages: MutableList<MessageView>, var lastRead: Long)

    private val chats = mutableListOf<Chat>()
    private var nextChatId = 920_000_000L
    private var nextMessageId = 930_000_000L
    /** 假消息 id -> 上传文件路径（用于按 /api/chat/messages/{id}/(image|audio) 找回原字节） */
    private val messageMedia = mutableMapOf<Long, String>()

    /** 配戏的那个会话，和它最后一条永远「刚刚」的消息（见类说明） */
    private var lureChat: Chat? = null
    private var lureId = 0L

    init {
        seedChats()
    }

    // ---------- 生成数据 ----------

    /**
     * 假聊天：几个人很自然地聊最近 AI 的趋势（迭代有多快、生成效果、会不会抢饭碗、价格）。
     * 不提具体的产品名和日期，免得说错；聊的都是谁都能接上话的泛泛感受
     */
    private fun seedChats() {
        val zhou = Chat(nextChatId++, MEMBER_ZHOU, mutableListOf(), 0L)
        zhou.messages += message(zhou, MEMBER_ZHOU, "你最近还自己写代码吗", 26 * 60 + 40)
        zhou.messages += message(zhou, ME_ID, "简单的都丢给 AI 了，自己只看逻辑对不对", 26 * 60 + 36)
        zhou.messages += message(zhou, MEMBER_ZHOU, "一样，我现在连正则都懒得自己写", 26 * 60 + 33)
        zhou.messages += message(zhou, ME_ID, "哈哈正则最适合它", 26 * 60 + 30)
        zhou.messages += message(zhou, MEMBER_ZHOU, "主要是迭代太猛了，感觉一个月一个样", 26 * 60 + 5)
        zhou.messages += message(zhou, ME_ID, "是，上半年觉得已经够用了，下半年又换了一茬", 25 * 60 + 58)
        zhou.messages += message(zhou, MEMBER_ZHOU, "视频生成看了没，昨天刷到一条完全看不出是生成的", 25 * 60 + 50)
        zhou.messages += message(zhou, ME_ID, "看了，光影和手指都挑不出毛病", 25 * 60 + 44)
        zhou.messages += message(zhou, MEMBER_ZHOU, "还有那种给个目标它自己去查资料、写文档的", 68)
        zhou.messages += message(zhou, ME_ID, "那种还不太稳，偶尔自己绕进死胡同", 64)
        zhou.messages += message(zhou, MEMBER_ZHOU, "方向是对的，再迭代两版估计能干活了", 61)
        // 最后几条还没看
        zhou.messages += message(zhou, MEMBER_ZHOU, "算力也在抢，大厂都在囤卡", 59)
        zhou.messages += message(zhou, MEMBER_ZHOU, "我们公司都开始推 AI 客服了，说能顶一半的人工", 55)
        zhou.lastRead = zhou.messages[9].id
        // 这条永远排在最后、时间永远是「刚刚」：真通知一来重新算没看过
        lureChat = zhou
        lureId = nextMessageId
        zhou.messages += message(zhou, MEMBER_ZHOU, LURE_TEXT, 0)
        val wu = Chat(nextChatId++, MEMBER_WU, mutableListOf(), 0L)
        wu.messages += message(wu, ME_ID, "新出的那个模型你试了没", 2 * 1440 + 70)
        wu.messages += message(wu, MEMBER_WU, "试了，写代码比上一版强不少，一次就能跑通", 2 * 1440 + 66)
        wu.messages += message(wu, ME_ID, "价格呢", 2 * 1440 + 62)
        wu.messages += message(wu, MEMBER_WU, "又降了，同样的事比年初便宜好多", 2 * 1440 + 58)
        wu.messages += message(wu, ME_ID, "照这个速度小团队也玩得起了", 2 * 1440 + 52)
        wu.messages += message(wu, MEMBER_WU, "是，以前想都不敢想", 2 * 1440 + 50)
        wu.messages += message(wu, MEMBER_WU, "不过做设计的朋友有点愁，简单的图现在直接生成了", 2 * 1440 + 44)
        wu.messages += message(wu, ME_ID, "会用工具的人反而更吃香，关键是想法", 2 * 1440 + 38)
        wu.lastRead = wu.messages.last().id
        val zheng = Chat(nextChatId++, MEMBER_ZHENG, mutableListOf(), 0L)
        zheng.messages += message(zheng, MEMBER_ZHENG, "周末那个 AI 分享会你去不去", 4 * 1440 + 130)
        zheng.messages += message(zheng, ME_ID, "去，正好想听听 agent 落地这块", 4 * 1440 + 124)
        zheng.messages += message(zheng, MEMBER_ZHENG, "我也去，到时候碰头", 4 * 1440 + 120)
        zheng.messages += message(zheng, MEMBER_ZHENG, "说实话今年这波比去年猛太多，每个月都有新东西", 4 * 1440 + 118)
        zheng.messages += message(zheng, ME_ID, "已经麻了，看到新发布都懒得点进去", 4 * 1440 + 112)
        zheng.messages += message(zheng, MEMBER_ZHENG, "哈哈懂，先让别人踩坑", 4 * 1440 + 110)
        zheng.lastRead = zheng.messages.last().id
        chats += zhou
        chats += wu
        chats += zheng
    }

    /** minutesAgo 分钟前的一条消息 */
    private fun message(chat: Chat, sender: Long, text: String, minutesAgo: Int): MessageView =
        MessageView(
            id = nextMessageId++, conversationId = chat.id, senderId = sender, mine = sender == ME_ID,
            content = text, createdAt = ago(minutesAgo),
        )

    private fun chatView(chat: Chat): ConversationView {
        val peer = members.firstOrNull { it.id == chat.peerId }
        val msgs = served(chat)
        val last = msgs.lastOrNull()
        return ConversationView(
            id = chat.id, peerMemberId = chat.peerId,
            peerName = peer?.displayName ?: "未知用户", peerChatId = peer?.let { chatIds[it.id] } ?: "-",
            lastMessage = last?.summary?.take(30), lastMessageAt = last?.createdAt, lastMessageId = last?.id,
            unread = msgs.count { it.senderId != ME_ID && it.id > chat.lastRead },
        )
    }

    /** 给出去的消息：那条配戏的时间永远是「现在」 */
    private fun served(chat: Chat): List<MessageView> {
        if (chat !== lureChat || lureId == 0L) return chat.messages
        return chat.messages.map { if (it.id == lureId) it.copy(createdAt = now()) else it }
    }

    /** 真的通知来了：把配戏消息移到末尾并赋予新 id、重新算没看过（确保消息 id 严格递增） */
    fun pokeLure() {
        val chat = lureChat ?: return
        val idx = chat.messages.indexOfFirst { it.id == lureId }
        if (idx >= 0) {
            val freshId = nextMessageId++
            val updated = chat.messages.removeAt(idx).copy(id = freshId, createdAt = now())
            chat.messages += updated
            lureId = freshId
            if (chat.lastRead >= lureId) chat.lastRead = lureId - 1
        }
    }

    fun resolveMediaPath(requestPath: String): String? {
        val seg = requestPath.substringBefore('?').trim('/').split('/')
        // /api/chat/messages/{id}/image 或 /audio
        if (seg.size == 5 && seg[1] == "chat" && seg[2] == "messages") {
            val id = seg[3].toLongOrNull() ?: return null
            return messageMedia[id]
        }
        // /api/records/{id}/image 或 /api/records/{id}/image/{index}
        if ((seg.size == 4 || seg.size == 5) && seg[1] == "records" && seg[3] == "image") {
            val id = seg[2].toLongOrNull() ?: return null
            val idx = seg.getOrNull(4)?.toIntOrNull() ?: 0
            return records.firstOrNull { it.id == id }?.imagePaths?.getOrNull(idx)
        }
        return null
    }

    fun lureConversationId(): Long = lureChat?.id ?: 0L

    // ---------- 回答接口 ----------

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun handle(method: HttpMethod, path: String, body: String?): JsonElement {
        val route = path.substringBefore('?')
        val q = path.substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        val seg = route.trim('/').split('/')
        return when (seg.getOrNull(1)) {
            "auth" -> when (seg.getOrNull(2)) {
                "me" -> ok(me)
                "profile" -> {
                    val b = decode<ProfileBody>(body)
                    me = me.copy(displayName = b.displayName)
                    members[0] = members[0].copy(displayName = b.displayName)
                    ok(ProfileView(me.displayName, me.chatId))
                }
                "password" -> ok(Unit)
                "push-sse" -> {
                    me = me.copy(pushSse = decode<PushSseBody>(body).sse)
                    ok(me)
                }
                "logout" -> ok(Unit)
                "refresh" -> ok(TokenResponse("decoy-access", "decoy-refresh", me))
                else -> unknown(method, path)
            }
            // 账单相关的一律拒绝（假界面是报销视图的样子）。渠道给个空名单：审核页会来取，取不到界面就报错了
            "persons", "payees", "retention" -> requireBillAccess()
            "channels" -> ok(emptyList<PresetView>())
            "records" -> records(method, seg, q, body)
            "review-assignments" -> when (method) {
                HttpMethod.Get -> ok(members.filter { it.role == "MEMBER" }.map { m ->
                    val adminId = reviewers[m.id]
                    ReviewAssignmentView(m.id, m.displayName, adminId, adminId?.let { a -> members.firstOrNull { it.id == a }?.displayName })
                })
                HttpMethod.Put -> {
                    val memberId = seg.getOrNull(2)?.toLongOrNull() ?: throw ApiException(40001, "成员不存在")
                    val adminId = decode<AssignBody>(body).adminId
                    if (adminId == null) reviewers.remove(memberId) else reviewers[memberId] = adminId
                    ok(Unit)
                }
                else -> unknown(method, path)
            }
            "feedback" -> when {
                // 红点只在真界面里有（假界面的主界面不问这个数），「看过了」也就不用记
                seg.getOrNull(2) == "unread" -> ok(FeedbackUnread(0))
                seg.getOrNull(2) == "seen" -> ok(Unit)
                method == HttpMethod.Get -> ok(feedback)
                method == HttpMethod.Post -> {
                    val content = decode<FeedbackBody>(body).content.trim()
                    if (content.isEmpty()) throw ApiException(40001, "请填写反馈内容")
                    val row = FeedbackView(
                        id = nextFeedbackId++, memberId = ME_ID, memberName = me.displayName,
                        memberRealName = if (admin) members[0].realName else null,
                        content = content.take(1000), createdAt = now(),
                    )
                    feedback.add(0, row)
                    ok(row)
                }
                else -> unknown(method, path)
            }
            "members" -> when {
                method == HttpMethod.Get -> ok(members)
                method == HttpMethod.Post -> {
                    val b = decode<CreateUserBody>(body)
                    // 新账号默认是报销视图，和真服务器一样
                    val created = MemberBrief(newId(), b.username.trim(), b.displayName.trim(), b.role, simpleView = true)
                    members += created
                    ok(created)
                }
                // 用户 ID 保护名单：假界面里名单是空的，加也加不进去（和真服务器「不存在」一个说法），看不出什么
                seg.size >= 3 && seg[2] == "id-protection" -> when (method) {
                    HttpMethod.Get -> ok(emptyList<ProtectedIdView>())
                    HttpMethod.Post -> throw ApiException(40401, "该用户 ID 不存在")
                    else -> ok(Unit)
                }
                seg.size == 4 && seg[3] == "role" -> {
                    val id = seg[2].toLong()
                    val b = decode<RoleBody>(body)
                    val i = members.indexOfFirst { it.id == id }
                    if (i >= 0) members[i] = members[i].copy(role = b.role)
                    ok(Unit)
                }
                seg.size == 4 && seg[3] == "real-name" -> {
                    val i = members.indexOfFirst { it.id == seg[2].toLongOrNull() }
                    if (i < 0) throw ApiException(40401, "成员不存在")
                    members[i] = members[i].copy(realName = decode<RealNameBody>(body).realName.trim().ifEmpty { null })
                    ok(members[i])
                }
                seg.size == 4 && seg[3] == "simple-view" -> {
                    val b = decode<SimpleViewBody>(body)
                    val i = members.indexOfFirst { it.id == seg[2].toLongOrNull() }
                    if (i >= 0) members[i] = members[i].copy(simpleView = b.simpleView)
                    ok(Unit)
                }
                method == HttpMethod.Delete -> {
                    val id = seg.getOrNull(2)?.toLongOrNull()
                    if (id == ME_ID) throw ApiException(40001, "不能删除自己的账号")
                    members.removeAll { it.id == id }
                    ok(Unit)
                }
                else -> unknown(method, path)
            }
            "chat" -> when (seg.getOrNull(2)) {
                "conversations" -> when {
                    method == HttpMethod.Get -> ok(chats.map(::chatView))
                    method == HttpMethod.Post -> {
                        val b = decode<CreateConversationBody>(body)
                        val wanted = b.peerChatId.trim().uppercase()
                        val peer = members.firstOrNull { it.id != ME_ID && chatIds[it.id] == wanted }
                            ?: throw ApiException(40401, "该用户 ID 不存在")
                        ok(chatView(chats.firstOrNull { it.peerId == peer.id } ?: Chat(nextChatId++, peer.id, mutableListOf(), 0L).also { chats += it }))
                    }
                    seg.size == 5 && seg[4] == "read" -> {
                        val b = decode<ReadBody>(body)
                        chats.firstOrNull { it.id == seg[3].toLong() }?.let { if (b.messageId > it.lastRead) it.lastRead = b.messageId }
                        ok(Unit)
                    }
                    else -> unknown(method, path)
                }
                "messages" -> when {
                    method == HttpMethod.Get -> {
                        val chat = chats.firstOrNull { it.id == (q["conversationId"]?.toLongOrNull() ?: 0L) }
                            ?: throw ApiException(40401, "会话不存在")
                        val since = q["sinceId"]?.toLongOrNull() ?: 0L
                        ok(served(chat).filter { it.id > since })
                    }
                    method == HttpMethod.Post -> {
                        val b = decode<SendMessageBody>(body)
                        val chat = chats.firstOrNull { it.id == b.conversationId } ?: throw ApiException(40001, "会话不存在")
                        val isImage = b.type.equals("IMAGE", ignoreCase = true)
                        val isVoice = b.type.equals("VOICE", ignoreCase = true)
                        val content = if (isImage || isVoice) "" else b.content.trim().also {
                            if (it.isEmpty()) throw ApiException(40001, "消息内容不能为空")
                            if (it.length > 500) throw ApiException(40001, "消息最多 500 个字")
                        }
                        var quoteId: Long? = null
                        var quoteName: String? = null
                        var quoteText: String? = null
                        b.quoteId?.let { qid ->
                            val quoted = chat.messages.firstOrNull { it.id == qid } ?: throw ApiException(40001, "引用的消息不在这个会话里")
                            quoteId = qid
                            quoteName = members.firstOrNull { it.id == quoted.senderId }?.displayName ?: "未知用户"
                            quoteText = quoted.summary.take(200)
                        }
                        val sent = message(chat, ME_ID, content, 0).copy(
                            type = if (isImage) "IMAGE" else if (isVoice) "VOICE" else "TEXT",
                            imageW = b.imageW, imageH = b.imageH,
                            audioSec = b.audioSec,
                            quoteId = quoteId, quoteName = quoteName, quoteText = quoteText,
                        )
                        if ((isImage || isVoice) && !b.imagePath.isNullOrBlank()) {
                            messageMedia[sent.id] = b.imagePath
                        }
                        chat.messages += sent
                        ok(sent)
                    }
                    else -> unknown(method, path)
                }
                else -> unknown(method, path)
            }
            "app" -> ok(AppUpdateInfo(hasUpdate = false, versionName = AppMeta.VERSION_NAME, versionCode = AppMeta.VERSION_CODE))
            "uploads" -> ok(UploadView("decoy/${Clock.System.now().toEpochMilliseconds()}.jpg", "image/jpeg"))
            else -> unknown(method, path)
        }
    }

    /**
     * 假界面里的报销单：日历、未来列表、我的提交、待审核 / 已审核、报销总览都从内存里这一份按条件给；
     * 账单相关的（全部账单、当前未还）和账单的审批、改账单一律拒绝
     */
    private fun records(method: HttpMethod, seg: List<String>, q: Map<String, String>, body: String?): JsonElement {
        val id = seg.getOrNull(2)?.toLongOrNull()
        return when (method) {
            HttpMethod.Get -> when {
                // 月视图把全部记录给出去，页面自己按日期挑
                q.containsKey("month") -> ok(all())
                q.containsKey("future") -> ok(all().filter { (it.occurAt ?: "") >= today().toString() })
                // 审核页的两个列表只有管理员拿得到；假界面里只有报销单会走到审核
                q.containsKey("pending") -> ok(expensesForAdmin().filter { it.status == "PENDING" })
                q.containsKey("reviewed") -> ok(expensesForAdmin().filter { it.status != "PENDING" })
                q.containsKey("mine") -> ok(records.filter { it.type == "EXPENSE" }.sortedByDescending { it.createdAt ?: "" })
                q.containsKey("expenses") -> ok(records.filter { it.type == "EXPENSE" && it.status == "APPROVED" })
                id == null -> requireBillAccess()
                else -> ok(find(id))
            }
            HttpMethod.Post -> when (seg.getOrNull(3)) {
                "approve", "reject" -> review(id, seg[3], body)
                else -> create(decode(body))
            }
            HttpMethod.Put -> when (seg.getOrNull(3)) {
                // 改结算状态：假界面里只有报销单能改
                null -> {
                    val i = indexOf(id)
                    if (records[i].type != "EXPENSE") requireBillAccess()
                    decode<UpdateBillBody>(body).settlement?.let { records[i] = records[i].copy(settlement = it) }
                    ok(records[i])
                }
                else -> requireBillAccess()
            }
            HttpMethod.Delete -> {
                records.removeAll { it.id == id }
                ok(Unit)
            }
            else -> unknown(method, "records")
        }
    }

    /** 审核页的两个列表用的：只有管理员拿得到；假界面里只有报销单会走到审核 */
    private fun expensesForAdmin(): List<RecordView> {
        if (!admin) throw ApiException(40301, "没有权限")
        return records.filter { it.type == "EXPENSE" }
    }

    /** 审核一张报销单（管理员点的）：通过 = 待结算；驳回要填原因。只改内存里的状态 */
    private fun review(id: Long?, action: String, body: String?): JsonElement {
        if (!admin) throw ApiException(40301, "没有权限")
        val i = indexOf(id)
        val r = records[i]
        if (r.type != "EXPENSE" || r.status != "PENDING") throw ApiException(40001, "该报销单不在待审核状态")
        records[i] = if (action == "approve") {
            r.copy(status = "APPROVED", settlement = "UNSETTLED", approvedByName = me.displayName)
        } else {
            val reason = decode<RejectBody>(body).reason.trim()
            if (reason.isEmpty()) throw ApiException(40001, "请填写驳回原因")
            r.copy(status = "REJECTED", rejectReason = reason)
        }
        return ok(records[i])
    }

    private fun create(b: CreateRecordBody): JsonElement {
        if (b.type.equals("EXPENSE", ignoreCase = true)) {
            if (b.title.isNullOrBlank()) throw ApiException(40001, "请填写报销事由")
            val created = RecordView(
                id = newId(), type = "EXPENSE", title = b.title, personName = b.title,
                status = "PENDING", amount = b.amount?.toDoubleOrNull() ?: 0.0, channelName = "-",
                occurAt = b.occurAt, imagePaths = b.imagePaths.orEmpty(),
                submittedByMemberId = ME_ID, submittedByName = me.displayName, createdAt = now(),
            )
            records += created
            return ok(created)
        }
        requireBillAccess()
    }

    // ---------- 小工具 ----------

    /** 假界面里的报销单，按时间排 */
    private fun all(): List<RecordView> = records.sortedWith(compareBy({ it.occurAt ?: "" }))

    private fun find(id: Long?): RecordView = records.firstOrNull { it.id == id } ?: throw ApiException(40401, "记录不存在")

    private fun indexOf(id: Long?): Int = records.indexOfFirst { it.id == id }.also { if (it < 0) throw ApiException(40401, "记录不存在") }

    /** 和真服务器同一句话 */
    private fun requireBillAccess(): Nothing = throw ApiException(40301, "这个账号用的是报销视图，不能记账")

    private inline fun <reified T> decode(body: String?): T = json.decodeFromString(body ?: "{}")

    private inline fun <reified T> ok(data: T): JsonElement = buildJsonObject {
        put("code", 0)
        put("message", "ok")
        put("data", json.encodeToJsonElement(data))
    }

    private fun unknown(method: HttpMethod, path: String): JsonElement {
        AppLog.d("decoy", "no handler: $method $path")
        throw ApiException(50000, "服务暂时不可用，请稍后再试")
    }

    private fun newId(): Long = ++nextId

    private fun now(): String = format(Clock.System.now().toEpochMilliseconds())

    /** 毫秒时间戳 → yyyy-MM-dd HH:mm:ss（本机时区） */
    private fun format(epochMillis: Long): String {
        val t = kotlinx.datetime.Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
        return "${t.date} ${t.hour.two()}:${t.minute.two()}:${((epochMillis / 1000) % 60).toInt().two()}"
    }

    private fun today(): LocalDate = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date

    /** minutesAgo 分钟前的时刻 */
    private fun ago(minutesAgo: Int): String {
        return format(Clock.System.now().toEpochMilliseconds() - minutesAgo * 60_000L)
    }
}

private fun Int.two(): String = if (this < 10) "0$this" else "$this"

private fun randomCode(random: Random): String = (1..8).map { CODE_CHARS[random.nextInt(CODE_CHARS.length)] }.joinToString("")

private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/** 假界面里那条永远「刚刚」发来的消息 */
private const val LURE_TEXT = "一会儿有空不"

// ---------- 编号：都取很大、和真服务器不会撞上的数 ----------

private const val ME_ID = 900_000_000L
private const val TENANT_ID = 900_001L
private const val MEMBER_ZHOU = 900_000_101L
private const val MEMBER_WU = 900_000_102L
private const val MEMBER_ZHENG = 900_000_103L
/** 假界面里的「材料截图」：一张 180x240 的单据样子的 png */
private val RECEIPT_PNG = byteArrayOf(-119,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82,0,0,0,-76,0,0,0,-16,8,2,0,0,0,38,102,-39,31,0,0,2,70,73,68,65,84,120,-38,-19,-36,-79,13,-128,32,20,69,81,-90,-93,-80,100,74,10,-121,50,86,22,-18,-96,-83,-123,37,1,-65,-100,-101,55,-127,57,-63,-122,-112,-50,99,55,123,93,-14,9,12,14,-125,-61,-32,48,56,12,14,-125,-61,-32,48,56,12,14,-125,-61,12,14,-125,-61,-70,-30,-72,-12,-117,-32,16,28,-126,67,112,8,14,-63,33,56,4,7,28,112,-64,1,7,28,112,-64,33,56,4,-121,-32,16,28,-126,67,112,8,14,-63,1,7,28,-83,113,-28,-68,76,59,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,-105,125,4,-121,-32,16,28,-126,67,112,8,14,56,-32,-128,3,14,56,-32,-128,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,-63,33,56,20,19,71,-83,-85,117,-98,-109,67,126,43,-126,67,112,8,14,-63,-31,-77,-62,1,7,28,112,-64,1,-121,-32,16,28,-126,67,112,8,14,-63,33,56,4,7,28,112,-72,9,-26,38,-104,-109,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,56,-32,16,28,-126,67,112,8,14,-63,33,56,-98,-71,103,5,-121,-32,-128,3,14,56,-32,-128,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,56,-32,16,28,-126,67,-47,113,120,-95,-53,-101,96,114,114,-64,1,7,28,112,-64,33,56,4,-121,-32,16,28,-126,67,112,8,14,-63,1,7,28,112,-64,1,7,28,112,8,14,-63,-95,-24,56,-36,-53,114,19,76,78,14,56,-32,-128,3,14,56,4,-121,-32,16,28,-126,67,112,8,14,-63,33,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,20,29,-121,123,86,112,8,14,56,-32,-128,3,14,56,4,-121,-32,16,28,-126,67,112,8,14,-63,33,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,20,29,-121,23,-70,-68,9,38,39,7,28,112,-64,1,7,28,-126,67,112,8,14,-63,33,56,4,-121,-32,16,28,112,-64,1,7,28,112,-64,1,-121,-32,24,-45,86,-54,-89,6,7,28,112,-64,1,7,28,112,-64,1,7,28,112,8,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,4,-121,-32,16,28,-126,67,112,-64,1,7,28,112,-64,1,71,91,28,54,-37,-32,48,56,12,14,-125,-61,-32,48,56,12,14,-125,-61,-32,48,56,12,14,51,56,12,14,107,-80,27,-39,112,-81,-47,77,85,-14,9,0,0,0,0,73,69,78,68,-82,66,96,-126)
