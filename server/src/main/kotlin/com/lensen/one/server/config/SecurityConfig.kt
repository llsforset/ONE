package com.lensen.one.server.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.security.JwtAuthFilter
import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig(
    private val jwtAuthFilter: JwtAuthFilter,
    private val objectMapper: ObjectMapper,
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder(10)

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            // 无状态 Token API：关闭 CSRF 与 CORS（App 直连，无浏览器跨域场景）
            .csrf { it.disable() }
            .cors { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .headers { h ->
                h.contentTypeOptions { }
                h.frameOptions { it.deny() }
            }
            .authorizeHttpRequests {
                // SSE 长连接超时/断连后容器触发 ASYNC/ERROR 内部派发时已无新请求上下文；外部请求恒为 REQUEST，不受影响
                it.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                    .requestMatchers(
                        "/api/auth/register",
                        "/api/auth/login",
                        "/api/auth/refresh",
                        "/api/auth/logout",
                        "/actuator/health",
                        "/api/app/**",
                    ).permitAll()
                    .anyRequest().authenticated()
            }
            .exceptionHandling {
                it.authenticationEntryPoint { _, resp, _ -> writeJson(resp, ErrorCode.UNAUTHORIZED) }
                it.accessDeniedHandler { _, resp, _ -> writeJson(resp, ErrorCode.FORBIDDEN) }
            }
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter::class.java)
        return http.build()
    }

    private fun writeJson(resp: HttpServletResponse, code: ErrorCode) {
        if (resp.isCommitted) return
        resp.status = code.status.value()
        resp.contentType = MediaType.APPLICATION_JSON_VALUE
        resp.characterEncoding = "UTF-8"
        resp.writer.write(objectMapper.writeValueAsString(ApiResponse<Unit>(code.code, code.message, null)))
    }
}
