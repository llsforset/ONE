package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.CreateUserBody
import com.lensen.one.server.dto.MemberBrief
import com.lensen.one.server.dto.ProfileBody
import com.lensen.one.server.dto.ProtectedIdView
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Role
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.PersonMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import com.lensen.one.server.push.PushService
import com.lensen.one.server.push.pushAfterCommit
import com.lensen.one.server.security.SecurityUtils
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** 用户管理（管理员）：直接建号、调整角色；个人资料/密码 */
@Service
class MemberService(
    private val memberMapper: MemberMapper,
    private val personMapper: PersonMapper,
    private val refreshTokenMapper: RefreshTokenMapper,
    private val authService: AuthService,
    private val passwordEncoder: PasswordEncoder,
    private val pushService: PushService,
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
        val exists = memberMapper.selectCount(
            QueryWrapper<Member>().eq("username", req.username)
        ) ?: 0L
        if (exists > 0) throw ApiException(ErrorCode.USERNAME_EXISTS)

        val role = parseRole(req.role)
        val member = Member().apply {
            tenantId = SecurityUtils.principal().tenantId
            username = req.username
            passwordHash = passwordEncoder.encode(req.password)
            displayName = req.displayName.take(64)
            chatId = authService.uniqueChatId()
            this.role = role
        }
        memberMapper.insert(member)
        return MemberBrief(member.id!!, member.username, member.displayName, member.role.name, member.simpleView, member.realName, chatId = member.chatId)
    }

    /** 调整角色（提升成员为管理员 / 降级）；不允许撤掉租户内最后一个管理员 */
    @Transactional
    fun changeRole(memberId: Long, roleRaw: String): MemberBrief {
        // member 表不走租户插件，必须自己核对是不是本团队的人
        val tenantId = SecurityUtils.principal().tenantId
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        val newRole = parseRole(roleRaw)
        if (target.role == Role.ADMIN && newRole == Role.MEMBER) {
            val adminCount = memberMapper.selectCount(
                QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", "ADMIN")
            ) ?: 0L
            if (adminCount <= 1) throw ApiException(ErrorCode.BAD_REQUEST, "至少保留一名管理员")
        }
        target.role = newRole
        memberMapper.updateById(target)
        // 角色变更后只吊销该成员的刷新令牌，强制重新登录获取新角色
        revokeRefreshTokens(memberId)
        return MemberBrief(target.id!!, target.username, target.displayName, target.role.name, target.simpleView, target.realName, chatId = target.chatId)
    }

    /**
     * 给成员开 / 关账目视图（接口字段还叫 simpleView：true = 报销视图 = 账目视图关着，false = 账目视图已打开）。
     * 新账号默认是报销视图；只有管理员能在这里给 TA 打开账目视图。只能是本租户的成员账号——
     * 管理员两种视图都有，不用（也不能）设置。
     * 改完不用对方重新登录：提交之后给 TA 的 App 推一个信号（me=true），TA 的界面马上按新视图换过去；
     * 就算 TA 那时没连着，服务端每次请求也是现查的，账单相关的接口当场就放开 / 拒绝，不用等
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
        target.simpleView = enabled
        memberMapper.updateById(target)
        pushAfterCommit { pushService.memberChanged(tenantId, memberId) }
        return MemberBrief(target.id!!, target.username, target.displayName, target.role.name, target.simpleView, target.realName, chatId = target.chatId)
    }

    /**
     * 删除本团队的一个账号。不能删自己，也不能删掉最后一个管理员。
     * 刷新令牌和审核分配随外键一起去掉；人物上挂的账号解开，账目本身留着。
     */
    @Transactional
    fun deleteMember(memberId: Long) {
        val tenantId = SecurityUtils.principal().tenantId
        if (memberId == SecurityUtils.memberId()) {
            throw ApiException(ErrorCode.BAD_REQUEST, "不能删除自己的账号")
        }
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        if (target.role == Role.ADMIN) {
            val adminCount = memberMapper.selectCount(
                QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", "ADMIN")
            ) ?: 0L
            if (adminCount <= 1) throw ApiException(ErrorCode.BAD_REQUEST, "至少保留一名管理员")
        }
        personMapper.update(null, com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<com.lensen.one.server.entity.Person>()
            .eq("member_id", memberId).set("member_id", null))
        memberMapper.deleteById(memberId)
    }

    /** 给本团队的账号备注名称。空串是清掉。只有管理员能调这个接口，成员列表也只有管理员能看 */
    @Transactional
    fun setRealName(memberId: Long, realName: String): MemberBrief {
        val tenantId = SecurityUtils.principal().tenantId
        val target = memberMapper.selectById(memberId)
            ?.takeIf { it.tenantId == tenantId }
            ?: throw ApiException(ErrorCode.NOT_FOUND, "成员不存在")
        target.realName = realName.trim().take(64).takeIf { it.isNotEmpty() }
        memberMapper.updateById(target)
        if (target.realName == null) {
            memberMapper.update(null, UpdateWrapper<Member>().eq("id", target.id).set("real_name", null))
        }
        return MemberBrief(target.id!!, target.username, target.displayName, target.role.name, target.simpleView, target.realName, chatId = target.chatId)
    }

    /** 吊销这个人的全部刷新令牌：访问令牌到期后续不上，只能重新登录 */
    private fun revokeRefreshTokens(memberId: Long) {
        refreshTokenMapper.delete(QueryWrapper<com.lensen.one.server.entity.RefreshToken>().eq("member_id", memberId))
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
     * 不用让对方重新登录：名单是服务端建会话的时候现查的，对方的 App 里没有任何和它有关的显示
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

    private companion object {
        /** 用户 ID：3–8 位字母或数字（自动生成的是 8 位，也有专门指定的短 ID） */
        val CHAT_ID = Regex("^[A-Z0-9]{3,8}$")
    }

    /** 编辑个人资料（昵称） */
    fun updateProfile(displayName: String): MemberInfoLike {
        val member = memberMapper.selectById(SecurityUtils.memberId())
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        member.displayName = displayName.trim().take(64)
        memberMapper.updateById(member)
        return MemberInfoLike(member.id!!, member.username, member.displayName, member.role.name, member.chatId)
    }

    /** 修改密码：校验旧密码；成功后吊销全部刷新令牌（含本机），安全优先 */
    @Transactional
    fun changePassword(oldPassword: String, newPassword: String) {
        val member = memberMapper.selectById(SecurityUtils.memberId())
            ?: throw ApiException(ErrorCode.UNAUTHORIZED)
        if (!passwordEncoder.matches(oldPassword, member.passwordHash)) {
            throw ApiException(ErrorCode.USERNAME_OR_PASSWORD_WRONG, "原密码不正确")
        }
        member.passwordHash = passwordEncoder.encode(newPassword)
        memberMapper.updateById(member)
        // 密码变更后吊销该成员全部刷新令牌（其他用户不受影响）
        refreshTokenMapper.delete(QueryWrapper<com.lensen.one.server.entity.RefreshToken>().eq("member_id", SecurityUtils.memberId()))
    }

    private fun parseRole(raw: String): Role =
        try {
            Role.valueOf(raw.trim().uppercase())
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST, "角色仅支持 ADMIN / MEMBER")
        }
}

/** 资料/密码接口的轻量返回 */
data class MemberInfoLike(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    val chatId: String?,
)
