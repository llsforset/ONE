package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.AssignBody
import com.lensen.one.server.dto.CreateUserBody
import com.lensen.one.server.dto.MemberBrief
import com.lensen.one.server.dto.RetentionRequest
import com.lensen.one.server.dto.RetentionView
import com.lensen.one.server.dto.ReviewAssignmentView
import com.lensen.one.server.dto.RoleBody
import com.lensen.one.server.dto.SimpleViewBody
import com.lensen.one.server.service.MemberService
import com.lensen.one.server.service.RetentionService
import com.lensen.one.server.service.ReviewAssignmentService
import jakarta.validation.Valid
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/members")
class MemberController(private val memberService: MemberService) {

    /** 租户成员列表（仅管理员） */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun list(): ApiResponse<List<MemberBrief>> = ApiResponse.ok(memberService.listMembers())

    /** 直接新增用户（可指定角色，含管理员） */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun create(@Valid @RequestBody req: CreateUserBody): ApiResponse<MemberBrief> =
        ApiResponse.ok(memberService.createUser(req))

    /** 调整角色（提升成员为管理员 / 降级；保留最后一名管理员） */
    @PutMapping("/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    fun changeRole(@PathVariable id: Long, @Valid @RequestBody req: RoleBody): ApiResponse<MemberBrief> =
        ApiResponse.ok(memberService.changeRole(id, req.role))

    /** 开 / 关简洁视图（按人指定）：开了只用聊天、待办和设置，账目 / 审核的接口对 TA 一律拒绝 */
    @PutMapping("/{id}/simple-view")
    @PreAuthorize("hasRole('ADMIN')")
    fun setSimpleView(@PathVariable id: Long, @RequestBody req: SimpleViewBody): ApiResponse<MemberBrief> =
        ApiResponse.ok(memberService.setSimpleView(id, req.simpleView))
}

@RestController
@RequestMapping("/api/review-assignments")
class ReviewAssignmentController(private val reviewAssignmentService: ReviewAssignmentService) {

    /** 审核分配列表（成员 → 审核管理员，未指派 adminId=null） */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun list(): ApiResponse<List<ReviewAssignmentView>> = ApiResponse.ok(reviewAssignmentService.list())

    /** 指派/变更/取消（adminId=null 取消）；只影响新提交的账单 */
    @PutMapping("/{memberId}")
    @PreAuthorize("hasRole('ADMIN')")
    fun assign(@PathVariable memberId: Long, @RequestBody req: AssignBody): ApiResponse<Unit> {
        reviewAssignmentService.assign(memberId, req.adminId)
        return ApiResponse.ok()
    }
}

@RestController
@RequestMapping("/api/retention")
class RetentionController(private val retentionService: RetentionService) {

    @GetMapping
    fun get(): ApiResponse<RetentionView> = ApiResponse.ok(retentionService.get())

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun update(@Valid @RequestBody req: RetentionRequest): ApiResponse<RetentionView> =
        ApiResponse.ok(retentionService.update(req.months))
}
