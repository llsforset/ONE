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
 * - 登录：先按客户端 IP 30 次/分（防单 IP 刷随机用户名塞爆槽位），再按归一化用户名 5 次/分（防单账号爆破，忽略大小写）
 * - 注册：客户端 IP 30 次/分
 * - 文件上传：单账号 60 次/分（防恶意脚本灌爆磁盘）
 *
 * IP / 用户名 / 上传各自独立分表，互不挤占；空闲超过两分钟的桶会被淘汰；表满只拒绝新键，绝不清空已限流的老键。
 */
@Component
class LoginRateLimiter {

    internal var maxSlots: Int = MAX_SLOTS

    private class Slot(val bucket: Bucket, @Volatile var lastSeenMs: Long)

    private val ipSlots = ConcurrentHashMap<String, Slot>()
    private val userSlots = ConcurrentHashMap<String, Slot>()
    private val uploadSlots = ConcurrentHashMap<String, Slot>()
    private val actionSlots = ConcurrentHashMap<String, Slot>()

    private val usernameBandwidth: Bandwidth =
        Bandwidth.builder().capacity(5).refillGreedy(5, Duration.ofMinutes(1)).build()

    private val ipBandwidth: Bandwidth =
        Bandwidth.builder().capacity(30).refillGreedy(30, Duration.ofMinutes(1)).build()

    private val refreshIpBandwidth: Bandwidth =
        Bandwidth.builder().capacity(60).refillGreedy(60, Duration.ofMinutes(1)).build()

    private val downloadIpBandwidth: Bandwidth =
        Bandwidth.builder().capacity(10).refillGreedy(10, Duration.ofMinutes(5)).build()

    private val passwordBandwidth: Bandwidth =
        Bandwidth.builder().capacity(5).refillGreedy(5, Duration.ofMinutes(5)).build()

    private val chatConvBandwidth: Bandwidth =
        Bandwidth.builder().capacity(20).refillGreedy(20, Duration.ofMinutes(1)).build()

    private val writeBandwidth: Bandwidth =
        Bandwidth.builder().capacity(120).refillGreedy(120, Duration.ofMinutes(1)).build()

    private val streamBandwidth: Bandwidth =
        Bandwidth.builder().capacity(30).refillGreedy(30, Duration.ofMinutes(1)).build()

    private val uploadBandwidth: Bandwidth =
        Bandwidth.builder().capacity(60).refillGreedy(60, Duration.ofMinutes(1)).build()

    fun checkLoginAllowed(username: String, clientIp: String) {
        // 先检查 IP 再检查用户名：被封 IP 无法通过随机用户名污染用户桶或误伤受害账号
        consume(ipSlots, "ip:$clientIp", ipBandwidth)
        val normalized = username.trim().lowercase().take(128)
        consume(userSlots, "u:$normalized", usernameBandwidth)
    }

    fun checkRegisterAllowed(clientIp: String) {
        consume(ipSlots, "reg-ip:$clientIp", ipBandwidth)
    }

    fun checkRefreshAllowed(clientIp: String) {
        consume(ipSlots, "ref-ip:$clientIp", refreshIpBandwidth)
    }

    fun checkLogoutAllowed(clientIp: String) {
        consume(ipSlots, "out-ip:$clientIp", refreshIpBandwidth)
    }

    fun checkDownloadAllowed(clientIp: String) {
        consume(ipSlots, "dl-ip:$clientIp", downloadIpBandwidth)
    }

    fun checkPasswordChangeAllowed(memberId: Long) {
        consume(actionSlots, "pw:$memberId", passwordBandwidth)
    }

    fun checkChatConversationAllowed(memberId: Long) {
        consume(actionSlots, "conv:$memberId", chatConvBandwidth)
    }

    fun checkWriteAllowed(memberId: Long) {
        consume(actionSlots, "wr:$memberId", writeBandwidth)
    }

    fun checkStreamAllowed(memberId: Long) {
        consume(actionSlots, "sse:$memberId", streamBandwidth)
    }

    fun checkUploadAllowed(memberId: Long) {
        consume(uploadSlots, "up:$memberId", uploadBandwidth)
    }

    private fun consume(table: ConcurrentHashMap<String, Slot>, key: String, bandwidth: Bandwidth) {
        val now = System.currentTimeMillis()
        if (table.size > maxSlots) evictIdle(table, now)
        val existing = table[key]
        if (existing != null) {
            existing.lastSeenMs = now
            if (!existing.bucket.tryConsume(1)) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
            return
        }
        if (table.size >= maxSlots) {
            evictIdle(table, now)
            if (table.size >= maxSlots) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
        }
        val created = table.computeIfAbsent(key) {
            Slot(Bucket.builder().addLimit(bandwidth).build(), now)
        }
        created.lastSeenMs = now
        if (!created.bucket.tryConsume(1)) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
    }

    /** 只删长时间没人碰的桶。刚用过的留下来，限制还在 */
    private fun evictIdle(table: ConcurrentHashMap<String, Slot>, now: Long) {
        val idleBefore = now - IDLE_MS
        val iterator = table.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.lastSeenMs < idleBefore) iterator.remove()
        }
    }

    private companion object {
        const val MAX_SLOTS = 10_000
        val IDLE_MS: Long = Duration.ofMinutes(6).toMillis()
    }
}
