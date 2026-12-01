package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.LoginRequest
import com.lensen.one.server.dto.MemberInfo
import com.lensen.one.server.dto.RefreshRequest
import com.lensen.one.server.dto.RegisterRequest
import com.lensen.one.server.dto.TokenResponse
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.service.AuthService
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/auth")
class AuthController(private val authService: AuthService) {

    @PostMapping("/register")
    fun register(@Valid @RequestBody req: RegisterRequest, request: HttpServletRequest): ApiResponse<TokenResponse> =
        ApiResponse.ok(authService.register(req, request.remoteAddr))

    @PostMapping("/login")
    fun login(@Valid @RequestBody req: LoginRequest, request: HttpServletRequest): ApiResponse<TokenResponse> =
        ApiResponse.ok(authService.login(req, request.remoteAddr))

    @PostMapping("/refresh")
    fun refresh(@Valid @RequestBody req: RefreshRequest): ApiResponse<TokenResponse> =
        ApiResponse.ok(authService.refresh(req))

    @PostMapping("/logout")
    fun logout(@RequestBody(required = false) body: Map<String, String>?): ApiResponse<Unit> {
        authService.logout(body?.get("refreshToken"))
        return ApiResponse.ok()
    }

    @GetMapping("/me")
    fun me(): ApiResponse<MemberInfo> = ApiResponse.ok(authService.me(SecurityUtils.memberId()))
}
