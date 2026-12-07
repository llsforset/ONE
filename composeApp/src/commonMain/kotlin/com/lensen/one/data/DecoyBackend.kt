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
 * 在解锁页输入保护密码之后进来的，是一套看起来一模一样的界面，但数据全在这里生成：一堆假的待办、账单、聊天，
 * 增删改都只改内存里的这份，**一个请求都不发给真服务器**（ApiClient 在 [active] 的时候把所有接口转到这里）。
 * 数据按一个存在本机的种子生成：每次进来看到的都是同一批。
 */
object DecoyBackend {
    /** 现在是不是假界面 */
    @kotlin.concurrent.Volatile
    var active = false
        private set

    private val mutex = Mutex()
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

    /** 假界面里自己上传的文件（比如按住说话录的那段）：按路径记在内存里 */
    private val uploads = mutableMapOf<String, ByteArray>()

    fun keepUpload(path: String, bytes: ByteArray) {
        uploads[path] = bytes
    }

    /** 假界面里的文件：自己上传过的原样给回去（不然自己录的语音放不出来），账目材料、聊天图片都是同一张「单据」 */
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
        personId = PERSON_OWN,
    )

    private val channels = listOf(PresetView(1, "微信"), PresetView(2, "支付宝"), PresetView(3, "银行卡"), PresetView(4, "现金"))

    private val members = mutableListOf(
        MemberBrief(ME_ID, me.username, me.displayName, me.role),
        MemberBrief(MEMBER_ZHOU, "zhoujie", "周洁", "MEMBER"),
        MemberBrief(MEMBER_WU, "wuqiang", "吴强", "MEMBER"),
        MemberBrief(MEMBER_ZHENG, "zhengnan", "郑楠", "MEMBER"),
    )

    private val chatIds = mapOf(
        MEMBER_ZHOU to randomCode(Random(seed xor 11)),
        MEMBER_WU to randomCode(Random(seed xor 12)),
        MEMBER_ZHENG to randomCode(Random(seed xor 13)),
    )

    private class Person(val id: Long, val name: String, val memberId: Long? = null)

    private val persons = mutableListOf(
        Person(PERSON_LI, "李伟"),
        Person(PERSON_WANG, "王芳"),
        Person(PERSON_LIU, "刘洋"),
        Person(PERSON_CHEN, "陈静"),
        Person(PERSON_ZHAO, "赵磊"),
        Person(PERSON_ZHANG, "张鹏"),
        Person(PERSON_OWN, me.displayName, ME_ID),
        Person(PERSON_ZHOU, "周洁", MEMBER_ZHOU),
        Person(PERSON_WU, "吴强", MEMBER_WU),
        Person(PERSON_ZHENG, "郑楠", MEMBER_ZHENG),
    )

    private val records = mutableListOf<RecordView>()
    private var nextId = 910_000_000L
    private var retentionMonths = 3
    private val assignments = mutableMapOf(MEMBER_ZHOU to ME_ID, MEMBER_ZHENG to ME_ID)

    private class Chat(val id: Long, val peerId: Long, val messages: MutableList<MessageView>, var lastRead: Long)

    private val chats = mutableListOf<Chat>()
    private var nextChatId = 920_000_000L
    private var nextMessageId = 930_000_000L

    init {
        seedRecords()
        seedChats()
    }

    // ---------- 生成数据 ----------

    private class BillRow(
        val person: Long,
        val channel: Int,
        val amount: Double,
        /** 转账日 / 还款日：相对今天的天数 */
        val occur: Int,
        val repay: Int,
        val settled: Boolean,
        val repaid: Boolean,
        val remark: String? = null,
        val image: Boolean = false,
    )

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
        // 别人名下已生效的账单（管理员看得到）
        val others = listOf(
            BillRow(PERSON_LI, 1, 2500.00, -38, -24, true, true),
            BillRow(PERSON_WANG, 3, 1800.50, -30, -16, true, true, "上个月的货款", image = true),
            BillRow(PERSON_LIU, 2, 3200.00, -21, -7, true, false),
            BillRow(PERSON_CHEN, 4, 450.00, -9, 3, false, false),
            BillRow(PERSON_ZHAO, 2, 1280.00, -5, 10, false, false),
            BillRow(PERSON_LI, 3, 890.00, -2, 20, false, false),
            BillRow(PERSON_WANG, 1, 1500.00, 1, 15, false, false),
            BillRow(PERSON_LIU, 4, 300.00, 6, 19, false, false),
            BillRow(PERSON_WU, 2, 2200.00, 13, 27, false, false, "项目二期的尾款"),
            BillRow(PERSON_ZHANG, 1, 980.00, -60, -45, true, true),
            BillRow(PERSON_CHEN, 3, 760.00, -47, -33, true, true),
        )
        // 自己名下的账单（两种角色都有）
        val own = listOf(
            BillRow(PERSON_OWN, 1, 600.00, -14, -9, true, true),
            BillRow(PERSON_OWN, 2, 128.00, -3, 8, false, false),
            BillRow(PERSON_OWN, 4, 2000.00, 4, 18, false, false, "房租"),
        )
        if (admin) {
            (others + own).forEach { records += bill(it, "APPROVED", at(it.repay, 12, 0)) }
            // 成员提交来、还没审的
            records += bill(BillRow(PERSON_WU, 1, 1350.00, -1, 12, false, false, image = true), "PENDING", null, MEMBER_WU)
            records += bill(BillRow(PERSON_ZHOU, 2, 480.00, 0, 12, false, false), "PENDING", null, MEMBER_ZHOU)
            records += bill(
                BillRow(PERSON_ZHENG, 4, 999.00, -12, 12, false, false, image = true), "REJECTED", null, MEMBER_ZHENG,
                "金额和截图对不上",
            )
        } else {
            // 成员端：自己经手过的账，外加一条待审核、一条被驳回的提交
            own.forEachIndexed { i, row ->
                records += bill(row, if (i == 2) "PENDING" else "APPROVED", if (i == 2) null else at(row.repay, 12, 0))
            }
            records += bill(BillRow(PERSON_OWN, 3, 720.00, -22, -8, false, false), "APPROVED", at(-8, 12, 0))
            records += bill(BillRow(PERSON_OWN, 1, 88.00, -9, 12, false, false), "REJECTED", null, null, "截图看不清金额")
        }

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

    private fun bill(row: BillRow, status: String, repayAt: String?, submittedBy: Long? = null, rejectReason: String? = null): RecordView {
        val person = persons.first { it.id == row.person }
        val submitter = submittedBy ?: ME_ID
        // 成员端的账单不带结算、还款状态
        val memberView = !admin
        return RecordView(
            id = newId(), type = "BILL", status = status,
            settlement = if (memberView || status != "APPROVED") null else if (row.settled) "SETTLED" else "UNSETTLED",
            repayment = if (memberView || status != "APPROVED") null else if (row.repaid) "REPAID" else "UNPAID",
            personId = person.id, personName = person.name, personMemberId = person.memberId,
            channelId = row.channel.toLong(), channelName = channels[row.channel - 1].name,
            amount = row.amount, occurAt = at(row.occur, 10, 30), repayAt = repayAt,
            remark = row.remark,
            imagePath = if (row.image) "decoy/receipt.png" else null,
            rejectReason = rejectReason,
            submittedByMemberId = submitter,
            submittedByName = members.firstOrNull { it.id == submitter }?.displayName ?: me.displayName,
            approvedByName = if (status == "APPROVED") me.displayName else null,
            createdAt = notLaterThanNow(at(row.occur, 9, 15)),
        )
    }

    private fun seedChats() {
        val zhou = Chat(nextChatId++, MEMBER_ZHOU, mutableListOf(), 0L)
        zhou.messages += message(zhou, MEMBER_ZHOU, "下周的团建你去吗", 13 * 60 + 20)
        zhou.messages += message(zhou, ME_ID, "应该去，看排班", 13 * 60 + 19)
        zhou.messages += message(zhou, MEMBER_ZHOU, "好，去的话周三前跟我说", 65)
        zhou.messages += message(zhou, MEMBER_ZHOU, "顺便把上次那张发票拍给我", 64)
        zhou.lastRead = zhou.messages[1].id
        val wu = Chat(nextChatId++, MEMBER_WU, mutableListOf(), 0L)
        wu.messages += message(wu, ME_ID, "上次借你的书看完了没", 2 * 1440 + 70)
        wu.messages += message(wu, MEMBER_WU, "看完了，明天带给你", 2 * 1440 + 67)
        wu.messages += message(wu, ME_ID, "行", 2 * 1440 + 66)
        wu.lastRead = wu.messages.last().id
        chats += zhou
        chats += wu
    }

    /** minutesAgo 分钟前的一条消息 */
    private fun message(chat: Chat, sender: Long, text: String, minutesAgo: Int): MessageView =
        MessageView(
            id = nextMessageId++, conversationId = chat.id, senderId = sender, mine = sender == ME_ID,
            content = text, createdAt = ago(minutesAgo),
        )

    private fun chatView(chat: Chat): ConversationView {
        val peer = members.firstOrNull { it.id == chat.peerId }
        val last = chat.messages.lastOrNull()
        return ConversationView(
            id = chat.id, peerMemberId = chat.peerId,
            peerName = peer?.displayName ?: "未知用户", peerChatId = peer?.let { chatIds[it.id] } ?: "-",
            lastMessage = last?.summary?.take(30), lastMessageAt = last?.createdAt, lastMessageId = last?.id,
            unread = chat.messages.count { it.senderId != ME_ID && it.id > chat.lastRead },
        )
    }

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
                    // 自己的账号人物跟着改昵称
                    persons.indices.filter { persons[it].id == PERSON_OWN }.forEach { persons[it] = Person(PERSON_OWN, me.displayName, ME_ID) }
                    ok(ProfileView(me.displayName, me.chatId))
                }
                "password" -> ok(Unit)
                "refresh" -> ok(TokenResponse("decoy-access", "decoy-refresh", me))
                else -> unknown(method, path)
            }
            "channels" -> ok(channels)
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
                else -> unknown(method, path)
            }
            "review-assignments" -> when {
                method == HttpMethod.Get -> ok(
                    members.filter { it.role == "MEMBER" }.map { m ->
                        ReviewAssignmentView(m.id, m.displayName, assignments[m.id], assignments[m.id]?.let { a -> members.firstOrNull { it.id == a }?.displayName })
                    }
                )
                method == HttpMethod.Put -> {
                    val b = decode<AssignBody>(body)
                    val id = seg[2].toLong()
                    if (b.adminId == null) assignments.remove(id) else assignments[id] = b.adminId
                    ok(Unit)
                }
                else -> unknown(method, path)
            }
            "retention" -> when (method) {
                HttpMethod.Get -> ok(retention())
                HttpMethod.Put -> {
                    retentionMonths = decode<RetentionBody>(body).months
                    ok(retention())
                }
                else -> unknown(method, path)
            }
            "persons" -> ok(
                persons.map { p ->
                    PersonSuggestion(p.id, p.memberId?.let { m -> members.firstOrNull { it.id == m }?.displayName } ?: p.name, p.memberId)
                }.sortedWith(
                    compareByDescending<PersonSuggestion> { p -> records.filter { it.personId == p.id }.maxOfOrNull { it.createdAt ?: "" } }
                        .thenBy { it.name }
                )
            )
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
                        ok(chat.messages.filter { it.id > since })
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

    private fun retention() = RetentionView(
        retentionMonths,
        mapOf("1" to 2, "3" to 0, "6" to 0, "12" to 0).mapValues { (k, v) -> if (k.toInt() >= retentionMonths) v else 0 },
    )

    private fun records(method: HttpMethod, seg: List<String>, q: Map<String, String>, body: String?): JsonElement {
        val id = seg.getOrNull(2)?.toLongOrNull()
        return when (method) {
            HttpMethod.Get -> when {
                // 月视图把全部记录给出去，页面自己按日期挑
                q.containsKey("month") -> ok(all().map(::view))
                q.containsKey("future") -> ok(all().filter { (it.occurAt ?: "") >= today().toString() }.map(::view))
                q.containsKey("pending") -> ok(all().filter { it.type == "BILL" && it.status == "PENDING" }.map(::view))
                q.containsKey("reviewed") -> ok(all().filter { it.type == "BILL" && it.status != "PENDING" && it.submittedByMemberId != ME_ID }.map(::view))
                q.containsKey("mine") -> ok(all().filter { it.submittedByMemberId == ME_ID }.map(::view))
                seg.getOrNull(2) == "outstanding" -> ok(
                    all().filter { it.type == "BILL" && it.status == "APPROVED" && it.repayment == "UNPAID" }
                        .groupBy { it.personId }
                        .map { (pid, group) ->
                            OutstandingView(pid, group.first().personName, group.size, group.sumOf { it.amount }, group.count { (it.repayAt ?: "") < now() })
                        }.sortedByDescending { it.amount }
                )
                seg.getOrNull(2) == "unpaid" -> ok(all().filter { it.type == "BILL" && it.status == "APPROVED" && it.repayment == "UNPAID" })
                else -> ok(view(find(id)))
            }
            HttpMethod.Post -> when (seg.getOrNull(3)) {
                "approve" -> {
                    val i = indexOf(id)
                    val b = decode<ApproveBody>(body)
                    val r = records[i]
                    records[i] = r.copy(
                        status = "APPROVED", repayAt = b.repayAt, repayRemindAt = b.repayRemindAt,
                        occurAt = b.occurAt ?: r.occurAt, channelId = b.channelId, channelName = channelName(b.channelId),
                        amount = b.amount?.toDoubleOrNull() ?: r.amount, approvedByName = me.displayName, rejectReason = null,
                        settlement = "UNSETTLED", repayment = "UNPAID",
                    )
                    ok(view(records[i]))
                }
                "reject" -> {
                    val i = indexOf(id)
                    val b = decode<RejectBody>(body)
                    records[i] = records[i].copy(status = "REJECTED", rejectReason = b.reason)
                    ok(view(records[i]))
                }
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
                        ok(view(records[i]))
                    }
                    "done" -> {
                        val i = indexOf(id)
                        val b = decode<DoneBody>(body)
                        val r = records[i]
                        records[i] = r.copy(doneDates = if (b.done) (r.doneDates + b.date).distinct().sorted() else r.doneDates - b.date)
                        ok(view(records[i]))
                    }
                    else -> {
                        val i = indexOf(id)
                        val b = decode<UpdateBillBody>(body)
                        val r = records[i]
                        val person = when {
                            b.relatedMemberId != null -> accountPerson(b.relatedMemberId)
                            !b.personName.isNullOrBlank() -> namedPerson(b.personName.trim())
                            else -> null
                        }
                        records[i] = r.copy(
                            channelId = b.channelId ?: r.channelId,
                            channelName = channelName(b.channelId ?: r.channelId),
                            amount = b.amount?.toDoubleOrNull() ?: r.amount,
                            occurAt = b.occurAt ?: r.occurAt,
                            repayAt = b.repayAt ?: r.repayAt,
                            repayRemindAt = if (b.clearRepayRemind == true) null else b.repayRemindAt ?: r.repayRemindAt,
                            settlement = b.settlement ?: r.settlement,
                            repayment = b.repayment ?: r.repayment,
                            imagePath = if (b.removeImage == true) null else b.imagePath ?: r.imagePath,
                            personId = person?.id ?: r.personId,
                            personName = person?.name ?: r.personName,
                            personMemberId = person?.memberId ?: r.personMemberId,
                        )
                        ok(view(records[i]))
                    }
                }
            HttpMethod.Delete -> {
                records.removeAll { it.id == id }
                ok(Unit)
            }
            else -> unknown(method, "records")
        }
    }

    private fun create(b: CreateRecordBody): JsonElement {
        val created = if (b.type == "TODO") {
            RecordView(
                id = newId(), type = "TODO", title = b.title, personName = "-", amount = 0.0, channelName = "-",
                occurAt = b.occurAt, endAt = b.endAt, remindAt = b.remindAt, remark = b.remark, note = b.note,
                repeat = b.repeat ?: "NONE",
                submittedByMemberId = ME_ID, submittedByName = me.displayName, createdAt = now(),
            )
        } else {
            // 管理员填了关联人（账号或手写姓名）= 直接记一笔，马上生效；不填和成员一样是提交审核，挂在自己名下
            val direct = admin && (b.relatedMemberId != null || !b.personName.isNullOrBlank())
            val person = when {
                b.relatedMemberId != null -> accountPerson(b.relatedMemberId)
                direct -> namedPerson(b.personName.orEmpty().trim())
                else -> persons.first { it.id == PERSON_OWN }
            }
            RecordView(
                id = newId(), type = "BILL",
                status = if (direct) "APPROVED" else "PENDING",
                settlement = if (direct) "UNSETTLED" else null, repayment = if (direct) "UNPAID" else null,
                personId = person.id, personName = person.name, personMemberId = person.memberId,
                channelId = b.channelId, channelName = channelName(b.channelId),
                amount = b.amount?.toDoubleOrNull() ?: 0.0, occurAt = b.occurAt ?: now(), repayAt = b.repayAt,
                repayRemindAt = b.repayRemindAt, imagePath = b.imagePath?.takeIf { it.isNotBlank() },
                submittedByMemberId = ME_ID, submittedByName = me.displayName,
                approvedByName = if (direct) me.displayName else null,
                createdAt = now(),
            )
        }
        records += created
        return ok(view(created))
    }

    // ---------- 小工具 ----------

    private fun all(): List<RecordView> = records.filter { visible(it) }.sortedWith(compareBy({ it.type != "TODO" }, { it.occurAt ?: "" }))

    /** 成员只看得到自己的账；待办本来就只有自己的 */
    private fun visible(r: RecordView): Boolean = admin || r.personMemberId == ME_ID || r.submittedByMemberId == ME_ID

    /** 成员端的账单不带结算、还款状态 */
    private fun view(r: RecordView): RecordView =
        if (admin) r.copy(personRecordCount = records.count { it.type == "BILL" && it.personId == r.personId })
        else r.copy(settlement = null, repayment = null, repayRemindAt = null)

    private fun channelName(id: Long?): String = channels.firstOrNull { it.id == id }?.name ?: "-"

    private fun find(id: Long?): RecordView = records.firstOrNull { it.id == id } ?: throw ApiException(40401, "记录不存在")

    private fun indexOf(id: Long?): Int = records.indexOfFirst { it.id == id }.also { if (it < 0) throw ApiException(40401, "记录不存在") }

    private fun accountPerson(memberId: Long): Person =
        persons.firstOrNull { it.memberId == memberId } ?: Person(newId(), members.firstOrNull { it.id == memberId }?.displayName ?: "成员", memberId).also { persons += it }

    private fun namedPerson(name: String): Person =
        persons.firstOrNull { it.memberId == null && it.name == name } ?: Person(newId(), name).also { persons += it }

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

    /** 日期整体往后挪过之后，刚提交的账可能被挪到「将来」：提交时间不能晚于现在 */
    private fun notLaterThanNow(time: String): String = if (time <= now()) time else now()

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
private const val PERSON_LI = 901_000_001L
private const val PERSON_WANG = 901_000_002L
private const val PERSON_LIU = 901_000_003L
private const val PERSON_CHEN = 901_000_004L
private const val PERSON_ZHAO = 901_000_005L
private const val PERSON_ZHANG = 901_000_006L
private const val PERSON_OWN = 901_000_007L
private const val PERSON_ZHOU = 901_000_008L
private const val PERSON_WU = 901_000_009L
private const val PERSON_ZHENG = 901_000_010L

