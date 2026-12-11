package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.FeedbackBody
import com.lensen.one.server.dto.FeedbackSeenBody
import com.lensen.one.server.dto.FeedbackUnread
import com.lensen.one.server.dto.FeedbackView
import com.lensen.one.server.service.FeedbackService
import jakarta.validation.Valid
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** 使用反馈：提交、看记录、没看过的红点。谁能看到谁的见 FeedbackService.list */
@RestController
@RequestMapping("/api/feedback")
class FeedbackController(private val feedbackService: FeedbackService) {

    /** 反馈列表（最新的在前）：成员是自己提的，管理员是本团队全部人的 */
    @GetMapping
    fun list(): ApiResponse<List<FeedbackView>> = ApiResponse.ok(feedbackService.list())

    /** 还没看过的反馈有几条：给管理员「我」上的红点用（成员恒为 0） */
    @GetMapping("/unread")
    fun unread(): ApiResponse<FeedbackUnread> = ApiResponse.ok(FeedbackUnread(feedbackService.unreadCount()))

    /** 看过了：maxId = 这次在页面上看到过的最后一条的 id，比它新的才算没看过 */
    @PostMapping("/seen")
    @PreAuthorize("hasRole('ADMIN')")
    fun seen(@RequestBody req: FeedbackSeenBody): ApiResponse<Unit> {
        feedbackService.markSeen(req.maxId)
        return ApiResponse.ok()
    }

    @PostMapping
    fun submit(@Valid @RequestBody req: FeedbackBody): ApiResponse<FeedbackView> =
        ApiResponse.ok(feedbackService.submit(req.content))
}
