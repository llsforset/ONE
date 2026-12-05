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
 * 有新消息 / 审核提醒 / 还款提醒时顺着它推下去；账单、待办有变动时也靠它让大家的 App 马上重新拉数据。
 * 不依赖任何第三方推送服务。
 *
 * 这个人一条连接都没有（App 没开着）时 sendToMember 返回 false：聊天、审核提醒的调用方不看返回值；
 * 定时任务里的提醒会因此留到下一轮再试，等他下次连上时补发。
 */
@Service
class RealtimePushService(private val objectMapper: ObjectMapper) : PushService {

    private val log = LoggerFactory.getLogger(RealtimePushService::class.java)

    /** 一条长连接：谁的、哪个租户、是不是管理员（数据变动的通知按这两样挑人） */
    private class Session(val emitter: SseEmitter, val memberId: Long, val tenantId: Long, val admin: Boolean)

    /** memberId -> 这个人的所有连接（同一个账号可能同时在两台设备上登录） */
    private val sessions = ConcurrentHashMap<Long, MutableSet<Session>>()

    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        val memberId = member.id!!
        val list = sessions[memberId]?.toList().orEmpty()
        // 一条连接都没有是常态（App 没开着），定时任务每分钟会来试一次，只打到 debug；有连接才记一行，方便排查「怎么没收到通知」
        if (list.isEmpty()) {
            log.debug("推送通知：memberId={} 没有在线连接，{} - {}", memberId, title, content)
            return false
        }
        val payload = objectMapper.writeValueAsString(
            PushNotice(title = title, content = content, conversationId = clickData["conversationId"]),
        )
        val delivered = list.count { send(memberId, it, payload) }
        log.info("推送通知：memberId={}「{}」送达 {}/{} 条连接", memberId, title, delivered, list.size)
        return delivered > 0
    }

    /**
     * 账单 / 待办有变动（实时同步）：让相关的人的 App 马上重新拉数据。
     * 发给同租户在线的管理员（includeAdmins 时），加上 memberIds 里的账号（这笔账名下的成员、提交它的人）。
     * 通知里不带任何内容，只是「数据变了，来拉」的信号，所以不会把别人账目的内容漏给不该看的人。
     */
    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = ""))
        var delivered = 0
        sessions.forEach { (memberId, set) ->
            set.toList().forEach { session ->
                if (session.tenantId == tenantId && ((includeAdmins && session.admin) || memberId in memberIds)) {
                    if (send(memberId, session, payload)) delivered++
                }
            }
        }
        if (delivered > 0) log.debug("数据变动通知：tenantId={} 送达 {} 条连接", tenantId, delivered)
    }

    /** App 建立长连接时调 */
    fun open(memberId: Long, tenantId: Long, admin: Boolean): SseEmitter {
        // 不设超时：靠下面的心跳发现断掉的连接
        val emitter = SseEmitter(0L)
        val session = Session(emitter, memberId, tenantId, admin)
        val emitters = sessions.computeIfAbsent(memberId) { ConcurrentHashMap.newKeySet() }
        emitters.add(session)
        log.info("长连接建立：memberId={}，现在 {} 条", memberId, emitters.size)
        val cleanup = Runnable { remove(memberId, session) }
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
        sessions.forEach { (memberId, set) ->
            set.toList().forEach { session ->
                try {
                    session.emitter.send(SseEmitter.event().comment("ping"))
                    alive++
                } catch (_: Exception) {
                    remove(memberId, session)
                }
            }
        }
        if (alive > 0) log.debug("长连接心跳：{} 条连接在线", alive)
    }

    /** 发一条；连接已经断了就清掉，返回 false */
    private fun send(memberId: Long, session: Session, payload: String): Boolean = try {
        session.emitter.send(SseEmitter.event().name("notice").data(payload, MediaType.APPLICATION_JSON))
        true
    } catch (_: Exception) {
        remove(memberId, session)
        false
    }

    private fun remove(memberId: Long, session: Session) {
        sessions[memberId]?.let { set ->
            set.remove(session)
            if (set.isEmpty()) sessions.remove(memberId, set)
        }
        runCatching { session.emitter.complete() }
    }
}
