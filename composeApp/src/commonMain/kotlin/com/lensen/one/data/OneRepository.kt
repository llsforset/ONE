package com.lensen.one.data

/** 业务仓库：组装各接口调用，统一会话保存 */
class OneRepository(private val api: ApiClient) {

    fun setBaseUrl(url: String) {
        api.baseUrl = url.trimEnd('/')
    }

    /** 登录成功：令牌交给 TokenStore 记成「当前账号」（这台设备上可以同时记着几个账号，见 AccountStore） */
    private fun saveSession(tokens: TokenResponse, username: String) {
        api.tokenStore.openSession(StoredSession(tokens.accessToken, tokens.refreshToken, api.baseUrl), username)
    }

    suspend fun login(username: String, password: String): MemberInfo {
        val name = username.trim()
        val tokens = api.post<TokenResponse, LoginBody>(
            "/api/auth/login", LoginBody(username = name, password = password),
        ).data ?: throw ApiException(50000, "登录结果为空")
        saveSession(tokens, name)
        return tokens.member
    }

    suspend fun register(
        username: String,
        password: String,
        displayName: String,
        mode: String,
        joinCode: String?,
        tenantName: String?,
    ): MemberInfo {
        val tokens = api.post<TokenResponse, RegisterBody>(
            "/api/auth/register",
            RegisterBody(
                username = username.trim(),
                password = password,
                displayName = displayName.trim().ifBlank { username.trim() },
                mode = mode,
                joinCode = joinCode?.takeIf { it.isNotBlank() },
                tenantName = tenantName?.takeIf { it.isNotBlank() },
            ),
        ).data ?: throw ApiException(50000, "注册结果为空")
        saveSession(tokens, username)
        return tokens.member
    }

    suspend fun me(): MemberInfo = api.get<MemberInfo>("/api/auth/me").data ?: throw SessionExpiredException()

    suspend fun updateProfile(displayName: String): ProfileView =
        api.put<ProfileView, ProfileBody>("/api/auth/profile", ProfileBody(displayName = displayName.trim()))
            .data ?: throw ApiException(50000, "保存失败")

    suspend fun changePassword(oldPassword: String, newPassword: String) {
        api.put<Unit, PasswordBody>("/api/auth/password", PasswordBody(oldPassword, newPassword))
    }

    /** 「我 → 通知与推送」里开 / 关内置的长连接推送。返回改完后的「我是谁」（别的设备上同一个账号也会跟着换） */
    suspend fun setPushSse(sse: Boolean): MemberInfo =
        api.put<MemberInfo, PushSseBody>("/api/auth/push-sse", PushSseBody(sse)).data ?: throw ApiException(50000, "保存失败")

    // ---------- 渠道 ----------

    suspend fun channels(): List<PresetView> = api.get<List<PresetView>>("/api/channels").data.orEmpty()

    // ---------- 账目 ----------

    suspend fun recordsMonth(month: String): List<RecordView> =
        api.get<List<RecordView>>("/api/records?month=$month").data.orEmpty()

