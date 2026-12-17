package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.mapper.RefreshTokenMapper
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.LocalDateTime

@Component
class RefreshTokenService(
    private val refreshTokenMapper: RefreshTokenMapper,
    private val memberMapper: MemberMapper,
) {
    private val secureRandom = SecureRandom()

    /**
     * 检测到已作废令牌被复用时，立即吊销该成员全部刷新令牌、递增 token_version 失效全部 JWT，
     * 并轮换 push_alias 阻止已泄露设备继续接收 EMAS 推送。
     * 注意：调用方（AuthService.refresh）不再持外层事务，避免 HikariCP 双连接自锁。
     */
    @Transactional
    fun revokeAllFor(memberId: Long) {
        val newAlias = generatePushAlias()
        refreshTokenMapper.update(
            null,
            UpdateWrapper<RefreshToken>().eq("member_id", memberId).set("revoked", true),
        )
        memberMapper.update(
            null,
            UpdateWrapper<Member>()
                .eq("id", memberId)
                .setSql("token_version = token_version + 1")
                .set("push_alias", newAlias),
        )
    }

    /**
     * 登录密码错误时原子递增失败次数并在达到上限时锁定账号。
     * MySQL UPDATE SET 按从左到右求值，先自增 failed_attempts，再按新值判断是否写入 locked_until。
     */
    @Transactional
    fun recordLoginFailure(memberId: Long, maxAttempts: Int, lockMinutes: Long) {
        val lockUntil = LocalDateTime.now().plusMinutes(lockMinutes)
        memberMapper.update(
            null,
            UpdateWrapper<Member>()
                .eq("id", memberId)
                .setSql("failed_attempts = failed_attempts + 1")
                .setSql("locked_until = IF(failed_attempts >= {0}, {1}, locked_until)", maxAttempts, lockUntil),
        )
    }

    /** 生成 128-bit 不可预测随机推送别名（32 位十六进制） */
    fun generatePushAlias(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
