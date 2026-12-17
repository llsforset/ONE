package com.lensen.one.server.push

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.PushNotice
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Role
import com.lensen.one.server.mapper.MemberMapper
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.util.ArrayDeque
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
class RealtimePushService(
    private val objectMapper: ObjectMapper,
    private val memberMapper: MemberMapper? = null,
) : PushService {

    private val log = LoggerFactory.getLogger(RealtimePushService::class.java)
    private val eventSeq = AtomicLong(0L)
    private val totalSessions = AtomicInteger(0)

    /** 有界异步发送池：防止慢 TCP 客户端阻塞业务 HTTP 线程或心跳线程，队列满时丢弃并记录日志 */
    private val sendExecutor = ThreadPoolExecutor(
        2,
        4,
        60L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(512),
        { r -> Thread(r, "sse-send").apply { isDaemon = true } },
    ) { _, _ -> log.warn("SSE 异步发送队列已满（512），丢弃一条推送") }

    @PreDestroy
    fun shutdown() = sendExecutor.shutdownNow()

    private class Session(
        val emitter: SseEmitter,
        val memberId: Long,
        val tenantId: Long,
        val admin: Boolean,
        val tokenVersion: Int,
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

    override fun sendToMemberAsync(member: Member, title: String, content: String, clickData: Map<String, String>) {
        val memberId = member.id ?: return
        val payload = objectMapper.writeValueAsString(
            PushNotice(title = title, content = content, conversationId = clickData["conversationId"]),
        )
        val eventId = eventSeq.incrementAndGet()
        rememberEvent(memberId, BufferedEvent(eventId, payload, System.currentTimeMillis()))
        val list = sessions[memberId]?.toList().orEmpty()
        if (list.isEmpty()) return
        sendExecutor.execute {
            runCatching { list.forEach { send(memberId, it, payload, eventId) } }
        }
    }

    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) =
        dataChanged(tenantId, memberIds.toSet(), includeAdmins)

    override fun feedbackAdded(tenantId: Long, memberIds: Collection<Long>) =
        dataChanged(tenantId, memberIds.toSet(), includeAdmins = true)

    override fun memberChanged(tenantId: Long, memberId: Long) {
        val payload = objectMapper.writeValueAsString(
            PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = "", me = true),
        )
        val targets = sessions[memberId]?.toList().orEmpty().filter { it.tenantId == tenantId }
        if (targets.isEmpty()) return
        sendExecutor.execute {
            runCatching { targets.forEach { send(memberId, it, payload, eventId = null) } }
        }
    }

    private fun dataChanged(tenantId: Long, memberIds: Set<Long>, includeAdmins: Boolean) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = ""))
        val targets = buildList {
            sessions.forEach { (memberId, set) ->
                set.toList().forEach { session ->
                    if (session.tenantId == tenantId && ((includeAdmins && session.admin) || memberId in memberIds)) {
                        add(memberId to session)
                    }
                }
            }
        }
        if (targets.isEmpty()) return
        sendExecutor.execute {
            runCatching {
                val delivered = targets.count { (memberId, session) -> send(memberId, session, payload, eventId = null) }
                if (delivered > 0) log.debug("数据变动通知：tenantId={} 送达 {} 条连接", tenantId, delivered)
            }
        }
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
    fun open(memberId: Long, tenantId: Long, admin: Boolean, tokenVersion: Int = 0, lastEventId: Long? = null): SseEmitter {
        if (totalSessions.get() >= MAX_GLOBAL_SESSIONS) {
            throw ApiException(ErrorCode.TOO_MANY_ATTEMPTS, "当前连接数已达上限，请稍后再试")
        }
        val emitter = SseEmitter(SESSION_TIMEOUT_MS)
        val session = Session(emitter, memberId, tenantId, admin, tokenVersion)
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
        totalSessions.incrementAndGet()
        evicted?.let { old -> closeSession(old) }
        log.info("长连接建立：memberId={}，现在 {} 条（全局 {} 条）", memberId, emitters.size, totalSessions.get())
        val cleanup = Runnable { remove(memberId, session) }
        emitter.onCompletion(cleanup)
        emitter.onTimeout(cleanup)
        emitter.onError { cleanup.run() }

        // 二次核验成员状态：封堵 JwtAuthFilter 与 sessions.compute 之间恰好发生改密/降权/删号的窗口
        if (!isSessionStillValid(session)) {
            remove(memberId, session)
            return emitter
        }

        val initOk = synchronized(session.sendLock) {
            runCatching { emitter.send(SseEmitter.event().comment("connected")) }.isSuccess
        }
        if (!initOk) {
            remove(memberId, session)
            return emitter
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

    /** 心跳：每 30 秒核验成员有效性并异步发送 ping，顺带清理过期事件缓冲 */
    @Scheduled(fixedDelay = 30_000)
    fun heartbeat() {
        val memberIds = sessions.keys.toList()
        val mapper = memberMapper
        val liveMembers = if (mapper != null && memberIds.isNotEmpty()) {
            runCatching { mapper.selectBatchIds(memberIds).associateBy { it.id!! } }.getOrNull()
        } else null

        var alive = 0
        sessions.forEach { (memberId, set) ->
            set.toList().forEach { session ->
                if (liveMembers != null) {
                    val m = liveMembers[memberId]
                    val valid = m != null && m.tokenVersion == session.tokenVersion &&
                        m.tenantId == session.tenantId && (m.role == Role.ADMIN) == session.admin
                    if (!valid) {
                        remove(memberId, session)
                        return@forEach
                    }
                }
                if (!session.closed.get()) {
                    alive++
                    sendExecutor.execute {
                        val ok = synchronized(session.sendLock) {
                            if (session.closed.get()) return@synchronized false
                            runCatching { session.emitter.send(SseEmitter.event().comment("ping")) }.isSuccess
                        }
                        if (!ok) remove(memberId, session)
                    }
                }
            }
        }
        pruneRecentEvents()
        if (alive > 0) log.debug("长连接心跳：{} 条连接在线", alive)
    }

    private fun isSessionStillValid(session: Session): Boolean {
        val mapper = memberMapper ?: return true
        val m = runCatching { mapper.selectById(session.memberId) }.getOrNull() ?: return false
        return m.tokenVersion == session.tokenVersion &&
            m.tenantId == session.tenantId &&
            (m.role == Role.ADMIN) == session.admin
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
        closeSession(session)
    }

    private fun closeSession(session: Session) {
        if (session.closed.compareAndSet(false, true)) {
            totalSessions.updateAndGet { (it - 1).coerceAtLeast(0) }
            runCatching { session.emitter.complete() }
        }
    }

    private fun rememberEvent(memberId: Long, event: BufferedEvent) {
        recentEvents.compute(memberId) { _, existing ->
            val deque = existing ?: ArrayDeque()
            // 离线定时提醒每分钟重试时去重相邻相同载荷，避免重连时连弹 3 条重复通知
            if (deque.peekLast()?.payload != event.payload) {
                deque.addLast(event)
                while (deque.size > RECENT_MAX) deque.removeFirst()
            }
            deque
        }
    }

    private fun missedEvents(memberId: Long, afterId: Long): List<BufferedEvent> {
        val cutoff = System.currentTimeMillis() - RECENT_TTL_MS
        var result: List<BufferedEvent> = emptyList()
        recentEvents.computeIfPresent(memberId) { _, deque ->
            while (deque.isNotEmpty() && deque.first().atMs < cutoff) deque.removeFirst()
            result = deque.filter { it.id > afterId }
            if (deque.isEmpty()) null else deque
        }
        return result
    }

    private fun pruneRecentEvents() {
        val cutoff = System.currentTimeMillis() - RECENT_TTL_MS
        recentEvents.keys.toList().forEach { key ->
            recentEvents.computeIfPresent(key) { _, deque ->
                while (deque.isNotEmpty() && deque.first().atMs < cutoff) deque.removeFirst()
                if (deque.isEmpty()) null else deque
            }
        }
    }

    private companion object {
        const val MAX_SESSIONS_PER_MEMBER = 5
        const val MAX_GLOBAL_SESSIONS = 2_000
        const val SESSION_TIMEOUT_MS = 30 * 60 * 1000L
        const val RECENT_MAX = 32
        const val RECENT_TTL_MS = 3 * 60 * 1000L
    }
}