/** 假界面里的「材料截图」：一张 180x240 的单据样子的 png */
private val RECEIPT_PNG = byteArrayOf(-119,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82,0,0,0,-76,0,0,0,-16,8,2,0,0,0,38,102,-39,31,0,0,2,70,73,68,65,84,120,-38,-19,-36,-79,13,-128,32,20,69,81,-90,-93,-80,100,74,10,-121,50,86,22,-18,-96,-83,-123,37,1,-65,-100,-101,55,-127,57,-63,-122,-112,-50,99,55,123,93,-14,9,12,14,-125,-61,-32,48,56,12,14,-125,-61,-32,48,56,12,14,-125,-61,12,14,-125,-61,-70,-30,-72,-12,-117,-32,16,28,-126,67,112,8,14,-63,33,56,4,7,28,112,-64,1,7,28,112,-64,33,56,4,-121,-32,16,28,-126,67,112,8,14,-63,1,7,28,-83,113,-28,-68,76,59,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,-105,125,4,-121,-32,16,28,-126,67,112,8,14,56,-32,-128,3,14,56,-32,-128,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,-63,33,56,20,19,71,-83,-85,117,-98,-109,67,126,43,-126,67,112,8,14,-63,-31,-77,-62,1,7,28,112,-64,1,-121,-32,16,28,-126,67,112,8,14,-63,33,56,4,7,28,112,-72,9,-26,38,-104,-109,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,56,-32,16,28,-126,67,112,8,14,-63,33,56,-98,-71,103,5,-121,-32,-128,3,14,56,-32,-128,67,112,8,14,-63,33,56,4,-121,-32,16,28,-126,3,14,56,-32,-128,3,14,56,-32,16,28,-126,67,-47,113,120,-95,-53,-101,96,114,114,-64,1,7,28,112,-64,33,56,4,-121,-32,16,28,-126,67,112,8,14,-63,1,7,28,112,-64,1,7,28,112,8,14,-63,-95,-24,56,-36,-53,114,19,76,78,14,56,-32,-128,3,14,56,4,-121,-32,16,28,-126,67,112,8,14,-63,33,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,20,29,-121,123,86,112,8,14,56,-32,-128,3,14,56,4,-121,-32,16,28,-126,67,112,8,14,-63,33,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,20,29,-121,23,-70,-68,9,38,39,7,28,112,-64,1,7,28,-126,67,112,8,14,-63,33,56,4,-121,-32,16,28,112,-64,1,7,28,112,-64,1,-121,-32,24,-45,86,-54,-89,6,7,28,112,-64,1,7,28,112,-64,1,7,28,112,8,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,56,-32,-128,3,14,-63,33,56,4,-121,-32,16,28,-126,67,112,-64,1,7,28,112,-64,1,71,91,28,54,-37,-32,48,56,12,14,-125,-61,-32,48,56,12,14,-125,-61,-32,48,56,12,14,51,56,12,14,107,-80,27,-39,112,-81,-47,77,85,-14,9,0,0,0,0,73,69,78,68,-82,66,96,-126)
