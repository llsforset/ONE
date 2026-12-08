package com.lensen.one.data

import io.ktor.http.HttpMethod
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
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
 * 在解锁页输入保护密码之后进来的，是一套看起来一模一样的界面，但数据全在这里生成：一堆假的待办和聊天，
 * 增删改都只改内存里的这份，**一个请求都不发给真服务器**（ApiClient 在 [active] 的时候把所有接口转到这里）。
 * 数据按一个存在本机的种子生成：每次进来看到的都是同一批。
 * 假界面用的是简洁视图（和真界面里管理员指定的那种是同一套）：只有消息、待办、我。
 * 账目 / 审核的接口和真服务器一样拒绝，所以假界面里没有账单，看不出这是个记账工具。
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

    fun leave() {
        active = false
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

    /** 假界面里自己上传的文件（比如按住说话录的那段）：按路径记在内存里 */
    private val uploads = mutableMapOf<String, ByteArray>()

    fun keepUpload(path: String, bytes: ByteArray) {
        uploads[path] = bytes
    }

    /** 假界面里的文件：自己上传过的原样给回去（不然自己录的语音、发的图放不出来）；别的路径都给同一张占位图 */
    fun bytes(path: String): ByteArray = uploads[path] ?: RECEIPT_PNG
}

/** 假界面里的全部数据 + 每个接口怎么答（都在内存里） */
private class DecoyWorld(val seed: Long, identity: MemberInfo?) {
    private val admin = identity?.role == "ADMIN"

