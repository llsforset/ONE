package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.LoginRequest
import com.lensen.one.server.dto.MemberInfo
import com.lensen.one.server.dto.PasswordBody
import com.lensen.one.server.dto.ProfileBody
import com.lensen.one.server.dto.ProfileView
import com.lensen.one.server.dto.PushSseBody
import com.lensen.one.server.dto.RefreshRequest
import com.lensen.one.server.dto.RegisterRequest
import com.lensen.one.server.dto.TokenResponse
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.security.clientIp
import com.lensen.one.server.service.AuthService
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/auth")
class AuthController(private val authService: AuthService) {

    @PostMapping("/register")
    fun register(@Valid @RequestBody req: RegisterRequest, request: HttpServletRequest): ApiResponse<TokenResponse> =
        ApiResponse.ok(authService.register(req, clientIp(request)))

    @PostMapping("/login")
    fun login(@Valid @RequestBody req: LoginRequest, request: HttpServletRequest): ApiResponse<TokenResponse> =
        ApiResponse.ok(authService.login(req, clientIp(request)))

    @PostMapping("/refresh")
    fun refresh(@Valid @RequestBody req: RefreshRequest, request: HttpServletRequest): ApiResponse<TokenResponse> =
        ApiResponse.ok(authService.refresh(req, clientIp(request)))

    @PostMapping("/logout")
    fun logout(@RequestBody(required = false) body: Map<String, String>?, request: HttpServletRequest): ApiResponse<Unit> {
        authService.logout(body?.get("refreshToken"), clientIp(request))
        return ApiResponse.ok()
    }

    @GetMapping("/me")
    fun me(): ApiResponse<MemberInfo> = ApiResponse.ok(authService.me(SecurityUtils.memberId()))

    /** 编辑个人资料（昵称） */
    @PutMapping("/profile")
    fun updateProfile(@Valid @RequestBody req: ProfileBody): ApiResponse<ProfileView> =
        ApiResponse.ok(authService.updateProfile(SecurityUtils.memberId(), req.displayName))

    /** 修改密码：校验原密码；成功后吊销全部刷新令牌（所有设备重新登录） */
    @PutMapping("/password")
    fun changePassword(@Valid @RequestBody req: PasswordBody): ApiResponse<Unit> {
        authService.changePassword(SecurityUtils.memberId(), req.oldPassword, req.newPassword)
        return ApiResponse.ok()
    }

    /** 「我 → 通知与推送」里开 / 关内置的长连接推送（备用）；返回改完后的「我是谁」 */
    @PutMapping("/push-sse")
    fun setPushSse(@RequestBody req: PushSseBody): ApiResponse<MemberInfo> =
        ApiResponse.ok(authService.setPushSse(SecurityUtils.memberId(), req.sse))
}
