package com.lensen.one.server.security

import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.config.SecurityConfig
import com.lensen.one.server.mapper.MemberMapper
import jakarta.servlet.DispatcherType
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.web.servlet.config.annotation.EnableWebMvc

@SpringJUnitWebConfig(SecurityConfigDispatchTest.TestConfig::class)
class SecurityConfigDispatchTest {

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfig::class)
    class TestConfig {
        @Bean fun objectMapper(): ObjectMapper = ObjectMapper()
        @Bean fun jwtService(): JwtService = mock(JwtService::class.java)
        @Bean fun memberMapper(): MemberMapper = mock(MemberMapper::class.java)
        @Bean fun jwtAuthFilter(jwtService: JwtService, memberMapper: MemberMapper): JwtAuthFilter =
            JwtAuthFilter(jwtService, memberMapper)
    }

    @Autowired
    private lateinit var springSecurityFilterChain: Filter

    private fun runChain(path: String, dispatcherType: DispatcherType, committed: Boolean = false): Pair<Int, Boolean> {
        val req = MockHttpServletRequest("GET", path).apply {
            this.servletPath = path
            this.dispatcherType = dispatcherType
        }
        val resp = MockHttpServletResponse()
        if (committed) {
            resp.writer.write(":connected\n\n")
            resp.flushBuffer()
            assertTrue(resp.isCommitted)
        }
        var reachedEnd = false
        val chain = FilterChain { _, _ -> reachedEnd = true }
        springSecurityFilterChain.doFilter(req, resp, chain)
        return resp.status to reachedEnd
    }

    @Test
    fun `未认证外部 REQUEST 访问受保护接口与 error 仍被拒绝`() {
        val (streamStatus, streamReached) = runChain("/api/push/stream", DispatcherType.REQUEST)
        assertEquals(401, streamStatus)
        assertEquals(false, streamReached)

        val (errStatus, errReached) = runChain("/error", DispatcherType.REQUEST)
        assertEquals(401, errStatus)
        assertEquals(false, errReached)
    }

    @Test
    fun `容器内部 ASYNC 与 ERROR 派发在响应已提交时放行且不抛异常`() {
        val (_, asyncReached) = runChain("/api/push/stream", DispatcherType.ASYNC, committed = true)
        assertTrue(asyncReached)

        val (_, errorReached) = runChain("/error", DispatcherType.ERROR, committed = true)
        assertTrue(errorReached)
    }

    @Test
    fun `公开端点仍允许外部 REQUEST 访问`() {
        val (_, healthReached) = runChain("/actuator/health", DispatcherType.REQUEST)
        assertTrue(healthReached)
    }
}
