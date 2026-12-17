package com.lensen.one.server.config

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor
import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.security.TenantContext
import net.sf.jsqlparser.expression.Expression
import net.sf.jsqlparser.expression.LongValue
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * MyBatis-Plus 拦截器配置。
 *
 * 租户插件：对所有带 tenant_id 的表自动注入 WHERE tenant_id = ?（含 SELECT/UPDATE/DELETE/INSERT），
 * 从机制上杜绝「改个 ID 就能看别人数据」的水平越权。
 *
 * 不启用租户条件的表：tenant / member（登录按全局用户名查询）/ refresh_token / feedback_seen（按管理员账号记，没有 tenant_id 列）。
 *
 * 定时任务线程没有租户上下文，视为「系统模式」，同样跳过租户条件
 * （业务代码只在认证后的请求线程里访问租户表，上下文由 JwtAuthFilter 强制写入）。
 */
@Configuration
class MybatisPlusConfig {

    @Bean
    fun mybatisPlusInterceptor(): MybatisPlusInterceptor {
        val interceptor = MybatisPlusInterceptor()
        interceptor.addInnerInterceptor(TenantLineInnerInterceptor(object : TenantLineHandler {
            override fun getTenantId(): Expression {
                val tenantId = TenantContext.getOrNull()
                    ?: throw ApiException(ErrorCode.UNAUTHORIZED)
                return LongValue(tenantId)
            }

            override fun getTenantIdColumn(): String = "tenant_id"

            override fun ignoreTable(tableName: String): Boolean {
                val clean = tableName.trim('`').lowercase()
                if (clean in IGNORED_TABLES) return true
                return TenantContext.isSystemMode()
            }
        }))
        return interceptor
    }

    companion object {
        private val IGNORED_TABLES = setOf("tenant", "member", "refresh_token", "feedback_seen")
    }
}
