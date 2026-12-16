package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.config.JwtProperties
import com.lensen.one.server.config.RegistrationProperties
import com.lensen.one.server.dto.LoginRequest
import com.lensen.one.server.dto.MemberInfo
import com.lensen.one.server.dto.ProfileView
import com.lensen.one.server.dto.RefreshRequest
import com.lensen.one.server.dto.RegisterRequest
import com.lensen.one.server.dto.TokenResponse
import com.lensen.one.server.entity.Channel
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.entity.RetentionConfig
import com.lensen.one.server.entity.Role
import com.lensen.one.server.entity.Tenant
import com.lensen.one.server.mapper.ChannelMapper
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import com.lensen.one.server.mapper.RetentionConfigMapper
import com.lensen.one.server.mapper.TenantMapper
import com.lensen.one.server.push.PushRouter
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.security.JwtService
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.MemberPrincipal
import com.lensen.one.server.security.TenantContext
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.Base64

@Service
class AuthService(
    private val tenantMapper: TenantMapper,
    private val memberMapper: MemberMapper,
    private val personMapper: PersonMapper,
    private val channelMapper: ChannelMapper,
    private val retentionConfigMapper: RetentionConfigMapper,
    private val refreshTokenMapper: RefreshTokenMapper,
    private val refreshTokenService: RefreshTokenService,
    private val jwtService: JwtService,
    private val jwtProperties: JwtProperties,
    private val registrationProperties: RegistrationProperties,
    private val passwordEncoder: PasswordEncoder,
    private val loginRateLimiter: LoginRateLimiter,
    /** 推送分给谁（长连接 / 阿里云）：告诉 App 服务器开没开阿里云那一路，改推送设置时也让这个账号别的设备知道 */
    private val pushRouter: PushRouter,
) {
    private val secureRandom = SecureRandom()

    /** 去掉易混淆字符（I/O/0/1）的 8 位加入码字母表 */
    private val joinCodeChars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray()

    companion object {
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCK_MINUTES = 5L
        private const val DEFAULT_RETENTION_MONTHS = 3
        private val DEFAULT_CHANNELS = listOf("花呗", "信用卡")
        private val CHAT_ID_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray()

        fun generateChatId(random: SecureRandom = SecureRandom()): String =
            (1..8).map { CHAT_ID_CHARS[random.nextInt(CHAT_ID_CHARS.size)] }.joinToString("")
    }

    @Transactional
    fun register(req: RegisterRequest, clientIp: String): TokenResponse {
        if (!registrationProperties.enabled) {
            throw ApiException(ErrorCode.FORBIDDEN, "当前未开放自助注册，请联系管理员创建账号")
        }
        loginRateLimiter.checkRegisterAllowed(clientIp)

        val username = req.username.trim()
        val exists = memberMapper.selectCount(
            QueryWrapper<Member>().eq("username", username)
        ) ?: 0L
        if (exists > 0) throw ApiException(ErrorCode.USERNAME_EXISTS)

        return when (req.mode.trim().uppercase()) {
            "JOIN" -> joinTenant(req, username)
            "CREATE" -> createTenantAndAdmin(req, username)
            else -> throw ApiException(ErrorCode.BAD_REQUEST, "mode 仅支持 CREATE / JOIN")
        }
    }

    @Transactional
    fun login(req: LoginRequest, clientIp: String): TokenResponse {
        val username = req.username.trim()
        loginRateLimiter.checkLoginAllowed(username, clientIp)

        // 用户名不存在与密码错误返回同一错误，防止用户名枚举
        val member = memberMapper.selectOne(
            QueryWrapper<Member>().eq("username", username)
        ) ?: throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG)

        member.lockedUntil?.takeIf { it.isAfter(LocalDateTime.now()) }
            ?.let { throw ApiException(ErrorCode.ACCOUNT_LOCKED) }

        if (!passwordEncoder.matches(req.password, member.passwordHash)) {
            // 独立新事务记录失败次数与锁定，不受下面抛出异常回滚影响
            refreshTokenService.recordLoginFailure(member.id!!, MAX_FAILED_ATTEMPTS, LOCK_MINUTES)
            throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG)
        }

        if (member.failedAttempts > 0 || member.lockedUntil != null) {
            member.failedAttempts = 0
            member.lockedUntil = null
            // updateById 会跳过 null 字段，必须用 UpdateWrapper 显式清掉 locked_until
            memberMapper.update(
                null,
                UpdateWrapper<Member>()
                    .eq("id", member.id)
                    .set("failed_attempts", 0)
                    .set("locked_until", null),
            )
        }

        val tenant = tenantMapper.selectById(member.tenantId)
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return issueTokens(member, tenant)
    }

    @Transactional
    fun refresh(req: RefreshRequest): TokenResponse {
        val hash = sha256Hex(req.refreshToken)
        val stored = refreshTokenMapper.selectOne(
            QueryWrapper<RefreshToken>().eq("token_hash", hash)
        ) ?: throw ApiException(ErrorCode.UNAUTHORIZED)

        if (stored.revoked) {
            // 已作废令牌被复用 = 疑似泄露，独立事务吊销该成员全部刷新令牌并立即失效访问令牌
            refreshTokenService.revokeAllFor(stored.memberId)
            pushRouter.disconnectRealtime(stored.memberId)
            throw ApiException(ErrorCode.UNAUTHORIZED)
        }
        if (stored.expiresAt.isBefore(LocalDateTime.now())) throw ApiException(ErrorCode.UNAUTHORIZED)

        // 原子条件旋转：旧令牌只允许被消耗一次，防止并发刷新换出两套有效令牌
        val updated = refreshTokenMapper.update(
            null,
            UpdateWrapper<RefreshToken>()
                .eq("id", stored.id)
                .eq("revoked", false)
                .set("revoked", true),
        )
        if (updated != 1) {
            refreshTokenService.revokeAllFor(stored.memberId)
            pushRouter.disconnectRealtime(stored.memberId)
            throw ApiException(ErrorCode.UNAUTHORIZED)
        }

        val member = memberMapper.selectById(stored.memberId)
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val tenant = tenantMapper.selectById(member.tenantId)
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return issueTokens(member, tenant)
    }

    fun logout(refreshToken: String?) {
        val principal = SecurityContextHolder.getContext().authentication?.principal as? MemberPrincipal
        val token = refreshToken?.takeIf { it.isNotBlank() }
        if (token != null) {
            val stored = refreshTokenMapper.selectOne(
                QueryWrapper<RefreshToken>().eq("token_hash", sha256Hex(token))
            )
            if (stored != null && (principal == null || stored.memberId == principal.memberId)) {
                refreshTokenMapper.update(
                    null,
                    UpdateWrapper<RefreshToken>().eq("id", stored.id).set("revoked", true),
                )
                pushRouter.disconnectRealtime(stored.memberId)
            }
        } else if (principal != null) {
            pushRouter.disconnectRealtime(principal.memberId)
        }
    }

    fun me(memberId: Long): MemberInfo {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val tenant = tenantMapper.selectById(member.tenantId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return toMemberInfo(member, tenant)
    }

    /** 编辑昵称 */
    fun updateProfile(memberId: Long, displayName: String): ProfileView {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val trimmed = displayName.trim().take(64)
        if (trimmed.isEmpty()) throw ApiException(ErrorCode.BAD_REQUEST, "昵称不能为空")
        member.displayName = trimmed
        memberMapper.updateById(member)
        return ProfileView(member.displayName, member.chatId)
    }

    /**
     * 在 App 的设置里开 / 关内置的长连接推送（备用）。先写库再推信号，保证多端拉回的是最新设置。
     */
    fun setPushSse(memberId: Long, sse: Boolean): MemberInfo {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (member.pushSse == sse) {
            val tenant = tenantMapper.selectById(member.tenantId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
            return toMemberInfo(member, tenant)
        }
        member.pushSse = sse
        memberMapper.updateById(member)
        if (sse) {
            // 改成了走长连接：先通知还在阿里云和已连上长连接的同账号设备
            pushRouter.memberChanged(member.tenantId, memberId)
        } else {
            // 关掉内置推送：先经长连接通知同账号设备刷新设置，随后立即断开长连接，防止半开连接吞后续通知
            pushRouter.memberChangedOverRealtime(member.tenantId, memberId)
            pushRouter.disconnectRealtime(memberId)
        }
        val tenant = tenantMapper.selectById(member.tenantId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return toMemberInfo(member, tenant)
    }

    /** 修改密码：校验原密码，成功后吊销全部刷新令牌、递增 tokenVersion（立即失效旧 JWT）、轮换推送别名并断开 SSE */
    @Transactional
    fun changePassword(memberId: Long, oldPassword: String, newPassword: String) {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (!passwordEncoder.matches(oldPassword, member.passwordHash)) {
            throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG, "原密码不正确")
        }
        val newAlias = generatePushAlias()
        memberMapper.update(
            null,
            UpdateWrapper<Member>()
                .eq("id", memberId)
                .set("password_hash", passwordEncoder.encode(newPassword))
                .setSql("token_version = token_version + 1")
                .set("push_alias", newAlias),
        )
        // 只吊销该成员的刷新令牌（其他用户不受影响）
        refreshTokenMapper.delete(QueryWrapper<RefreshToken>().eq("member_id", memberId))
        pushAfterCommit { pushRouter.disconnectRealtime(memberId) }
    }

    /** 生成 128-bit 不可预测随机推送别名（32 位十六进制） */
    fun generatePushAlias(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 生成不冲突的用户 ID（创建用户/注册共用） */
    fun uniqueChatId(): String {
        repeat(5) {
            val candidate = generateChatId(secureRandom)
            val count = memberMapper.selectCount(
                QueryWrapper<Member>().eq("chat_id", candidate)
            ) ?: 0L
            if (count == 0L) return candidate
        }
        throw ApiException(ErrorCode.SYSTEM_ERROR, "用户 ID 生成失败，请重试")
    }

    // ---------- 内部实现 ----------

    private fun joinTenant(req: RegisterRequest, username: String): TokenResponse {
        val code = req.joinCode?.trim()?.uppercase()
            ?: throw ApiException(ErrorCode.INVALID_JOIN_CODE)
        val tenant = tenantMapper.selectOne(
            QueryWrapper<Tenant>().eq("join_code", code)
        ) ?: throw ApiException(ErrorCode.INVALID_JOIN_CODE)

        val member = newMember(tenant.id!!, req, username, Role.MEMBER)
        memberMapper.insert(member)
        return issueTokens(member, tenant)
    }

    private fun createTenantAndAdmin(req: RegisterRequest, username: String): TokenResponse {
        val tenantName = req.tenantName?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "创建租户需填写租户名称")

        val tenant = Tenant().apply {
            name = tenantName.take(64)
            joinCode = generateJoinCode()
        }
        tenantMapper.insert(tenant)

        val member = newMember(tenant.id!!, req, username, Role.ADMIN)
        memberMapper.insert(member)

        // 注册流程没有认证上下文，手动挂租户上下文让租户插件注入 tenant_id
        TenantContext.set(tenant.id!!)
        try {
            DEFAULT_CHANNELS.forEach { name ->
                channelMapper.insert(Channel().apply {
                    this.name = name
                    createdBy = member.id!!
                })
            }
            retentionConfigMapper.insert(RetentionConfig().apply {
                months = DEFAULT_RETENTION_MONTHS
                updatedBy = member.id!!
            })
        } finally {
            TenantContext.clear()
        }

        return issueTokens(member, tenant)
    }

    private fun newMember(tenantId: Long, req: RegisterRequest, username: String, role: Role): Member = Member().apply {
        this.tenantId = tenantId
        this.username = username
        passwordHash = passwordEncoder.encode(req.password)
        displayName = req.displayName.trim().take(64).ifEmpty { username }
        chatId = uniqueChatId()
        pushAlias = generatePushAlias()
        this.role = role
    }

    private fun issueTokens(member: Member, tenant: Tenant): TokenResponse {
        val access = jwtService.generateAccessToken(member)

        val refreshBytes = ByteArray(48)
        secureRandom.nextBytes(refreshBytes)
        val refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(refreshBytes)

        refreshTokenMapper.insert(RefreshToken().apply {
            this.memberId = member.id!!
            tokenHash = sha256Hex(refresh)
            expiresAt = LocalDateTime.now().plusDays(jwtProperties.refreshTtlDays)
            revoked = false
        })

        return TokenResponse(access, refresh, toMemberInfo(member, tenant))
    }

    private fun toMemberInfo(member: Member, tenant: Tenant): MemberInfo = MemberInfo(
        id = member.id!!,
        username = member.username,
        displayName = member.displayName,
        role = member.role.name,
        tenantId = member.tenantId,
        tenantName = tenant.name,
        chatId = member.chatId,
        // 加入码只有管理员可见
        joinCode = if (member.role == Role.ADMIN) tenant.joinCode else null,
        // 账号对应的账目人物：显式带 tenant_id，避免系统模式下跨租户查询
        personId = member.id?.let { id ->
            personMapper.selectOne(QueryWrapper<Person>().eq("tenant_id", member.tenantId).eq("member_id", id))?.id
        },
        simpleView = member.simpleView,
        pushSse = member.pushSse,
        emasPush = pushRouter.emasEnabled,
        pushAlias = member.pushAlias,
    )

    private fun generateJoinCode(): String {
        repeat(5) {
            val code = (1..8).map { joinCodeChars[secureRandom.nextInt(joinCodeChars.size)] }
                .joinToString("")
            val count = tenantMapper.selectCount(
                QueryWrapper<Tenant>().eq("join_code", code)
            ) ?: 0L
            if (count == 0L) return code
        }
        throw ApiException(ErrorCode.SYSTEM_ERROR, "加入码生成失败，请重试")
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
