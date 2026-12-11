package com.lensen.one.server.security

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import io.github.bucket4j.Bandwidth
import io.github.bucket4j.Bucket
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * 敏感端点限流：
 * - 登录：用户名 5 次/分（防单账号爆破）+ 客户端 IP 30 次/分（防分布式撞库，容忍 NAT 共网）
 * - 注册：客户端 IP 30 次/分（防批量注册）
 *
 * 桶只放在内存里。空闲超过两分钟的删掉，避免一直涨。
 * 表满了只拒绝新的键，不清空：清空会把正在被限制的用户名一起放行。
 */
@Component
class LoginRateLimiter {

    internal var maxSlots: Int = MAX_SLOTS

    private class Slot(val bucket: Bucket, @Volatile var lastSeenMs: Long)

    private val slots = ConcurrentHashMap<String, Slot>()

    private val usernameBandwidth: Bandwidth =
        Bandwidth.builder().capacity(5).refillGreedy(5, Duration.ofMinutes(1)).build()

    private val ipBandwidth: Bandwidth =
        Bandwidth.builder().capacity(30).refillGreedy(30, Duration.ofMinutes(1)).build()

    fun checkLoginAllowed(username: String, clientIp: String) {
        consume("u:$username", usernameBandwidth)
        consume("ip:$clientIp", ipBandwidth)
    }

    fun checkRegisterAllowed(clientIp: String) {
        consume("reg-ip:$clientIp", ipBandwidth)
    }

    private fun consume(key: String, bandwidth: Bandwidth) {
        val now = System.currentTimeMillis()
        if (slots.size > maxSlots) evictIdle(now)
        val existing = slots[key]
        if (existing != null) {
            existing.lastSeenMs = now
            if (!existing.bucket.tryConsume(1)) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
            return
        }
        if (slots.size >= maxSlots) {
            evictIdle(now)
            if (slots.size >= maxSlots) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
        }
        val created = slots.computeIfAbsent(key) {
            Slot(Bucket.builder().addLimit(bandwidth).build(), now)
        }
        created.lastSeenMs = now
        if (!created.bucket.tryConsume(1)) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
    }

    /** 只删长时间没人碰的桶。刚用过的留下来，限制还在 */
    private fun evictIdle(now: Long) {
        val idleBefore = now - IDLE_MS
        val iterator = slots.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.lastSeenMs < idleBefore) iterator.remove()
        }
    }

    private companion object {
        const val MAX_SLOTS = 10_000
        val IDLE_MS: Long = Duration.ofMinutes(2).toMillis()
    }
}
