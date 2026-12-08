package com.lensen.one.data

/** 业务仓库：组装各接口调用，统一会话保存 */
class OneRepository(private val api: ApiClient) {

    fun setBaseUrl(url: String) {
        api.baseUrl = url.trimEnd('/')
    }

    private fun saveSession(tokens: TokenResponse) {
        api.tokenStore.write(StoredSession(tokens.accessToken, tokens.refreshToken, api.baseUrl))
    }

    suspend fun login(username: String, password: String): MemberInfo {
        val tokens = api.post<TokenResponse, LoginBody>(
            "/api/auth/login", LoginBody(username = username.trim(), password = password),
        ).data ?: throw ApiException(50000, "登录结果为空")
        saveSession(tokens)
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
        saveSession(tokens)
        return tokens.member
    }

    suspend fun me(): MemberInfo = api.get<MemberInfo>("/api/auth/me").data ?: throw SessionExpiredException()

    suspend fun updateProfile(displayName: String): ProfileView =
        api.put<ProfileView, ProfileBody>("/api/auth/profile", ProfileBody(displayName = displayName.trim()))
            .data ?: throw ApiException(50000, "保存失败")

    suspend fun changePassword(oldPassword: String, newPassword: String) {
        api.put<Unit, PasswordBody>("/api/auth/password", PasswordBody(oldPassword, newPassword))
    }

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

    /** 提交账单审核：渠道 + 金额 + 转账日期（截图选填）；这笔账自动归属提交人账号，还款时间由管理员审批时填写 */
    suspend fun submitBill(
        channelId: Long,
        amount: String,
        occurAt: String,
        imagePath: String?,
        payee: String? = null,
    ): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = "BILL", channelId = channelId, amount = amount, occurAt = occurAt,
                imagePath = imagePath?.takeIf { it.isNotBlank() },
                payee = payee?.trim()?.takeIf { it.isNotEmpty() },
            ),
        ).data ?: throw ApiException(50000, "创建结果为空")

    /** 管理员直接添加账单：关联人（已有账号或手写姓名）+ 渠道 + 金额 + 转账时间 + 还款时间（+ 选填的还款提醒时间），无需审核直接生效 */
    suspend fun addBillDirect(
        relatedMemberId: Long?,
        personName: String?,
        channelId: Long,
        amount: String,
        occurAt: String,
        repayAt: String,
        imagePath: String?,
        repayRemindAt: String? = null,
        payee: String? = null,
    ): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = "BILL",
                channelId = channelId,
                relatedMemberId = relatedMemberId,
                personName = personName?.trim()?.takeIf { it.isNotEmpty() && relatedMemberId == null },
                amount = amount,
                occurAt = occurAt,
                repayAt = repayAt,
                repayRemindAt = repayRemindAt,
                imagePath = imagePath?.takeIf { it.isNotBlank() },
                payee = payee?.trim()?.takeIf { it.isNotEmpty() },
            ),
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

    suspend fun fetchRecordImage(recordId: Long): ByteArray = api.fetchBytes("/api/records/$recordId/image")

    // ---------- 用户 / 审核 / 设置（管理员） ----------

    suspend fun members(): List<MemberBrief> = api.get<List<MemberBrief>>("/api/members").data.orEmpty()

    suspend fun createUser(username: String, password: String, displayName: String, role: String): MemberBrief =
        api.post<MemberBrief, CreateUserBody>("/api/members", CreateUserBody(username, password, displayName, role))
            .data ?: throw ApiException(50000, "创建结果为空")

    suspend fun changeRole(memberId: Long, role: String) {
        api.put<Unit, RoleBody>("/api/members/$memberId/role", RoleBody(role))
    }

    /** 开 / 关简洁视图（管理员）：对方要重新登录后才按新视图显示 */
    suspend fun setSimpleView(memberId: Long, enabled: Boolean) {
        api.put<Unit, SimpleViewBody>("/api/members/$memberId/simple-view", SimpleViewBody(enabled))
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
