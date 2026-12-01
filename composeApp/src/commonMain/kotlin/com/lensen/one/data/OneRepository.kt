package com.lensen.one.data

/** 业务仓库：组装各接口调用，统一会话保存 */
class OneRepository(private val api: ApiClient) {

    fun setBaseUrl(url: String) {
        api.baseUrl = url.trimEnd('/')
    }

    private fun saveSession(tokens: TokenResponse) {
        api.tokenStore.write(StoredSession(tokens.accessToken, tokens.refreshToken, api.baseUrl))
    }

    suspend fun login(baseUrl: String, username: String, password: String): MemberInfo {
        setBaseUrl(baseUrl)
        val tokens = api.post<TokenResponse, LoginBody>(
            "/api/auth/login",
            LoginBody(username = username.trim(), password = password),
        ).data ?: throw ApiException(50000, "登录结果为空")
        saveSession(tokens)
        return tokens.member
    }

    suspend fun register(
        baseUrl: String,
        username: String,
        password: String,
        displayName: String,
        mode: String,
        joinCode: String?,
        tenantName: String?,
    ): MemberInfo {
        setBaseUrl(baseUrl)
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

    suspend fun persons(): List<PresetView> = api.get<List<PresetView>>("/api/persons").data.orEmpty()

    suspend fun addPerson(name: String, visibleAll: Boolean, memberIds: List<Long>) {
        api.post<Unit, PersonBody>("/api/persons", PersonBody(name = name.trim(), visibleAll = visibleAll, memberIds = memberIds))
    }

    suspend fun deletePerson(id: Long) = api.delete<Unit>("/api/persons/$id")

    suspend fun channels(): List<PresetView> = api.get<List<PresetView>>("/api/channels").data.orEmpty()

    suspend fun addChannel(name: String) = api.post<Unit, ChannelBody>("/api/channels", ChannelBody(name = name.trim()))

    suspend fun recordsMonth(month: String): List<RecordView> =
        api.get<List<RecordView>>("/api/records?month=$month").data.orEmpty()

    suspend fun recordsFuture(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?future=true").data.orEmpty()

    suspend fun recordsPending(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?pending=true").data.orEmpty()

    suspend fun recordsMine(): List<RecordView> =
        api.get<List<RecordView>>("/api/records?mine=true").data.orEmpty()

    suspend fun createRecord(
        type: String,
        personId: Long,
        channelId: Long,
        direction: String,
        amount: String,
        occurAt: String?,
        remindAt: String?,
        imagePath: String?,
        remark: String?,
    ): RecordView =
        api.post<RecordView, CreateRecordBody>(
            "/api/records",
            CreateRecordBody(
                type = type,
                personId = personId,
                channelId = channelId,
                direction = direction,
                amount = amount,
                occurAt = occurAt,
                remindAt = remindAt,
                imagePath = imagePath,
                remark = remark?.takeIf { it.isNotBlank() },
            ),
        ).data ?: throw ApiException(50000, "创建结果为空")

    suspend fun approve(id: Long, occurAt: String, amount: String?): RecordView =
        api.post<RecordView, ApproveBody>(
            "/api/records/$id/approve",
            ApproveBody(occurAt = occurAt, amount = amount?.takeIf { it.isNotBlank() }),
        ).data ?: throw ApiException(50000, "审批结果为空")

    suspend fun reject(id: Long, reason: String): RecordView =
        api.post<RecordView, RejectBody>("/api/records/$id/reject", RejectBody(reason = reason))
            .data ?: throw ApiException(50000, "驳回结果为空")

    suspend fun deleteRecord(id: Long) = api.delete<Unit>("/api/records/$id")

    suspend fun uploadImage(bytes: ByteArray, fileName: String, mime: String): UploadView =
        api.uploadImage(bytes, fileName, mime)

    suspend fun fetchRecordImage(recordId: Long): ByteArray = api.fetchBytes("/api/records/$recordId/image")

    suspend fun retentionMonths(): Int = api.get<Map<String, Int>>("/api/retention").data?.get("months") ?: 3

    suspend fun setRetentionMonths(months: Int) = api.put<Unit, RetentionBody>("/api/retention", RetentionBody(months))

    suspend fun members(): List<MemberBrief> = api.get<List<MemberBrief>>("/api/members").data.orEmpty()
}
