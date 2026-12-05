package com.lensen.one.server.controller

import com.lensen.one.server.push.RealtimePushService
import com.lensen.one.server.security.SecurityUtils
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter

@RestController
@RequestMapping("/api/push")
class PushStreamController(private val push: RealtimePushService) {

    /** 长连接（SSE）：登录后由 App 建立并一直开着，服务端有新消息 / 提醒时从这里推下来 */
    @GetMapping("/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun stream(): SseEmitter {
        val me = SecurityUtils.principal()
        return push.open(me.memberId, me.tenantId, me.role == "ADMIN")
    }
}
