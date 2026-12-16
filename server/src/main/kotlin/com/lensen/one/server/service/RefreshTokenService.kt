package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Component
class RefreshTokenService(
    private val refreshTokenMapper: RefreshTokenMapper,
    private val memberMapper: MemberMapper,
) {

    /**
     * 独立新事务（REQUIRES_NEW）：检测到已作废令牌被复用时立即吊销该成员全部刷新令牌，
     * 并递增 token_version 立即失效全部已签发的访问令牌（不受调用方事务随后回滚的影响）。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun revokeAllFor(memberId: Long) {
        refreshTokenMapper.update(
            null,
            UpdateWrapper<RefreshToken>().eq("member_id", memberId).set("revoked", true),
        )
        memberMapper.update(
            null,
            UpdateWrapper<Member>().eq("id", memberId).setSql("token_version = token_version + 1"),
        )
    }

    /**
     * 独立新事务（REQUIRES_NEW）：登录密码错误时持久化失败次数与锁定截止时间，
     * 不受外层 login() 抛出 ApiException 导致的事务回滚影响。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun recordLoginFailure(memberId: Long, maxAttempts: Int, lockMinutes: Long) {
        val member = memberMapper.selectById(memberId) ?: return
        val next = member.failedAttempts + 1
        val wrap = UpdateWrapper<Member>()
            .eq("id", memberId)
            .set("failed_attempts", next)
        if (next >= maxAttempts) {
            wrap.set("locked_until", LocalDateTime.now().plusMinutes(lockMinutes))
        }
        memberMapper.update(null, wrap)
    }
}
