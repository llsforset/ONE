package com.lensen.one.server.controller

import com.lensen.one.server.push.RealtimePushService
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.SecurityUtils
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter

@RestController
@RequestMapping("/api/push")
class PushStreamController(
    private val push: RealtimePushService,
    private val rateLimiter: LoginRateLimiter,
) {

    /** 长连接（SSE）：登录后由 App 建立；重连带 Last-Event-ID 时自动补发断线期间遗漏的短期通知 */
    @GetMapping("/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun stream(
        @RequestHeader(value = "Last-Event-ID", required = false) lastEventId: String?,
        response: HttpServletResponse,
    ): SseEmitter {
        val me = SecurityUtils.principal()
        rateLimiter.checkStreamAllowed(me.memberId)
        // 明确告知 nginx 禁用 SSE 缓冲，降低半开连接缓冲吞通知的概率
        response.setHeader("X-Accel-Buffering", "no")
        response.setHeader("Cache-Control", "no-cache")
        return push.open(me.memberId, me.tenantId, me.role == "ADMIN", me.tokenVersion, lastEventId?.trim()?.toLongOrNull())
    }
}
