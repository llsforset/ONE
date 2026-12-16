package com.lensen.one.server.push

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.dto.PushNotice
import com.lensen.one.server.entity.Member
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 长连接推送：每个登录着的 App 和 GET /api/push/stream 之间有一条 SSE 长连接。
 *
 * 加固项：
 * 1. 每条连接加独立发送锁（SseEmitter.send 非线程安全，防业务线程与心跳线程并发损坏帧）
 * 2. 单用户最多保持 [MAX_SESSIONS_PER_MEMBER] 条连接，超限关闭最早一条（防连接泄漏/DoS）
 * 3. 为业务通知事件分配单调递增 id 并保留短期环形缓冲（[RECENT_MAX] 条 / [RECENT_TTL_MS]），
 *    客户端断线重连携带 Last-Event-ID 时自动补发断线/半开期间被吞的通知
 */
@Service
class RealtimePushService(private val objectMapper: ObjectMapper) : PushService {

    private val log = LoggerFactory.getLogger(RealtimePushService::class.java)
    private val eventSeq = AtomicLong(0L)

    private class Session(
        val emitter: SseEmitter,
        val memberId: Long,
        val tenantId: Long,
        val admin: Boolean,
        val createdAt: Long = System.currentTimeMillis(),
    ) {
        val sendLock = Any()
        val closed = AtomicBoolean(false)
    }

    private data class BufferedEvent(val id: Long, val payload: String, val atMs: Long)

    /** memberId -> 这个人的所有连接 */
    private val sessions = ConcurrentHashMap<Long, MutableSet<Session>>()

    /** memberId -> 最近通知缓冲（仅缓存通知类事件，用于 Last-Event-ID 断线重放） */
    private val recentEvents = ConcurrentHashMap<Long, ArrayDeque<BufferedEvent>>()

    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        val memberId = member.id!!
        val payload = objectMapper.writeValueAsString(
            PushNotice(title = title, content = content, conversationId = clickData["conversationId"]),
        )
        val eventId = eventSeq.incrementAndGet()
        rememberEvent(memberId, BufferedEvent(eventId, payload, System.currentTimeMillis()))

