package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.UploadView
import com.lensen.one.server.security.LoginRateLimiter
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.service.FileStorageService
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/uploads")
class UploadController(
    private val fileStorageService: FileStorageService,
    private val loginRateLimiter: LoginRateLimiter,
) {

    /** 上传图片或语音（jpg/png/webp/m4a，≤5MB），按账号限流并按租户目录隔离存储 */
    @PostMapping
    fun upload(@RequestParam("file") file: MultipartFile): ApiResponse<UploadView> {
        val principal = SecurityUtils.principal()
        loginRateLimiter.checkUploadAllowed(principal.memberId)
        val stored = fileStorageService.store(file, principal.tenantId)
        return ApiResponse.ok(UploadView(stored.path, stored.mime))
    }
}
