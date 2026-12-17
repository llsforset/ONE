package com.lensen.one.server.security

/**
 * 租户上下文（请求级 ThreadLocal）。
 * 由 JwtAuthFilter 在认证成功后写入，MyBatis-Plus 租户插件读取并自动注入 SQL 条件。
 * 跨租户系统操作必须显式通过 [runAsSystem] 进入（默认 fail-closed，缺上下文绝不静默跳过租户隔离）。
 */
object TenantContext {
    private val holder = ThreadLocal<Long>()
    private val systemHolder = ThreadLocal.withInitial { false }

    fun set(tenantId: Long) = holder.set(tenantId)

    fun getOrNull(): Long? = holder.get()

    fun get(): Long = getOrNull() ?: throw IllegalStateException("当前线程缺少租户上下文")

    fun isSystemMode(): Boolean = systemHolder.get() == true

    fun <T> runAsSystem(block: () -> T): T {
        val prevSystem = systemHolder.get()
        val prevTenant = holder.get()
        systemHolder.set(true)
        holder.remove()
        return try {
            block()
        } finally {
            if (prevSystem == true) systemHolder.set(true) else systemHolder.remove()
            if (prevTenant != null) holder.set(prevTenant) else holder.remove()
        }
    }

    fun <T> runAsTenant(tenantId: Long, block: () -> T): T {
        val prevSystem = systemHolder.get()
        val prevTenant = holder.get()
        systemHolder.set(false)
        holder.set(tenantId)
        return try {
            block()
        } finally {
            if (prevSystem == true) systemHolder.set(true) else systemHolder.remove()
            if (prevTenant != null) holder.set(prevTenant) else holder.remove()
        }
    }

    fun clear() {
        holder.remove()
        systemHolder.remove()
    }
}
