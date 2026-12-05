package com.lensen.one.server.push

import com.lensen.one.server.entity.Member
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 给某个人发系统通知。实现在 [RealtimePushService]：顺着 App 的长连接推下去，不依赖第三方推送。
 *
 * 返回「是否已经送到」。这个人一条连接都没有（App 没开着）时返回 false：
 * 聊天、审核提醒的调用方不看返回值；定时任务里的提醒会因此留到下一轮再试，等他下次连上时补发。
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
