package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.CreateUserBody
import com.lensen.one.server.dto.MemberBrief
import com.lensen.one.server.dto.ProtectedIdView
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Person
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.entity.ReviewAssignment
import com.lensen.one.server.entity.Role
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import com.lensen.one.server.mapper.ReviewAssignmentMapper
import com.lensen.one.server.mapper.TenantMapper
import com.lensen.one.server.push.PushRouter
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.security.SecurityUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** 用户管理（管理员）：直接建号、调整角色、视图开关、备注名称、用户 ID 保护名单、删除账号 */
@Service
class MemberService(
    private val tenantMapper: TenantMapper,
    private val memberMapper: MemberMapper,
    private val personMapper: PersonMapper,
    private val refreshTokenMapper: RefreshTokenMapper,
    private val reviewAssignmentMapper: ReviewAssignmentMapper,
    private val authService: AuthService,
    private val passwordEncoder: PasswordEncoder,
    private val pushRouter: PushRouter,
) {
    fun listMembers(): List<MemberBrief> {
        val tenantId = SecurityUtils.principal().tenantId
        val members = memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).orderByAsc("id")
        )
        return members.map { MemberBrief(it.id!!, it.username, it.displayName, it.role.name, it.simpleView, it.realName, chatId = it.chatId) }
    }

    /**
     * 管理员直接新增用户（可指定角色，含管理员）。
     * 新账号默认是报销视图（Member.simpleView 的默认值）：要用账单相关功能的，再由管理员给 TA 打开账目视图
     */
    @Transactional
    fun createUser(req: CreateUserBody): MemberBrief {
        AuthService.assertPasswordByteLimit(req.password)
        val username = req.username.trim()
        val exists = memberMapper.selectCount(
            QueryWrapper<Member>().eq("username", username)
        ) ?: 0L
        if (exists > 0) throw ApiException(ErrorCode.USERNAME_EXISTS)

        val role = parseRole(req.role)
        val member = Member().apply {
            tenantId = SecurityUtils.principal().tenantId
            this.username = username
            passwordHash = passwordEncoder.encode(req.password)
            displayName = req.displayName.trim().take(64).ifEmpty { username }
            chatId = authService.uniqueChatId()
            pushAlias = authService.generatePushAlias()
            this.role = role
        }
        try {
            memberMapper.insert(member)
        } catch (_: DuplicateKeyException) {
            throw ApiException(ErrorCode.USERNAME_EXISTS)
        }
        return MemberBrief(member.id!!, member.username, member.displayName, member.role.name, member.simpleView, member.realName, chatId = member.chatId)
    }

    /** 调整角色（提升成员为管理员 / 降级）；加租户行锁串行化校验，不允许撤掉租户内最后一个管理员 */
    @Transactional
    fun changeRole(memberId: Long, roleRaw: String): MemberBrief {
        val tenantId = SecurityUtils.principal().tenantId
        tenantMapper.lockById(tenantId)
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        val newRole = parseRole(roleRaw)
        if (target.role == newRole) {
            return MemberBrief(target.id!!, target.username, target.displayName, target.role.name, target.simpleView, target.realName, chatId = target.chatId)
        }
        if (target.role == Role.ADMIN && newRole == Role.MEMBER) {
            val adminCount = memberMapper.selectCount(
                QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", "ADMIN")
            ) ?: 0L
            if (adminCount <= 1) throw ApiException(ErrorCode.BAD_REQUEST, "至少保留一名管理员")
            // 降级为成员后清除指派给 TA 的审核分配，防止对应成员的待审核单据沦为无人可见的孤儿单
            reviewAssignmentMapper.delete(QueryWrapper<ReviewAssignment>().eq("admin_id", memberId))
        }
        val newAlias = authService.generatePushAlias()
        memberMapper.update(
            null,
            UpdateWrapper<Member>()
                .eq("id", memberId)
                .set("role", newRole.name)
                .setSql("token_version = token_version + 1")
                .set("push_alias", newAlias),
        )
        // 角色变更后吊销该成员全部刷新令牌，并立即失效旧访问令牌与 SSE 连接
        revokeRefreshTokens(memberId)
        pushAfterCommit { pushRouter.disconnectRealtime(memberId) }
        return MemberBrief(target.id!!, target.username, target.displayName, newRole.name, target.simpleView, target.realName, chatId = target.chatId)
    }

    /**
     * 给成员开 / 关账目视图（接口字段还叫 simpleView：true = 报销视图 = 账目视图关着，false = 账目视图已打开）。
     * 管理员两种视图都有，不用（也不能）设置。改完推送 me=true 信号即时切换。
     */
    @Transactional
    fun setSimpleView(memberId: Long, enabled: Boolean): MemberBrief {
        val tenantId = SecurityUtils.principal().tenantId
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        if (target.role == Role.ADMIN) {
            throw ApiException(ErrorCode.BAD_REQUEST, "管理员记账和报销两个视图都有，不用设置")
        }
        memberMapper.update(
            null,
            UpdateWrapper<Member>().eq("id", memberId).set("simple_view", enabled),
        )
        pushAfterCommit { pushRouter.memberChanged(tenantId, memberId) }
        return MemberBrief(target.id!!, target.username, target.displayName, target.role.name, enabled, target.realName, chatId = target.chatId)
    }

    /**
     * 删除本团队的一个账号。不能删自己，也不能删掉最后一个管理员（加租户行锁防并发）。
     * 刷新令牌、审核分配（作为提交人或审核人）和反馈随之清理；人物上挂的账号解开，账目本身留着。
     */
    @Transactional
    fun deleteMember(memberId: Long) {
        val tenantId = SecurityUtils.principal().tenantId
        if (memberId == SecurityUtils.memberId()) {
            throw ApiException(ErrorCode.BAD_REQUEST, "不能删除自己的账号")
        }
        tenantMapper.lockById(tenantId)
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        if (target.role == Role.ADMIN) {
            val adminCount = memberMapper.selectCount(
                QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", "ADMIN")
            ) ?: 0L
            if (adminCount <= 1) throw ApiException(ErrorCode.BAD_REQUEST, "至少保留一名管理员")
        }
        reviewAssignmentMapper.delete(QueryWrapper<ReviewAssignment>().eq("admin_id", memberId))
        personMapper.update(null, UpdateWrapper<Person>().eq("member_id", memberId).set("member_id", null))
        memberMapper.deleteById(memberId)
        pushAfterCommit { pushRouter.disconnectRealtime(memberId) }
    }

    /** 给本团队的账号备注名称。空串是清掉。只有管理员能调这个接口，成员列表也只有管理员能看 */
    @Transactional
    fun setRealName(memberId: Long, realName: String): MemberBrief {
        val tenantId = SecurityUtils.principal().tenantId
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        val normalized = realName.trim().take(64).takeIf { it.isNotEmpty() }
        memberMapper.update(null, UpdateWrapper<Member>().eq("id", target.id).set("real_name", normalized))
        return MemberBrief(target.id!!, target.username, target.displayName, target.role.name, target.simpleView, normalized, chatId = target.chatId)
    }

    /** 吊销这个人的全部刷新令牌：访问令牌到期后续不上，只能重新登录 */
    private fun revokeRefreshTokens(memberId: Long) {
        refreshTokenMapper.delete(QueryWrapper<RefreshToken>().eq("member_id", memberId))
    }

    // ---------- 用户 ID 保护名单（管理员配置，普通用户看不到这个功能） ----------

    /** 保护名单（本团队的），按用户 ID 排序 */
    fun listProtectedIds(): List<ProtectedIdView> {
        val tenantId = SecurityUtils.principal().tenantId
        return memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).eq("id_protected", true).orderByAsc("chat_id")
        ).map { ProtectedIdView(it.id!!, it.chatId ?: "", it.displayName, it.username) }
    }

    /**
     * 把一个用户 ID 加进保护名单。只能加本团队的账号；别的不属于这个团队的 ID 一律按「不存在」回答。
     */
    @Transactional
    fun protectId(chatIdRaw: String): ProtectedIdView {
        val chatId = chatIdRaw.trim().uppercase()
        if (!CHAT_ID.matches(chatId)) throw ApiException(ErrorCode.BAD_REQUEST, "用户 ID 是 3 到 8 位字母或数字")
        val target = findInTenant(chatId) ?: throw ApiException(ErrorCode.NOT_FOUND, "该用户 ID 不存在")
        if (target.idProtected) throw ApiException(ErrorCode.BAD_REQUEST, "这个用户 ID 已经在名单里")
        memberMapper.update(null, UpdateWrapper<Member>().eq("id", target.id).set("id_protected", true))
        return ProtectedIdView(target.id!!, chatId, target.displayName, target.username)
    }

    /** 从保护名单里拿掉。已经不在名单里的不用报错，界面刷新一下就是了 */
    @Transactional
    fun unprotectId(chatIdRaw: String) {
        val chatId = chatIdRaw.trim().uppercase()
        val target = findInTenant(chatId) ?: throw ApiException(ErrorCode.NOT_FOUND, "该用户 ID 不存在")
        if (target.idProtected) {
            memberMapper.update(null, UpdateWrapper<Member>().eq("id", target.id).set("id_protected", false))
        }
    }

    /** 这个用户 ID 在本团队里对应的账号；查不到、或者不是本团队的，都返回 null */
    private fun findInTenant(chatId: String): Member? =
        memberMapper.selectOne(QueryWrapper<Member>().eq("chat_id", chatId))
            ?.takeIf { it.tenantId == SecurityUtils.principal().tenantId && !it.chatId.isNullOrBlank() }

    private fun parseRole(raw: String): Role =
        try {
            Role.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "角色仅支持 ADMIN / MEMBER")
        }

    private companion object {
        /** 用户 ID：3–8 位字母或数字（自动生成的是 8 位，也有专门指定的短 ID） */
        val CHAT_ID = Regex("^[A-Z0-9]{3,8}$")
    }
}
