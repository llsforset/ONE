package com.lensen.one.server.push

import com.lensen.one.server.config.JPushProperties
import com.lensen.one.server.entity.Member
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

interface PushService {
    /** 向成员推送一条通知；返回是否成功 */
    fun sendToMember(member: Member, title: String, content: String): Boolean
}

/**
 * 阶段1桩实现：未配置极光 appkey 时只打日志（本地开发可见提醒链路）。
 * 阶段3在此类内接入极光 JPush REST API（密钥已从环境变量注入）。
 */
@Component
class LogPushService(private val props: JPushProperties) : PushService {

    private val log = LoggerFactory.getLogger(LogPushService::class.java)

    override fun sendToMember(member: Member, title: String, content: String): Boolean {
        if (props.appkey.isBlank()) {
            log.info("[推送桩] -> {} | {} | {}", member.username, title, content)
            return true
        }
        log.warn("JPush 尚未接入，忽略推送 -> {} | {} | {}", member.username, title, content)
        return false
    }
}
