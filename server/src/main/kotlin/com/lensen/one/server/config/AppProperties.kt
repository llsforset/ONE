package com.lensen.one.server.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app.jwt")
data class JwtProperties(
    /** HMAC-SHA256 密钥，至少 32 字节；生产环境必须通过环境变量注入 */
    var secret: String = "",
    var accessTtlMinutes: Long = 15,
    var refreshTtlDays: Long = 7,
)

/** 推送走哪条路（见 push/PushRouter） */
@ConfigurationProperties(prefix = "app.push")
data class PushProperties(
    /**
     * sse = 只走 App 的长连接（1.1.7 及以前的做法）；
     * emas = 只走阿里云 EMAS；both = 两个都发（新版 App 用阿里云、老版本 App 还连着长连接的过渡期用）
     */
    var provider: String = "sse",
    var emas: EmasProperties = EmasProperties(),
)

/**
 * 阿里云 EMAS 的参数。AppKey 是 EMAS 控制台里这个应用的（和 App 端初始化 SDK 用的是同一个）；
 * AccessKey 是调阿里云接口用的，和 AppKey / AppSecret 不是一回事——要用阿里云账号的 AccessKey，
 * 建议建一个只给了推送权限的 RAM 子账号，别用主账号的
 */
data class EmasProperties(
    var appKey: Long = 0,
    var accessKeyId: String = "",
    var accessKeySecret: String = "",
)
