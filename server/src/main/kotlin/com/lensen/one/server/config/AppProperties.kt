package com.lensen.one.server.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app.jwt")
data class JwtProperties(
    /** HMAC-SHA256 密钥，至少 32 字节；生产环境必须通过环境变量注入 */
    var secret: String = "",
    var accessTtlMinutes: Long = 15,
    var refreshTtlDays: Long = 7,
)

@ConfigurationProperties(prefix = "app.push.jpush")
data class JPushProperties(
    var appkey: String = "",
    var masterSecret: String = "",
)
