package com.lensen.one.server.push

import com.lensen.one.server.entity.Member
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 给某个人发系统通知。两个实现：[RealtimePushService]（顺着 App 的长连接推）和 [EmasPushService]（经阿里云推）；
 * 业务代码拿到的是 [PushRouter]，它按服务器的配置和每个账号自己的设置把调用分给其中一个或者两个。
 */
interface PushService {
    /** 同步发送并返回是否已送达/受理（定时提醒任务用它决定是否置位） */
    fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String> = emptyMap()): Boolean

    /** 异步发送，不阻塞调用方业务线程（聊天消息、审核提醒等不关心送达返回值的场景用它） */
    fun sendToMemberAsync(member: Member, title: String, content: String, clickData: Map<String, String> = emptyMap()) {
        sendToMember(member, title, content, clickData)
    }

    /** 账单 / 报销单有变动（实时同步）：让相关的人的 App 马上重新拉数据，不弹系统通知 */
    fun recordsChanged(tenantId: Long, memberIds: Collection<Long> = emptyList(), includeAdmins: Boolean = true)

    /** 有人提了使用反馈：让这个租户在线的管理员的 App 马上重新数「没看过的反馈」 */
    fun feedbackAdded(tenantId: Long, memberIds: Collection<Long> = emptyList())

    /** 这个账号的「我是谁」变了：让 TA 的 App 马上重新取一次 /api/auth/me */
    fun memberChanged(tenantId: Long, memberId: Long)
}

/**
 * 发通知或删文件时用：在事务里调用就等事务提交之后再执行，不在事务里立刻执行。
 */
fun pushAfterCommit(action: () -> Unit) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() = action()
        })
    } else {
        action()
    }
}