    /** 每个种子的日期整体前后挪几天，两台手机上的假数据看起来不是同一份 */
    private val shift = ((seed % 5) - 2).toInt()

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
        simpleView = true,
    )

    private val members = mutableListOf(
        // 假界面用的就是简洁视图
        MemberBrief(ME_ID, me.username, me.displayName, me.role, simpleView = true),
        MemberBrief(MEMBER_ZHOU, "zhoujie", "周洁", "MEMBER"),
        MemberBrief(MEMBER_WU, "wuqiang", "吴强", "MEMBER"),
        MemberBrief(MEMBER_ZHENG, "zhengnan", "郑楠", "MEMBER"),
    )

    private val chatIds = mapOf(
        MEMBER_ZHOU to randomCode(Random(seed xor 11)),
        MEMBER_WU to randomCode(Random(seed xor 12)),
        MEMBER_ZHENG to randomCode(Random(seed xor 13)),
    )

    private val records = mutableListOf<RecordView>()
    private var nextId = 910_000_000L

    private class Chat(val id: Long, val peerId: Long, val messages: MutableList<MessageView>, var lastRead: Long)

    private val chats = mutableListOf<Chat>()
    private var nextChatId = 920_000_000L
    private var nextMessageId = 930_000_000L

    /** 配戏的那个会话，和它最后一条永远「刚刚」的消息（见类说明） */
    private var lureChat: Chat? = null
    private var lureId = 0L

    init {
        seedRecords()
        seedChats()
    }

    // ---------- 生成数据 ----------

    private class TodoRow(
        val title: String,
        val day: Int,
        val hour: Int,
        val minute: Int = 0,
        val note: String? = null,
        val repeat: String = "NONE",
        /** 跨几天的待办：到第几天为止 */
        val endDay: Int? = null,
        val done: Boolean = false,
        val remind: Boolean = false,
    )

    private fun seedRecords() {
        val jitter = Random(seed xor 77)
        val todos = listOf(
            TodoRow("给妈妈打电话", -40, 9, done = true),
            TodoRow("取快递", -33, 20, note = "小区南门驿站", done = true),
            TodoRow("预约体检", -27, 10, 30, note = "市一院体检中心", done = true),
            TodoRow("换床单", -24, 19, repeat = "WEEKLY"),
            TodoRow("背 20 个单词", -52, 8, repeat = "DAILY", remind = true),
            TodoRow("交电费", -20, 9, repeat = "MONTHLY", remind = true),
            TodoRow("整理衣柜", -18, 14, note = "换季的衣服收起来", done = true),
            TodoRow("买牛奶和鸡蛋", -15, 18, 30, repeat = "WEEKLY"),
            TodoRow("剪头发", -12, 11, done = true),
            TodoRow("洗车", -10, 16, done = true),
            TodoRow("还图书馆的书", -8, 9, 30, note = "两本，已经逾期一天", done = true),
            TodoRow("备份电脑文件", -6, 21, repeat = "MONTHLY"),
            TodoRow("交物业费", -4, 10, note = "半年 1800", done = true, remind = true),
            TodoRow("项目结项材料", -3, 9, note = "汇总表发给财务", endDay = 2),
            TodoRow("订周末的餐厅", -2, 12, 30, done = true),
            TodoRow("取干洗的衣服", -1, 17, 45),
            TodoRow("买牙膏", 0, 9),
            TodoRow("整理发票", 0, 14, note = "上个月出差的车票"),
            TodoRow("查体检报告", 0, 20),
            TodoRow("预约牙医", 1, 10),
            TodoRow("修水龙头", 2, 18, note = "厨房的，垫圈老化了"),
            TodoRow("续交话费", 3, 9, remind = true),
            TodoRow("买生日礼物", 5, 13, note = "爸的，下周三生日", remind = true),
            TodoRow("出差：上海", 7, 9, note = "周四晚上回", endDay = 9),
            TodoRow("打扫阳台", 11, 19, 30),
            TodoRow("买火车票", 13, 10, note = "月底回家的高铁"),
            TodoRow("换空调滤网", 16, 16),
            TodoRow("交网费", 19, 11, remind = true),
            TodoRow("检查轮胎气压", 22, 9),
            TodoRow("洗窗帘", 25, 20),
            TodoRow("整理通讯录", 29, 15),
            TodoRow("买洗衣液", 32, 10),
            TodoRow("预约洗牙", 38, 9),
            TodoRow("给花换盆", 41, 16),
        )
        val today = today()
        todos.forEach { t ->
            val occur = at(t.day, t.hour, t.minute)
            val doneDates = when {
                t.repeat == "NONE" -> if (t.done && (t.day + shift) < 0) listOf(occur.take(10)) else emptyList()
                else -> repeatDone(occur, t.repeat, today)
            }
            records += RecordView(
                id = newId(), type = "TODO", title = t.title,
                personName = "-", amount = 0.0, channelName = "-",
                occurAt = occur,
                endAt = t.endDay?.let { at(it, 18, 0) },
                remindAt = if (t.remind) occur else null,
                note = t.note,
                submittedByMemberId = ME_ID,
                submittedByName = me.displayName,
                createdAt = at(t.day - 2, 10, jitter.nextInt(60)),
                repeat = t.repeat,
                doneDates = doneDates,
            )
        }
    }

    /** 重复待办从开始到今天之前，每一次基本都是做过的；每 7 次漏 1 次，看着像真人 */
    private fun repeatDone(occur: String, rule: String, today: LocalDate): List<String> {
        val done = mutableListOf<String>()
        var k = 0
        while (k < 400) {
            val date = DateMath.repeatAt(occur, rule, k).take(10)
            if (date >= today.toString()) break
            if (k % 7 != 5) done += date
            k++
        }
        return done
    }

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

    /** 真的通知来了：这条重新算没看过（时间本来就每次都是现在） */
    fun pokeLure() {
        lureChat?.let { if (it.lastRead >= lureId) it.lastRead = lureId - 1 }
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
                "refresh" -> ok(TokenResponse("decoy-access", "decoy-refresh", me))
                else -> unknown(method, path)
            }
            // 账目 / 审核相关：假界面是简洁视图，和真服务器一样拒绝
            "channels", "persons", "payees", "review-assignments", "retention" -> requireBillAccess()
            "records" -> records(method, seg, q, body)
            "members" -> when {
                method == HttpMethod.Get -> ok(members)
                method == HttpMethod.Post -> {
                    val b = decode<CreateUserBody>(body)
                    val created = MemberBrief(newId(), b.username.trim(), b.displayName.trim(), b.role)
                    members += created
                    ok(created)
                }
                seg.size == 4 && seg[3] == "role" -> {
                    val id = seg[2].toLong()
                    val b = decode<RoleBody>(body)
                    val i = members.indexOfFirst { it.id == id }
                    if (i >= 0) members[i] = members[i].copy(role = b.role)
                    ok(Unit)
                }
                seg.size == 4 && seg[3] == "simple-view" -> {
                    val b = decode<SimpleViewBody>(body)
                    val id = seg[2].toLong()
                    val i = members.indexOfFirst { it.id == id }
                    if (i >= 0) members[i] = members[i].copy(simpleView = b.simpleView)
                    // 给自己关掉的话，界面和真界面一样直接退出重新登录；再进来还是简洁视图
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
                            ?: throw ApiException(40401, "该聊天 ID 不存在")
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
                        // 那条配戏的永远排在最后：自己发的插在它前面
                        val lureAt = if (chat === lureChat) chat.messages.indexOfFirst { it.id == lureId } else -1
                        if (lureAt >= 0) chat.messages.add(lureAt, sent) else chat.messages += sent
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
     * 和真服务器一个口径：简洁视图的日历、未来列表只有待办，
     * 其余账目 / 审核的接口（待审核、已审核、我的提交、当前未还、审批、改账单）一律拒绝
     */
    private fun records(method: HttpMethod, seg: List<String>, q: Map<String, String>, body: String?): JsonElement {
        val id = seg.getOrNull(2)?.toLongOrNull()
        return when (method) {
            HttpMethod.Get -> when {
                // 月视图把全部记录给出去，页面自己按日期挑
                q.containsKey("month") -> ok(all())
                q.containsKey("future") -> ok(all().filter { (it.occurAt ?: "") >= today().toString() })
                id == null -> requireBillAccess()
                else -> ok(find(id))
            }
            HttpMethod.Post -> when (seg.getOrNull(3)) {
                "approve", "reject" -> requireBillAccess()
                else -> create(decode(body))
            }
            HttpMethod.Put -> when (seg.getOrNull(3)) {
                "todo" -> {
                    val i = indexOf(id)
                    val r = records[i]
                    val b = decode<UpdateTodoBody>(body)
                    records[i] = r.copy(
                        title = b.title ?: r.title, remark = b.remark ?: r.remark, occurAt = b.occurAt ?: r.occurAt,
                        endAt = if (b.clearEnd == true) null else b.endAt ?: r.endAt,
                        remindAt = if (b.clearRemind == true) null else b.remindAt ?: r.remindAt,
                        note = b.note ?: r.note, repeat = b.repeat ?: r.repeat,
                    )
                    ok(records[i])
                }
                "done" -> {
                    val i = indexOf(id)
                    val b = decode<DoneBody>(body)
                    val r = records[i]
                    records[i] = r.copy(doneDates = if (b.done) (r.doneDates + b.date).distinct().sorted() else r.doneDates - b.date)
                    ok(records[i])
                }
                // 改账单
                else -> requireBillAccess()
            }
            HttpMethod.Delete -> {
                records.removeAll { it.id == id }
                ok(Unit)
            }
            else -> unknown(method, "records")
        }
    }

    private fun create(b: CreateRecordBody): JsonElement {
        if (!b.type.equals("TODO", ignoreCase = true)) requireBillAccess()
        val created = RecordView(
            id = newId(), type = "TODO", title = b.title, personName = "-", amount = 0.0, channelName = "-",
            occurAt = b.occurAt, endAt = b.endAt, remindAt = b.remindAt, remark = b.remark, note = b.note,
            repeat = b.repeat ?: "NONE",
            submittedByMemberId = ME_ID, submittedByName = me.displayName, createdAt = now(),
        )
        records += created
        return ok(created)
    }

    // ---------- 小工具 ----------

    /** 简洁视图里只有自己的待办 */
    private fun all(): List<RecordView> = records.sortedWith(compareBy({ it.occurAt ?: "" }))

    private fun find(id: Long?): RecordView = records.firstOrNull { it.id == id } ?: throw ApiException(40401, "记录不存在")

    private fun indexOf(id: Long?): Int = records.indexOfFirst { it.id == id }.also { if (it < 0) throw ApiException(40401, "记录不存在") }

    /** 和真服务器同一句话 */
    private fun requireBillAccess(): Nothing = throw ApiException(40301, "这个账号只开了聊天和待办功能")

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

    /** 相对今天第 offset 天的某个时刻（offset 带上这个种子的整体偏移） */
    private fun at(offsetDays: Int, hour: Int, minute: Int): String =
        format(today().plus((offsetDays + shift).toLong(), DateTimeUnit.DAY), hour, minute, 0)

    /** minutesAgo 分钟前的时刻 */
    private fun ago(minutesAgo: Int): String {
        return format(Clock.System.now().toEpochMilliseconds() - minutesAgo * 60_000L)
    }
}

private fun format(date: LocalDate, hour: Int, minute: Int, second: Int): String =
    "$date ${hour.two()}:${minute.two()}:${second.two()}"

private fun Int.two(): String = if (this < 10) "0$this" else "$this"

private fun randomCode(random: Random): String = (1..8).map { CODE_CHARS[random.nextInt(CODE_CHARS.length)] }.joinToString("")

private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/** 假界面里那条永远「刚刚」发来的消息 */
private const val LURE_TEXT = "一会儿有空不"

/** 重复待办的第 k 次是哪天（和界面上的算法一致） */
private object DateMath {
    private val units: Map<String, DateTimeUnit.DateBased> = mapOf(
        "DAILY" to DateTimeUnit.DAY, "WEEKLY" to DateTimeUnit.WEEK, "MONTHLY" to DateTimeUnit.MONTH, "YEARLY" to DateTimeUnit.YEAR,
    )

    fun repeatAt(anchor: String, rule: String, k: Int): String {
        val unit = units[rule] ?: return anchor
        val date = runCatching { LocalDate.parse(anchor.take(10)) }.getOrNull() ?: return anchor
        return format(date.plus(k.toLong(), unit), anchor.substring(11, 13).toInt(), anchor.substring(14, 16).toInt(), 0)
    }
}

// ---------- 编号：都取很大、和真服务器不会撞上的数 ----------

private const val ME_ID = 900_000_000L
private const val TENANT_ID = 900_001L
private const val MEMBER_ZHOU = 900_000_101L
private const val MEMBER_WU = 900_000_102L
private const val MEMBER_ZHENG = 900_000_103L
/** 假界面里的「材料截图」：一张 180x240 的单据样子的 png */
private val RECEIPT_PNG = byteArrayOf(-119,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82,0,0,0,-76,0,0,0,-16,8,2,0,0,0,38,102,-39,31,0,0,2,70,73,68,65,84,120,-38,-19,-36,-79,13,-128,32,20,69,81,-90,-93,-80,100,74,10,-121,50,86,22,-18,-96,-83,-123,37,1,-65,-100,-101,55,-127,57,-63,-122,-112,-50,99,55,123,93,-14,9,12,14,-125,-61,-32,48,56,12,14,-125,-61,-32,48,56,12,14,-125,-61,12,14,-125,-61,-70,-30,-72,-12,-117,-32,16,28,-126,67,112,8,14,-63,33,56,4,7,28,112,-64,1,7,28,112,-64,33,56,4,-121,-32,16,28,-126,67,112,8,14,-63,1,7,28,-83,113,-28,-68,76,59,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,-105,125,4,-121,-32,16,28,-126,67,112,8,14,56,-32,-128,3,14,56,-32,-128,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,-63,33,56,20,19,71,-83,-85,117,-98,-109,67,126,43,-126,67,112,8,14,-63,-31,-77,-62,1,7,28,112,-64,1,-121,-32,16,28,-126,67,112,8,14,-63,33,56,4,7,28,112,-72,9,-26,38,-104,-109,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,56,-32,16,28,-126,67,112,8,14,-63,33,56,-98,-71,103,5,-121,-32,-128,3,14,56,-32,-128,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,56,-32,16,28,-126,67,-47,113,120,-95,-53,-101,96,114,114,-64,1,7,28,112,-64,33,56,4,-121,-32,16,28,-126,67,112,8,14,-63,1,7,28,112,-64,1,7,28,112,8,14,-63,-95,-24,56,-36,-53,114,19,76,78,14,56,-32,-128,3,14,56,4,-121,-32,16,28,-126,67,112,8,14,-63,33,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,20,29,-121,123,86,112,8,14,56,-32,-128,3,14,56,4,-121,-32,16,28,-126,67,112,8,14,-63,33,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,20,29,-121,23,-70,-68,9,38,39,7,28,112,-64,1,7,28,-126,67,112,8,14,-63,33,56,4,-121,-32,16,28,112,-64,1,7,28,112,-64,1,-121,-32,24,-45,86,-54,-89,6,7,28,112,-64,1,7,28,112,-64,1,7,28,112,8,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,4,-121,-32,16,28,-126,67,112,-64,1,7,28,112,-64,1,71,91,28,54,-37,-32,48,56,12,14,-125,-61,-32,48,56,12,14,-125,-61,-32,48,56,12,14,51,56,12,14,107,-80,27,-39,112,-81,-47,77,85,-14,9,0,0,0,0,73,69,78,68,-82,66,96,-126)
