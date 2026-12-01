package com.lensen.one.server.security

/**
 * 租户上下文（请求级 ThreadLocal）。
 * 由 JwtAuthFilter 在认证成功后写入，MyBatis-Plus 租户插件读取并自动注入 SQL 条件。
 * 定时任务线程无上下文 = 系统模式（见 MybatisPlusConfig 的说明）。
 */
object TenantContext {
    private val holder = ThreadLocal<Long>()

    fun set(tenantId: Long) = holder.set(tenantId)

    fun getOrNull(): Long? = holder.get()

    fun get(): Long = getOrNull() ?: throw IllegalStateException("当前线程缺少租户上下文")

    fun clear() = holder.remove()
}
