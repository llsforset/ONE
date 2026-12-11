package com.lensen.one.server.push

import com.lensen.one.server.config.PushProperties
import com.lensen.one.server.entity.Member
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Service

/**
 * 业务代码拿到的 [PushService] 是它：按服务器的配置和每个账号自己的设置，把推送分给长连接和 / 或阿里云 EMAS。
 *
 * 服务器的配置 app.push.provider：sse（默认）= 只走长连接，和以前一样；emas = 只走阿里云（老版本 App 只认长连接，别选它）；
 * both = 两条都留着。阿里云那一路还要 AccessKey 配全了才算数（[EmasPushService.configured]），不然一律退回长连接。
 *
 * 每个账号还能自己选：在 App 的设置里打开了内置长连接推送的（[Member.pushSse]）只走长连接，阿里云那一路对它关着。
 *
 * 其余的账号先走长连接，这个人正连着就送到了，不再去找阿里云：省掉等阿里云受理的那一下，也不会在阿里云那边
 * 存一条离线通知（老版本的 App 只会连长连接，它们永远停在这一步）。一条连接都没有——App 没开着，或者新版 App
 * 默认就不连长连接——才走阿里云
 */
@Service
@Primary
class PushRouter(
    private val realtime: RealtimePushService,
    emasProvider: ObjectProvider<EmasPushService>,
    props: PushProperties,
) : PushService {

    /** 阿里云那一路：配置选了它、AccessKey 也配全了才有 */
    private val aliyun: EmasPushService? = if (props.provider == "sse") null else emasProvider.ifAvailable?.takeIf { it.configured }

    /** 服务器开没开阿里云推送这一路。App 问「我是谁」时带回去：没开的话 App 直接用自己的长连接 */
    val emasEnabled: Boolean get() = aliyun != null

    /** 这次运行要走的几条路。启动时就定下来。阿里云没配全的时候不管配置怎么写都留着长连接，别一条路都不剩 */
    private val targets: List<PushService> = buildList {
        if (props.provider != "emas" || aliyun == null) add(realtime)
        aliyun?.let { add(it) }
    }

    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        // 打开了内置推送的账号：只走长连接，不碰阿里云
        if (member.pushSse) return realtime.sendToMember(member, title, content, clickData)
        return targets.any { it.sendToMember(member, title, content, clickData) }
    }

    // 「数据变了」的名单里，打开了内置推送的账号由阿里云那一路自己剔掉（EmasPushService.emasAccounts）；
    // 「我是谁变了」两边都发：开关内置推送时靠它通知这个账号在别的设备上的 App
    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) =
        targets.forEach { it.recordsChanged(tenantId, memberIds, includeAdmins) }

    override fun feedbackAdded(tenantId: Long, memberIds: Collection<Long>) =
        targets.forEach { it.feedbackAdded(tenantId, memberIds) }

    override fun memberChanged(tenantId: Long, memberId: Long) =
        targets.forEach { it.memberChanged(tenantId, memberId) }

    /** 同一个信号只走长连接（正连着的设备才用得着的时候用它，见 AuthService.setPushSse） */
    fun memberChangedOverRealtime(tenantId: Long, memberId: Long) = realtime.memberChanged(tenantId, memberId)

    /** 这个账号的长连接都关掉（TA 把内置推送关了，见 RealtimePushService.disconnect） */
    fun disconnectRealtime(memberId: Long) = realtime.disconnect(memberId)
}
