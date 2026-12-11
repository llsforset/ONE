package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.config.JwtProperties
import com.lensen.one.server.dto.LoginRequest
import com.lensen.one.server.dto.MemberInfo
import com.lensen.one.server.dto.ProfileView
import com.lensen.one.server.dto.PushSseBody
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
import com.lensen.one.server.security.JwtService
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.TenantContext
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
        loginRateLimiter.checkRegisterAllowed(clientIp)

        val exists = memberMapper.selectCount(
            QueryWrapper<Member>().eq("username", req.username)
        ) ?: 0L
        if (exists > 0) throw ApiException(ErrorCode.USERNAME_EXISTS)

        return if (req.mode == "JOIN") {
            joinTenant(req)
        } else {
            createTenantAndAdmin(req)
        }
    }

    @Transactional
    fun login(req: LoginRequest, clientIp: String): TokenResponse {
        loginRateLimiter.checkLoginAllowed(req.username, clientIp)

        // 用户名不存在与密码错误返回同一错误，防止用户名枚举
        val member = memberMapper.selectOne(
            QueryWrapper<Member>().eq("username", req.username)
        ) ?: throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG)

        member.lockedUntil?.takeIf { it.isAfter(LocalDateTime.now()) }
            ?.let { throw ApiException(ErrorCode.ACCOUNT_LOCKED) }

        if (!passwordEncoder.matches(req.password, member.passwordHash)) {
            member.failedAttempts += 1
            if (member.failedAttempts >= MAX_FAILED_ATTEMPTS) {
                member.lockedUntil = LocalDateTime.now().plusMinutes(LOCK_MINUTES)
            }
            memberMapper.updateById(member)
            throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG)
        }

        if (member.failedAttempts > 0 || member.lockedUntil != null) {
            member.failedAttempts = 0
            member.lockedUntil = null
            memberMapper.updateById(member)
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
            // 已作废令牌被复用 = 疑似泄露，独立事务中吊销该成员全部刷新令牌（不受本事务回滚影响）
            refreshTokenService.revokeAllFor(stored.memberId)
            throw ApiException(ErrorCode.UNAUTHORIZED)
        }
        if (stored.expiresAt.isBefore(LocalDateTime.now())) throw ApiException(ErrorCode.UNAUTHORIZED)

        // 旋转：旧令牌立即作废
        stored.revoked = true
        refreshTokenMapper.updateById(stored)

        val member = memberMapper.selectById(stored.memberId)
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val tenant = tenantMapper.selectById(member.tenantId)
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return issueTokens(member, tenant)
    }

    fun logout(refreshToken: String?) {
        val token = refreshToken?.takeIf { it.isNotBlank() } ?: return
        val stored = refreshTokenMapper.selectOne(
            QueryWrapper<RefreshToken>().eq("token_hash", sha256Hex(token))
        ) ?: return
        stored.revoked = true
        refreshTokenMapper.updateById(stored)
    }

    fun me(memberId: Long): MemberInfo {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        val tenant = tenantMapper.selectById(member.tenantId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        return toMemberInfo(member, tenant)
    }

    /** 编辑昵称 */
    fun updateProfile(memberId: Long, displayName: String): ProfileView {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        member.displayName = displayName.trim().take(64)
        memberMapper.updateById(member)
        return ProfileView(member.displayName, member.chatId)
    }

    /**
     * 在 App 的设置里开 / 关内置的长连接推送（备用）。开着的时候给这个账号推送只走长连接，不再走阿里云（见 PushRouter）。
     * 同一个账号在别的设备上也记着这个设置，改了要让它们重新取一次「我是谁」、换成新的走法。
     * 每次只发给正用得着的那一路，不为这个账号白跑一趟阿里云：
     * - 要打开了（之前走阿里云）：改之前发一次，趁阿里云那一路对它还开着，正用着阿里云的设备收得到；
     *   改之后再发给长连接一次，先连上的设备靠它拿到新的设置
     * - 要关掉了（之前在长连接上）：改之前长连接上发一次，然后把这个账号的长连接直接关掉——
     *   设备那头是异步换到阿里云的，这边不关的话，那条没人读了的连接会把接下来的通知吞掉
     */
    fun setPushSse(memberId: Long, sse: Boolean): MemberInfo {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (member.pushSse) {
            pushRouter.memberChangedOverRealtime(member.tenantId, memberId)
        } else {
            pushRouter.memberChanged(member.tenantId, memberId)
        }
        member.pushSse = sse
        memberMapper.updateById(member)
        if (sse) {
            pushRouter.memberChangedOverRealtime(member.tenantId, memberId)
        } else {
            pushRouter.disconnectRealtime(memberId)
        }
        return me(memberId)
    }

    /** 修改密码：校验原密码，成功后吊销全部刷新令牌（所有设备重新登录） */
    @Transactional
    fun changePassword(memberId: Long, oldPassword: String, newPassword: String) {
        val member = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (!passwordEncoder.matches(oldPassword, member.passwordHash)) {
            throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG, "原密码不正确")
        }
        member.passwordHash = passwordEncoder.encode(newPassword)
        memberMapper.updateById(member)
        // 只吊销该成员的刷新令牌（其他用户不受影响）
        refreshTokenMapper.delete(QueryWrapper<RefreshToken>().eq("member_id", memberId))
    }

    // ---------- 内部实现 ----------

    private fun joinTenant(req: RegisterRequest): TokenResponse {
        val code = req.joinCode?.trim()?.uppercase()
            ?: throw ApiException(ErrorCode.INVALID_JOIN_CODE)
        val tenant = tenantMapper.selectOne(
            QueryWrapper<Tenant>().eq("join_code", code)
        ) ?: throw ApiException(ErrorCode.INVALID_JOIN_CODE)

        val member = newMember(tenant.id!!, req, Role.MEMBER)
        memberMapper.insert(member)
        return issueTokens(member, tenant)
    }

    private fun createTenantAndAdmin(req: RegisterRequest): TokenResponse {
        val tenantName = req.tenantName?.takeIf { it.isNotBlank() }
            ?: throw ApiException(ErrorCode.BAD_REQUEST, "创建租户需填写租户名称")

        val tenant = Tenant().apply {
            name = tenantName.take(64)
            joinCode = generateJoinCode()
        }
        tenantMapper.insert(tenant)

        val member = newMember(tenant.id!!, req, Role.ADMIN)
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

    private fun newMember(tenantId: Long, req: RegisterRequest, role: Role): Member = Member().apply {
        this.tenantId = tenantId
        username = req.username
        passwordHash = passwordEncoder.encode(req.password)
        displayName = req.displayName.take(64)
        chatId = uniqueChatId()
        this.role = role
    }

    /** 生成不冲突的用户 ID（创建用户/注册共用） */
    fun uniqueChatId(): String {
        repeat(5) {
            val candidate = generateChatId()
            val count = memberMapper.selectCount(
                QueryWrapper<Member>().eq("chat_id", candidate)
            ) ?: 0L
            if (count == 0L) return candidate
        }
        throw ApiException(ErrorCode.SYSTEM_ERROR, "用户 ID 生成失败，请重试")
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
        // 账号对应的账目人物：有账过的账号才有
        personId = member.id?.let { id -> personMapper.selectOne(QueryWrapper<Person>().eq("member_id", id))?.id },
        simpleView = member.simpleView,
        pushSse = member.pushSse,
        emasPush = pushRouter.emasEnabled,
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
