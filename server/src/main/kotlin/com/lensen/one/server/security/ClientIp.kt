package com.lensen.one.server.security

import jakarta.servlet.http.HttpServletRequest

/**
 * 登录限流用的客户端地址。
 * 应用直接对外时用连接上来的地址，调用方自己填的 X-Forwarded-For 不算数。
 * 连接来自本机或内网（前面有一层反向代理）时，取代理追加的最后一跳，也就是代理真正看到的客户端。
 */
fun clientIp(request: HttpServletRequest): String {
    val merged = request.getHeaders("X-Forwarded-For")
        ?.toList()
        ?.filter { it.isNotBlank() }
        ?.joinToString(",")
        ?.takeIf { it.isNotEmpty() }
    return clientIp(request.remoteAddr, merged)
}

internal fun clientIp(remoteAddr: String?, forwardedFor: String?): String {
    val remote = remoteAddr?.takeIf { it.isNotBlank() } ?: return "unknown"
    if (!isTrustedProxyAddress(remote)) return remote
    val hops = forwardedFor?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    return hops.lastOrNull()?.take(64) ?: remote
}

/** 本机、链路本地、私网。这些地址才可能是我们自己的反向代理，而不是用户 */
internal fun isTrustedProxyAddress(ip: String): Boolean {
    val trimmed = ip.trim().lowercase()
    val host = trimmed.removePrefix("::ffff:").removePrefix("0:0:0:0:0:ffff:")
    if (host == "::1" || host == "0:0:0:0:0:0:0:1") return true
    if (host.contains(':')) {
        val firstHextet = host.substringBefore(':')
        if (firstHextet == "fe80" || (firstHextet.length == 4 && (firstHextet.startsWith("fc") || firstHextet.startsWith("fd")))) {
            return true
        }
    }
    val parts = host.split('.')
    if (parts.size != 4) return false
    val nums = parts.map { it.toIntOrNull() ?: return false }
    if (nums.any { it !in 0..255 }) return false
    val first = nums[0]
    val second = nums[1]
    return first == 10 || first == 127 || (first == 192 && second == 168) || (first == 172 && second in 16..31)
}
