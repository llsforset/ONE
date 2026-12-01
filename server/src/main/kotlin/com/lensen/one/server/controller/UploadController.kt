package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.UploadView
import com.lensen.one.server.service.FileStorageService
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/uploads")
class UploadController(private val fileStorageService: FileStorageService) {

    /** 上传转账截图（jpg/png/webp，≤5MB），返回存储路径；提交账单时作为必填凭证 */
    @PostMapping
    fun upload(@RequestParam("file") file: MultipartFile): ApiResponse<UploadView> {
        val stored = fileStorageService.store(file)
        return ApiResponse.ok(UploadView(stored.path, stored.mime))
    }
}
