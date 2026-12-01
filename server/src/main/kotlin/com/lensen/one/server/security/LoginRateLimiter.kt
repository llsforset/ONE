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
 */
@Component
class LoginRateLimiter {

    private val buckets = ConcurrentHashMap<String, Bucket>()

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
        // 简单防内存膨胀：极端情况下清空重建（本地内存限流即可满足 V1）
        if (buckets.size > 10_000) buckets.clear()
        val bucket = buckets.computeIfAbsent(key) { Bucket.builder().addLimit(bandwidth).build() }
        if (!bucket.tryConsume(1)) throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS)
    }
}