        val list = sessions[memberId]?.toList().orEmpty()
        if (list.isEmpty()) {
            log.debug("推送通知：memberId={} 没有在线连接，{}", memberId, title)
            return false
        }
        val delivered = list.count { send(memberId, it, payload, eventId) }
        log.info("推送通知：memberId={}「{}」送达 {}/{} 条连接", memberId, title, delivered, list.size)
        return delivered > 0
    }

    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) =
        dataChanged(tenantId, memberIds.toSet(), includeAdmins)

    override fun feedbackAdded(tenantId: Long, memberIds: Collection<Long>) =
        dataChanged(tenantId, memberIds.toSet(), includeAdmins = true)

    override fun memberChanged(tenantId: Long, memberId: Long) {
        val payload = objectMapper.writeValueAsString(
            PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = "", me = true),
        )
        sessions[memberId]?.toList().orEmpty().forEach { session ->
            if (session.tenantId == tenantId) send(memberId, session, payload, eventId = null)
        }
    }

    private fun dataChanged(tenantId: Long, memberIds: Set<Long>, includeAdmins: Boolean) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = ""))
        var delivered = 0
        sessions.forEach { (memberId, set) ->
            set.toList().forEach { session ->
                if (session.tenantId == tenantId && ((includeAdmins && session.admin) || memberId in memberIds)) {
                    if (send(memberId, session, payload, eventId = null)) delivered++
                }
            }
        }
        if (delivered > 0) log.debug("数据变动通知：tenantId={} 送达 {} 条连接", tenantId, delivered)
    }

    /** 主动摘掉并关闭该成员的全部长连接（关闭内置推送、改密、改角色、退出登录、删号时调用） */
    fun disconnect(memberId: Long) {
        recentEvents.remove(memberId)
        val list = sessions[memberId]?.toList().orEmpty()
        if (list.isEmpty()) return
        list.forEach { remove(memberId, it) }
        log.info("长连接关闭：memberId={}，{} 条", memberId, list.size)
    }

    /** App 建立长连接时调；传入 lastEventId 时自动重放断线期间错过的短期通知 */
    fun open(memberId: Long, tenantId: Long, admin: Boolean, lastEventId: Long? = null): SseEmitter {
        val emitter = SseEmitter(0L)
        val session = Session(emitter, memberId, tenantId, admin)
        var evicted: Session? = null
        val emitters = sessions.compute(memberId) { _, existing ->
            val set = existing ?: ConcurrentHashMap.newKeySet()
            if (set.size >= MAX_SESSIONS_PER_MEMBER) {
                evicted = set.minByOrNull { it.createdAt }
                evicted?.let { set.remove(it) }
            }
            set.add(session)
            set
        }!!
        evicted?.let { old ->
            if (old.closed.compareAndSet(false, true)) runCatching { old.emitter.complete() }
        }
        log.info("长连接建立：memberId={}，现在 {} 条", memberId, emitters.size)
        val cleanup = Runnable { remove(memberId, session) }
        emitter.onCompletion(cleanup)
        emitter.onTimeout(cleanup)
        emitter.onError { cleanup.run() }

        synchronized(session.sendLock) {
            runCatching { emitter.send(SseEmitter.event().comment("connected")) }
        }
        // 断线重连补发：回放 id > lastEventId 且未过期的通知，防止 TCP 半开期间吞通知
        if (lastEventId != null && lastEventId > 0L) {
            val missed = missedEvents(memberId, lastEventId)
            for (ev in missed) {
                if (!send(memberId, session, ev.payload, ev.id)) break
            }
            if (missed.isNotEmpty()) {
                log.info("长连接补发：memberId={} 补发 {} 条（after id={}）", memberId, missed.size, lastEventId)
            }
        }
        return emitter
    }

    /** 心跳：每 30 秒给每条连接发一行注释，顺带清理过期事件缓冲 */
    @Scheduled(fixedDelay = 30_000)
    fun heartbeat() {
        var alive = 0
        sessions.forEach { (memberId, set) ->
            set.toList().forEach { session ->
                val ok = synchronized(session.sendLock) {
                    if (session.closed.get()) return@synchronized false
                    try {
                        session.emitter.send(SseEmitter.event().comment("ping"))
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                if (ok) alive++ else remove(memberId, session)
            }
        }
        pruneRecentEvents()
        if (alive > 0) log.debug("长连接心跳：{} 条连接在线", alive)
    }

    private fun send(memberId: Long, session: Session, payload: String, eventId: Long?): Boolean {
        val ok = synchronized(session.sendLock) {
            if (session.closed.get()) return@synchronized false
            try {
                val builder = SseEmitter.event().name("notice").data(payload, MediaType.APPLICATION_JSON)
                if (eventId != null) builder.id(eventId.toString())
                session.emitter.send(builder)
                true
            } catch (_: Exception) {
                false
            }
        }
        if (!ok) remove(memberId, session)
        return ok
    }

    private fun remove(memberId: Long, session: Session) {
        sessions.compute(memberId) { _, set ->
            if (set == null) return@compute null
            set.remove(session)
            if (set.isEmpty()) null else set
        }
        if (session.closed.compareAndSet(false, true)) {
            runCatching { session.emitter.complete() }
        }
    }

    private fun rememberEvent(memberId: Long, event: BufferedEvent) {
        val deque = recentEvents.computeIfAbsent(memberId) { ArrayDeque() }
        synchronized(deque) {
            deque.addLast(event)
            while (deque.size > RECENT_MAX) deque.removeFirst()
        }
    }

    private fun missedEvents(memberId: Long, afterId: Long): List<BufferedEvent> {
        val deque = recentEvents[memberId] ?: return emptyList()
        val cutoff = System.currentTimeMillis() - RECENT_TTL_MS
        synchronized(deque) {
            while (deque.isNotEmpty() && deque.first().atMs < cutoff) deque.removeFirst()
            return deque.filter { it.id > afterId }
        }
    }

    private fun pruneRecentEvents() {
        val cutoff = System.currentTimeMillis() - RECENT_TTL_MS
        val it = recentEvents.entries.iterator()
        while (it.hasNext()) {
            val deque = it.next().value
            val empty = synchronized(deque) {
                while (deque.isNotEmpty() && deque.first().atMs < cutoff) deque.removeFirst()
                deque.isEmpty()
            }
            if (empty) it.remove()
        }
    }

    private companion object {
        const val MAX_SESSIONS_PER_MEMBER = 5
        const val RECENT_MAX = 32
        const val RECENT_TTL_MS = 3 * 60 * 1000L
    }
}
