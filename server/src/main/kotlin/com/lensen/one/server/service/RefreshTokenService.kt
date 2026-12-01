package com.lensen.one.server.service

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper
import com.lensen.one.server.entity.RefreshToken
import com.lensen.one.server.mapper.RefreshTokenMapper
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

@Component
class RefreshTokenService(private val refreshTokenMapper: RefreshTokenMapper) {

    /**
     * 独立新事务（REQUIRES_NEW）：检测到已作废令牌被复用时立即吊销该成员全部刷新令牌，
     * 不受调用方事务随后回滚的影响。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun revokeAllFor(memberId: Long) {
        refreshTokenMapper.update(
            null,
            UpdateWrapper<RefreshToken>().eq("member_id", memberId).set("revoked", true),
        )
    }
}
