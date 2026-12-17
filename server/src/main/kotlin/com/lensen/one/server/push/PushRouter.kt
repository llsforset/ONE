package com.lensen.one.server.push

import com.lensen.one.server.config.PushProperties
import com.lensen.one.server.entity.Member
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Service

/**
 * 业务代码拿到的 [PushService] 是它：按服务器的配置和每个账号自己的设置，把推送分给长连接和 / 或阿里云 EMAS。
 *
 * - 打开了内置推送的账号（member.pushSse = true）：只走长连接，不碰阿里云
 * - 其余账号：如果服务器开了阿里云，直接走阿里云（同时若长连接有在线设备也顺带发一份，但不因半开 SSE 连接短路抑制阿里云）
 */
@Service
@Primary
class PushRouter(
    private val realtime: RealtimePushService,
    emasProvider: ObjectProvider<EmasPushService>,
    props: PushProperties,
) : PushService {

    private val aliyun: EmasPushService? = if (props.provider == "sse") null else emasProvider.ifAvailable?.takeIf { it.configured }

    val emasEnabled: Boolean get() = aliyun != null

    private val targets: List<PushService> = buildList {
        if (props.provider != "emas" || aliyun == null) add(realtime)
        aliyun?.let { add(it) }
    }

    /** 实时同步信号始终包含 realtime：即使 provider=emas，开启了内置 SSE 的成员也能收到同步信号（未建连的纯 EMAS 成员零开销） */
    private val syncTargets: List<PushService> = buildList {
        add(realtime)
        aliyun?.let { add(it) }
    }

    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        if (member.pushSse) return realtime.sendToMember(member, title, content, clickData)
        // 不再用 any 短路：避免半开 SSE 连接误报 true 吞掉通知且跳过 EMAS
        var ok = false
        for (target in targets) {
            if (target.sendToMember(member, title, content, clickData)) ok = true
        }
        return ok
    }

    override fun sendToMemberAsync(member: Member, title: String, content: String, clickData: Map<String, String>) {
        if (member.pushSse) {
            realtime.sendToMemberAsync(member, title, content, clickData)
            return
        }
        targets.forEach { it.sendToMemberAsync(member, title, content, clickData) }
    }

    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) =
        syncTargets.forEach { it.recordsChanged(tenantId, memberIds, includeAdmins) }

    override fun feedbackAdded(tenantId: Long, memberIds: Collection<Long>) =
        syncTargets.forEach { it.feedbackAdded(tenantId, memberIds) }

    override fun memberChanged(tenantId: Long, memberId: Long) =
        memberChanged(tenantId, memberId, forceEmas = false)

    fun memberChanged(tenantId: Long, memberId: Long, forceEmas: Boolean) {
        realtime.memberChanged(tenantId, memberId)
        aliyun?.memberChanged(tenantId, memberId, forceEmas)
    }

    fun memberChangedOverRealtime(tenantId: Long, memberId: Long) = realtime.memberChanged(tenantId, memberId)

    fun disconnectRealtime(memberId: Long) = realtime.disconnect(memberId)
}