    suspend fun recordsFuture(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?future=true").data.orEmpty()

    suspend fun recordsPending(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?pending=true").data.orEmpty()

    suspend fun recordsReviewed(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?reviewed=true").data.orEmpty()

    suspend fun recordsMine(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?mine=true").data.orEmpty()

    /** 账目总览用的全部已审核账单（不分月份；成员只有自己名下的，而且不带还款时间和状态） */
    suspend fun recordsAll(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?all=true").data.orEmpty()

    /** 报销总览用的全部已通过报销单（不分月份；管理员全团队、成员只有自己提交的）。待审核、被驳回的不在里面 */
    suspend fun recordsExpenses(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?expenses=true").data.orEmpty()

    /** 提交账单审核：渠道 + 金额 + 转账日期（材料选填，可以多张）；这笔账自动归属提交人账号，还款时间由管理员审批时填写 */
    suspend fun submitBill(
        channelId: Long,
        amount: String,
        occurAt: String,
        imagePaths: List<String> = emptyList(),
        payee: String? = null,
    ): RecordView = createBill(CreateRecordBody(
        type = "BILL", channelId = channelId, amount = amount, occurAt = occurAt,
        imagePaths = imagePaths.takeIf { it.isNotEmpty() }, payee = payee?.trim()?.takeIf { it.isNotEmpty() },
    ))

    /** 管理员直接添加账单：关联人（已有账号或手写姓名）+ 渠道 + 金额 + 转账时间 + 还款时间（+ 选填的还款提醒时间 + 材料），无需审核直接生效 */
    suspend fun addBillDirect(
        relatedMemberId: Long?,
        personName: String?,
        channelId: Long,
        amount: String,
        occurAt: String,
        repayAt: String,
        imagePaths: List<String> = emptyList(),
        repayRemindAt: String? = null,
        payee: String? = null,
    ): RecordView = createBill(CreateRecordBody(
        type = "BILL",
        channelId = channelId,
        relatedMemberId = relatedMemberId,
        personName = personName?.trim()?.takeIf { it.isNotEmpty() && relatedMemberId == null },
        amount = amount,
        occurAt = occurAt,
        repayAt = repayAt,
        repayRemindAt = repayRemindAt,
        imagePaths = imagePaths.takeIf { it.isNotEmpty() },
        payee = payee?.trim()?.takeIf { it.isNotEmpty() },
    ))

    /** 材料：清单原样交给服务端，第一张另外放进 imagePath（老服务端只认它） */
    private suspend fun createBill(body: CreateRecordBody): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            body.copy(imagePath = body.imagePaths?.firstOrNull()),
        ).data ?: throw ApiException(50000, "创建结果为空")

    /** 记待办：名称 + 描述 + 开始/结束日期 + 提醒时间 + 备注，仅自己可见 */
    suspend fun createTodo(
        title: String,
        remark: String?,
        occurAt: String,
        endAt: String?,
        remindAt: String?,
        note: String?,
        repeat: String = "NONE",
    ): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = "TODO", title = title,
                occurAt = occurAt, endAt = endAt, remindAt = remindAt, remark = remark,
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                repeat = repeat,
            ),
        ).data ?: throw ApiException(50000, "创建结果为空")

    /** 修改待办（仅创建者）：只传改动的字段 */
    suspend fun updateTodo(id: Long, body: UpdateTodoBody): RecordView =
        api.put<RecordView, UpdateTodoBody>("/api/records/$id/todo", body).data ?: throw ApiException(50000, "保存结果为空")

    /** 待办某一次完成 / 取消完成：date = 这一次的起始日期 */
    suspend fun setTodoDone(id: Long, date: String, done: Boolean): RecordView =
        api.put<RecordView, DoneBody>("/api/records/$id/done", DoneBody(date, done)).data
            ?: throw ApiException(50000, "保存结果为空")

    /** 每个人当前还没结清的账（已审核 + 未结算，不分月份） */
    suspend fun outstanding(): List<OutstandingView> =
        api.get<List<OutstandingView>>("/api/records/outstanding").data.orEmpty()

    /** 当前还没还的账单明细（不分月份，和结算状态无关）：总览里点某个人之后看是哪几笔 */
    suspend fun unpaidBills(): List<RecordView> =
        api.get<List<RecordView>>("/api/records/unpaid").data.orEmpty()

    /** 审批通过：管理员填写还款时间（可单独设还款提醒时间），可修正转账时间、渠道、金额；关联人沿用提交时绑定的账号 */
    suspend fun approve(
        id: Long,
        occurAt: String?,
        repayAt: String,
        channelId: Long,
        amount: String?,
        repayRemindAt: String? = null,
    ): RecordView =
        api.post<RecordView, ApproveBody>(
            "/api/records/$id/approve",
            ApproveBody(
                occurAt = occurAt?.takeIf { it.isNotBlank() },
                repayAt = repayAt,
                repayRemindAt = repayRemindAt,
                channelId = channelId,
                amount = amount?.takeIf { it.isNotBlank() },
            ),
        ).data ?: throw ApiException(50000, "审批结果为空")

    /**
     * 卡片上直接切换结算状态（转账日条目）/ 还款状态（还款日条目）。
     * 另一个状态原样带上：服务端靠「有没有带 repayment」区分新旧版 App，只传结算的话会按老语义把还款一起改了。
     */
    suspend fun setSettled(record: RecordView, settled: Boolean): RecordView =
        updateBill(
            record.id,
            UpdateBillBody(settlement = if (settled) "SETTLED" else "UNSETTLED", repayment = record.repayment),
        )

    suspend fun setRepaid(record: RecordView, repaid: Boolean): RecordView =
        updateBill(
            record.id,
            UpdateBillBody(repayment = if (repaid) "REPAID" else "UNPAID", settlement = record.settlement),
        )

    suspend fun reject(id: Long, reason: String): RecordView =
        api.post<RecordView, RejectBody>("/api/records/$id/reject", RejectBody(reason = reason))
            .data ?: throw ApiException(50000, "驳回结果为空")

    suspend fun deleteRecord(id: Long) = api.delete<Unit>("/api/records/$id")

    /** 条目详情（账目 / 待办） */
    suspend fun record(id: Long): RecordView =
        api.get<RecordView>("/api/records/$id").data ?: throw ApiException(50000, "记录不存在")

    /** 管理员修改已审核账单：只传改动的字段（渠道、金额、转账/还款时间、结算状态、材料） */
    suspend fun updateBill(id: Long, body: UpdateBillBody): RecordView =
        api.put<RecordView, UpdateBillBody>("/api/records/$id", body).data ?: throw ApiException(50000, "保存结果为空")

    suspend fun uploadImage(bytes: ByteArray, fileName: String, mime: String): UploadView =
        api.uploadImage(bytes, fileName, mime)

    /** 账目的第 index 张材料（从 0 起），原图字节。第一张走不带序号的老地址 */
    suspend fun fetchRecordImage(recordId: Long, index: Int = 0): ByteArray =
        api.fetchBytes(if (index == 0) "/api/records/$recordId/image" else "/api/records/$recordId/image/$index")

    // ---------- 用户 / 审核 / 设置（管理员） ----------

    suspend fun members(): List<MemberBrief> = api.get<List<MemberBrief>>("/api/members").data.orEmpty()

    suspend fun createUser(username: String, password: String, displayName: String, role: String): MemberBrief =
        api.post<MemberBrief, CreateUserBody>("/api/members", CreateUserBody(username, password, displayName, role))
            .data ?: throw ApiException(50000, "创建结果为空")

    suspend fun changeRole(memberId: Long, role: String) {
        api.put<Unit, RoleBody>("/api/members/$memberId/role", RoleBody(role))
    }

    /** 报销单：类目 + 金额 + 日期 + 材料，提交后等管理员审核 */
    suspend fun submitExpense(title: String, amount: String, occurAt: String, imagePaths: List<String> = emptyList()): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = "EXPENSE",
                title = title.trim(),
                amount = amount,
                occurAt = occurAt,
                imagePaths = imagePaths.takeIf { it.isNotEmpty() },
                imagePath = imagePaths.firstOrNull(),
            ),
        ).data ?: throw ApiException(50000, "提交结果为空")

    /** 报销单通过：不需要渠道和还款时间 */
    suspend fun approveExpense(id: Long): RecordView =
        api.post<RecordView, ApproveBody>(
            "/api/records/$id/approve",
            ApproveBody(repayAt = null, channelId = null),
        ).data ?: throw ApiException(50000, "审批结果为空")

    suspend fun deleteMember(memberId: Long) {
        api.delete<Unit>("/api/members/$memberId")
    }

    /** 空串是清掉名称备注 */
    suspend fun setRealName(memberId: Long, realName: String): MemberBrief =
        api.put<MemberBrief, RealNameBody>("/api/members/$memberId/real-name", RealNameBody(realName))
            .data ?: throw ApiException(50000, "保存失败")

    // ---------- 用户 ID 保护名单（管理员；普通用户看不到这个功能） ----------

    /** 保护名单：名单里的用户只能被名单里的人主动发起会话 */
    suspend fun protectedIds(): List<ProtectedIdView> = api.get<List<ProtectedIdView>>("/api/members/id-protection").data.orEmpty()

    /** 把一个用户 ID 加进保护名单（只能加本团队的） */
    suspend fun protectId(chatId: String): ProtectedIdView =
        api.post<ProtectedIdView, ChatIdBody>("/api/members/id-protection", ChatIdBody(chatId.trim().uppercase())).data
            ?: throw ApiException(50000, "保存失败")

    /** 从保护名单里拿掉 */
    suspend fun unprotectId(chatId: String) {
        api.delete<Unit>("/api/members/id-protection/${chatId.trim().uppercase()}")
    }

    /**
     * 给成员打开 / 关掉账目视图（管理员）：接口字段沿用 simpleView（true = 报销视图）。
     * 对方的 App 马上按新视图换过去（服务端推 me=true 的信号），不用重新登录
     */
    suspend fun setBillView(memberId: Long, enabled: Boolean) {
        api.put<Unit, SimpleViewBody>("/api/members/$memberId/simple-view", SimpleViewBody(!enabled))
    }

    // ---------- 使用反馈 ----------

    /** 提交一条使用反馈 */
    suspend fun submitFeedback(content: String): FeedbackView =
        api.post<FeedbackView, FeedbackBody>("/api/feedback", FeedbackBody(content.trim()))
            .data ?: throw ApiException(50000, "提交失败，请重试")

    /** 使用反馈记录（最新的在前）：成员是自己提的，管理员是本团队全部人的 */
    suspend fun feedback(): List<FeedbackView> = api.get<List<FeedbackView>>("/api/feedback").data.orEmpty()

    /** 还没看过的反馈有几条（管理员的「我」上有红点；成员恒为 0） */
    suspend fun feedbackUnread(): Int = api.get<FeedbackUnread>("/api/feedback/unread").data?.count ?: 0

    /** 看过了：maxId = 这次在页面上看到过的最后一条的 id，比它新的才算没看过 */
    suspend fun feedbackSeen(maxId: Long) {
        api.post<Unit, FeedbackSeenBody>("/api/feedback/seen", FeedbackSeenBody(maxId))
    }

    suspend fun assignments(): List<ReviewAssignmentView> =
        api.get<List<ReviewAssignmentView>>("/api/review-assignments").data.orEmpty()

    suspend fun assignReviewer(memberId: Long, adminId: Long?) {
        api.put<Unit, AssignBody>("/api/review-assignments/$memberId", AssignBody(adminId))
    }

    /** 账目保留期 + 各档月数下会被清理的笔数 */
    suspend fun retention(): RetentionView =
        api.get<RetentionView>("/api/retention").data ?: RetentionView(3)

    suspend fun setRetentionMonths(months: Int): RetentionView =
        api.put<RetentionView, RetentionBody>("/api/retention", RetentionBody(months)).data ?: RetentionView(months)

    // ---------- 关联人预选 ----------

    /**
     * 关联人预选名单（管理员）：这个团队里出现过的关联人，最近记过账的在前。
     * 每次打开表单都重新取，不在 App 里缓存：改了关联人的名字、改了账号昵称之后这里必须是新的。
     * （以前缓存过一份，靠「记了账 / 改了账之后作废」更新，但作废那两行因为运算符优先级从来没执行过，
     *   改名之后名单里一直是旧名字，要重新登录才好）
     */
    suspend fun persons(): List<PersonSuggestion> = api.get<List<PersonSuggestion>>("/api/persons").data.orEmpty()

    /** 从关联人名单里删掉一个手写的姓名（管理员）：账单上不受影响 */
    suspend fun removePersonSuggestion(id: Long) {
        api.delete<Unit>("/api/persons/$id")
    }

    // ---------- 收款方名单 ----------

    /** 收款方名单（最近用过的在前）。每次打开表单都重新取，理由同关联人名单 */
    suspend fun payees(): List<PayeeView> = api.get<List<PayeeView>>("/api/payees").data.orEmpty()

    /** 从收款方名单里删掉一个（管理员）：账单上记着的收款方不变 */
    suspend fun deletePayee(id: Long) {
        api.delete<Unit>("/api/payees/$id")
    }

    // ---------- 聊天（本地缓存 + 联网刷新） ----------

    private val chatCache = ChatCache(LocalCache())

    /** 上次联网拿到的会话列表，切回消息页时先显示它 */
    fun cachedConversations(memberId: Long): List<ConversationView> = chatCache.conversations(memberId)

    suspend fun conversations(memberId: Long): List<ConversationView> =
        api.get<List<ConversationView>>("/api/chat/conversations").data.orEmpty()
            .also { chatCache.saveConversations(memberId, it) }

    fun cachedMessages(memberId: Long, conversationId: Long): List<MessageView> =
        chatCache.messages(memberId, conversationId)

    /** sinceId=0 为全量拉取（覆盖缓存），否则为增量（追加进缓存） */
    suspend fun messages(memberId: Long, conversationId: Long, sinceId: Long): List<MessageView> =
        api.get<List<MessageView>>("/api/chat/messages?conversationId=$conversationId&sinceId=$sinceId").data.orEmpty()
            .also { chatCache.saveMessages(memberId, conversationId, it, replace = sinceId == 0L) }

    suspend fun createConversation(peerChatId: String): ConversationView =
        api.post<ConversationView, CreateConversationBody>("/api/chat/conversations", CreateConversationBody(peerChatId))
            .data ?: throw ApiException(50000, "创建会话失败")

    /** 会话标记已读：已读位置只往前挪 */
    suspend fun markRead(conversationId: Long, messageId: Long) {
        runCatching { api.put<Unit, ReadBody>("/api/chat/conversations/$conversationId/read", ReadBody(messageId)) }
    }

    suspend fun sendMessage(conversationId: Long, content: String, quoteId: Long? = null): MessageView =
        api.post<MessageView, SendMessageBody>(
            "/api/chat/messages", SendMessageBody(conversationId, content.trim(), quoteId = quoteId),
        ).data ?: throw ApiException(50000, "发送失败")

    /** 发一张图：imagePath 是已经传上去的图片（见 [uploadImage]），width / height 是它的像素宽高 */
    suspend fun sendImage(conversationId: Long, imagePath: String, width: Int?, height: Int?, quoteId: Long? = null): MessageView =
        api.post<MessageView, SendMessageBody>(
            "/api/chat/messages",
            SendMessageBody(conversationId, type = "IMAGE", imagePath = imagePath, imageW = width, imageH = height, quoteId = quoteId),
        ).data ?: throw ApiException(50000, "发送失败")

    /** 发一条语音：audioPath 是已经传上去的语音（见 [uploadImage]，同一个上传接口），seconds 是有多少秒 */
    suspend fun sendVoice(conversationId: Long, audioPath: String, seconds: Int, quoteId: Long? = null): MessageView =
        api.post<MessageView, SendMessageBody>(
            "/api/chat/messages",
            SendMessageBody(conversationId, type = "VOICE", imagePath = audioPath, audioSec = seconds, quoteId = quoteId),
        ).data ?: throw ApiException(50000, "发送失败")

    /**
     * 自己刚发出去的那条消息补进本地缓存。它不是从「拉消息」来的，不补的话
     * 本地缓存里没有它，下次打开会话先显示缓存时会少这一条
     */
    fun cacheSentMessage(memberId: Long, conversationId: Long, message: MessageView) =
        chatCache.saveMessages(memberId, conversationId, listOf(message), replace = false)

    /** 取聊天里的图片（只有会话双方能取） */
    suspend fun fetchMessageImage(messageId: Long): ByteArray = api.fetchBytes("/api/chat/messages/$messageId/image")

    /** 取聊天里的语音（只有会话双方能取） */
    suspend fun fetchMessageAudio(messageId: Long): ByteArray = api.fetchBytes("/api/chat/messages/$messageId/audio")

    /** 退出登录时清空本地缓存 */
    fun clearCache() {
        chatCache.clear()
    }

    // ---------- 版本更新 ----------

    /** 查询服务端最新版本；currentCode 为本机版本号 */
    suspend fun checkUpdate(currentCode: Int): AppUpdateInfo =
        api.get<AppUpdateInfo>("/api/app/latest?current=$currentCode").data
            ?: throw ApiException(50000, "版本信息为空")

    /** 下载新版 APK 全量字节 */
    suspend fun downloadApk(): ByteArray = api.fetchBytes("/api/app/download")
}
