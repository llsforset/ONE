package com.lensen.one.server.push

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.dto.PushNotice
import com.lensen.one.server.entity.Member
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.util.concurrent.ConcurrentHashMap

/**
 * 长连接推送：每个登录着的 App 和 GET /api/push/stream 之间有一条 SSE 长连接，
 * 有新消息 / 审核提醒 / 还款提醒时顺着它推下去。不依赖任何第三方推送服务。
 *
 * 这个人一条连接都没有（App 没开着）时返回 false：聊天、审核提醒的调用方不看返回值；
 * 定时任务里的提醒会因此留到下一轮再试，等他下次连上时补发。
 */
@Service
class RealtimePushService(private val objectMapper: ObjectMapper) : PushService {

    private val log = LoggerFactory.getLogger(RealtimePushService::class.java)

    /** memberId -> 这个人的所有连接（同一个账号可能同时在两台设备上登录） */
    private val sessions = ConcurrentHashMap<Long, MutableSet<SseEmitter>>()

    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        val memberId = member.id!!
        val emitters = sessions[memberId]?.toList().orEmpty()
        // 一条连接都没有是常态（App 没开着），定时任务每分钟会来试一次，只打到 debug；有连接才记一行，方便排查「怎么没收到通知」
        if (emitters.isEmpty()) {
            log.debug("推送通知：memberId={} 没有在线连接，{} - {}", memberId, title, content)
            return false
        }
        val payload = objectMapper.writeValueAsString(
            PushNotice(title = title, content = content, conversationId = clickData["conversationId"]),
        )
        var delivered = 0
        emitters.forEach { emitter ->
            try {
                emitter.send(SseEmitter.event().name("notice").data(payload, MediaType.APPLICATION_JSON))
                delivered++
            } catch (_: Exception) {
                // 这条连接已经断了：清掉
                remove(memberId, emitter)
            }
        }
        log.info("推送通知：memberId={}「{}」送达 {}/{} 条连接", memberId, title, delivered, emitters.size)
        return delivered > 0
    }

    /** App 建立长连接时调 */
    fun open(memberId: Long): SseEmitter {
        // 不设超时：靠下面的心跳发现断掉的连接
        val emitter = SseEmitter(0L)
        val emitters = sessions.computeIfAbsent(memberId) { ConcurrentHashMap.newKeySet() }
        emitters.add(emitter)
        log.info("长连接建立：memberId={}，现在 {} 条", memberId, emitters.size)
        val cleanup = Runnable { remove(memberId, emitter) }
        emitter.onCompletion(cleanup)
        emitter.onTimeout(cleanup)
        emitter.onError { cleanup.run() }
        // 连上先发一行注释，客户端和冒烟测试用它确认连接是通的。
        // 此时响应还没正式开始，Spring 会先存着、响应开始后补发
        runCatching { emitter.send(SseEmitter.event().comment("connected")) }
        return emitter
    }

    /** 心跳：每 30 秒给每条连接发一行注释，防止中间设备把空闲连接掐掉，也顺便发现已经断掉的 */
    @Scheduled(fixedDelay = 30_000)
    fun heartbeat() {
        var alive = 0
        sessions.forEach { (memberId, emitters) ->
            emitters.toList().forEach { emitter ->
                try {
                    emitter.send(SseEmitter.event().comment("ping"))
                    alive++
                } catch (_: Exception) {
                    remove(memberId, emitter)
                }
            }
        }
        if (alive > 0) log.debug("长连接心跳：{} 条连接在线", alive)
    }

    private fun remove(memberId: Long, emitter: SseEmitter) {
        sessions[memberId]?.let { set ->
            set.remove(emitter)
            if (set.isEmpty()) sessions.remove(memberId, set)
        }
        runCatching { emitter.complete() }
    }
}
