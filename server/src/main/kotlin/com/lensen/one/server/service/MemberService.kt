package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.CreateUserBody
import com.lensen.one.server.dto.MemberBrief
import com.lensen.one.server.dto.ProfileBody
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Role
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import com.lensen.one.server.security.SecurityUtils
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** 用户管理（管理员）：直接建号、调整角色；个人资料/密码 */
@Service
class MemberService(
    private val memberMapper: MemberMapper,
    private val refreshTokenMapper: RefreshTokenMapper,
    private val authService: AuthService,
    private val passwordEncoder: PasswordEncoder,
) {
    fun listMembers(): List<MemberBrief> {
        val tenantId = SecurityUtils.principal().tenantId
        val members = memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).orderByAsc("id")
        )
        return members.map { MemberBrief(it.id!!, it.username, it.displayName, it.role.name) }
    }

    /** 管理员直接新增用户（可指定角色，含管理员） */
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
        return MemberBrief(member.id!!, member.username, member.displayName, member.role.name)
    }

    /** 调整角色（提升成员为管理员 / 降级）；不允许撤掉租户内最后一个管理员 */
    @Transactional
    fun changeRole(memberId: Long, roleRaw: String): MemberBrief {
        val target = memberMapper.selectById(memberId) ?: throw ApiException(ErrorCode.NOT_FOUND)
        val newRole = parseRole(roleRaw)
        if (target.role == Role.ADMIN && newRole == Role.MEMBER) {
            val tenantId = SecurityUtils.principal().tenantId
            val adminCount = memberMapper.selectCount(
                QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", "ADMIN")
            ) ?: 0L
            if (adminCount <= 1) throw ApiException(ErrorCode.BAD_REQUEST, "至少保留一名管理员")
        }
        target.role = newRole
        memberMapper.updateById(target)
        // 角色变更后只吊销该成员的刷新令牌，强制重新登录获取新角色
        refreshTokenMapper.delete(QueryWrapper<com.lensen.one.server.entity.RefreshToken>().eq("member_id", memberId))
        return MemberBrief(target.id!!, target.username, target.displayName, target.role.name)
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
