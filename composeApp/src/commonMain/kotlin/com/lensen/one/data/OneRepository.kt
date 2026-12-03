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

    // ---------- 预设 ----------

    suspend fun persons(): List<PresetView> = api.get<List<PresetView>>("/api/persons").data.orEmpty()

    suspend fun addPerson(name: String, visibleAll: Boolean, memberIds: List<Long>) {
        api.post<Unit, PersonBody>("/api/persons", PersonBody(name.trim(), visibleAll, memberIds))
    }

    suspend fun deletePerson(id: Long) = api.delete<Unit>("/api/persons/$id")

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

    /** 提交账单审核：渠道 + 金额 + 转账日期（截图选填）；这笔账自动归属提交人账号，还款时间由管理员审批时填写 */
    suspend fun submitBill(channelId: Long, amount: String, occurAt: String, imagePath: String?): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = "BILL", channelId = channelId, amount = amount, occurAt = occurAt,
                imagePath = imagePath?.takeIf { it.isNotBlank() },
            ),
        ).data ?: throw ApiException(50000, "创建结果为空")

    /** 管理员直接添加账单：关联人（已有账号或手写姓名）+ 渠道 + 金额 + 转账时间 + 还款时间，无需审核直接生效 */
    suspend fun addBillDirect(
        relatedMemberId: Long?,
        personName: String?,
        channelId: Long,
        amount: String,
        occurAt: String,
        repayAt: String,
        imagePath: String?,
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
                imagePath = imagePath?.takeIf { it.isNotBlank() },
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
    ): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = "TODO", title = title,
                occurAt = occurAt, endAt = endAt, remindAt = remindAt, remark = remark,
                note = note?.trim()?.takeIf { it.isNotEmpty() },
            ),
        ).data ?: throw ApiException(50000, "创建结果为空")

    /** 审批通过：管理员填写还款时间，可修正转账时间、渠道、金额；关联人沿用提交时绑定的账号 */
    suspend fun approve(id: Long, occurAt: String?, repayAt: String, channelId: Long, amount: String?): RecordView =
        api.post<RecordView, ApproveBody>(
            "/api/records/$id/approve",
            ApproveBody(
                occurAt = occurAt?.takeIf { it.isNotBlank() },
                repayAt = repayAt,
                channelId = channelId,
                amount = amount?.takeIf { it.isNotBlank() },
            ),
        ).data ?: throw ApiException(50000, "审批结果为空")

    suspend fun reject(id: Long, reason: String): RecordView =
        api.post<RecordView, RejectBody>("/api/records/$id/reject", RejectBody(reason = reason))
            .data ?: throw ApiException(50000, "驳回结果为空")

    suspend fun deleteRecord(id: Long) = api.delete<Unit>("/api/records/$id")

    suspend fun setSettlement(id: Long, settled: Boolean) {
        api.put<Unit, SetSettlementBody>("/api/records/$id/settlement", SetSettlementBody(settled))
    }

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

    suspend fun assignments(): List<ReviewAssignmentView> =
        api.get<List<ReviewAssignmentView>>("/api/review-assignments").data.orEmpty()

    suspend fun assignReviewer(memberId: Long, adminId: Long?) {
        api.put<Unit, AssignBody>("/api/review-assignments/$memberId", AssignBody(adminId))
    }

    suspend fun retentionMonths(): Int = api.get<Map<String, Int>>("/api/retention").data?.get("months") ?: 3

    suspend fun setRetentionMonths(months: Int) = api.put<Unit, RetentionBody>("/api/retention", RetentionBody(months))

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

    suspend fun sendMessage(conversationId: Long, content: String): MessageView =
        api.post<MessageView, SendMessageBody>(
            "/api/chat/messages", SendMessageBody(conversationId, content.trim()),
        ).data ?: throw ApiException(50000, "发送失败")

    /** 退出登录时清空本地缓存 */
    fun clearCache() = chatCache.clear()

    // ---------- 版本更新 ----------

    /** 查询服务端最新版本；currentCode 为本机版本号 */
    suspend fun checkUpdate(currentCode: Int): AppUpdateInfo {
        val data = api.get<Map<String, Any?>>("/api/app/latest?current=$currentCode").data
        return AppUpdateInfo(
            hasUpdate = data?.get("hasUpdate") as? Boolean ?: false,
            versionName = data?.get("versionName") as? String ?: "",
            url = data?.get("url") as? String ?: "",
        )
    }

    /** 下载新版 APK 全量字节 */
    suspend fun downloadApk(): ByteArray = api.fetchBytes("/api/app/download")
}
