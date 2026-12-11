package com.lensen.one.server.push

import com.lensen.one.server.entity.Member
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 给某个人发系统通知。两个实现：[RealtimePushService]（顺着 App 的长连接推）和 [EmasPushService]（经阿里云推）；
 * 业务代码拿到的是 [PushRouter]，它按服务器的配置和每个账号自己的设置（打开了内置长连接推送的只走长连接）把调用分给其中一个或者两个。
 *
 * 返回「是否已经送到 / 受理」。长连接那边：这个人一条连接都没有（App 没开着）时返回 false；
 * 阿里云那边：这个账号一台设备都没绑时返回 false。
 * 聊天、审核提醒的调用方不看返回值；定时任务里的提醒会因此留到下一轮再试，等能送到了为止。
 *
 * @param clickData 点通知时要带进 App 的数据，聊天用它带 conversationId，点开通知直接进到那个会话
 */
interface PushService {
    fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String> = emptyMap()): Boolean

    /**
     * 账单 / 待办有变动（实时同步）：让相关的人的 App 马上重新拉数据，不弹系统通知。
     * 发给这个租户在线的管理员（includeAdmins 时）和 memberIds 里的账号；待办只有创建者自己看得到，不惊动别人。
     */
    fun recordsChanged(tenantId: Long, memberIds: Collection<Long> = emptyList(), includeAdmins: Boolean = true)

    /**
     * 有人提了使用反馈：让这个租户在线的管理员的 App 马上重新数「没看过的反馈」（「我」上的红点）。
     * 线上发的就是 [recordsChanged] 那个「数据变了」的信号——旧版 App 也认得它（只是重新拉一下数据）；
     * 换一种新信号的话，旧版 App 会把它当成一条空的通知弹出来
     */
    fun feedbackAdded(tenantId: Long, memberIds: Collection<Long> = emptyList())

    /**
     * 这个账号的「我是谁」变了（管理员给 TA 打开 / 关掉了账目视图）：让 TA 的 App 马上重新取一次 /api/auth/me，
     * 界面按新的视图换过去，不用重新登录。服务端每次请求都现查，账单相关的接口当场就放开 / 拒绝，不用等这个信号
     */
    fun memberChanged(tenantId: Long, memberId: Long)
}

/**
 * 发通知时用：在事务里调用就等事务提交之后再发，不在事务里立刻发。
 * 对方 App 收到通知会马上来拉新消息 / 新账单，提交之前发的话他拉不到，这一次即时刷新就白做了。
 */
fun pushAfterCommit(send: () -> Unit) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() = send()
        })
    } else {
        send()
    }
}
