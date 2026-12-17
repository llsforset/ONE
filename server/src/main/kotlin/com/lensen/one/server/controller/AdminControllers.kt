package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.AssignBody
import com.lensen.one.server.dto.ChatIdBody
import com.lensen.one.server.dto.CreateUserBody
import com.lensen.one.server.dto.MemberBrief
import com.lensen.one.server.dto.ProtectedIdView
import com.lensen.one.server.dto.RetentionRequest
import com.lensen.one.server.dto.RetentionView
import com.lensen.one.server.dto.ReviewAssignmentView
import com.lensen.one.server.dto.RealNameBody
import com.lensen.one.server.dto.RoleBody
import com.lensen.one.server.dto.SimpleViewBody
import com.lensen.one.server.service.MemberService
import com.lensen.one.server.service.RetentionService
import com.lensen.one.server.service.ReviewAssignmentService
import jakarta.validation.Valid
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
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

    /**
     * 给成员开 / 关账目视图（接口字段沿用 simpleView：true = 报销视图，false = 账目视图已打开）。
     * 只能对成员用：管理员两种视图都有。改完对方的 App 马上按新视图换过去（长连接推 me=true 的信号），不用重新登录
     */
    @PutMapping("/{id}/simple-view")
    @PreAuthorize("hasRole('ADMIN')")
    fun setSimpleView(@PathVariable id: Long, @RequestBody req: SimpleViewBody): ApiResponse<MemberBrief> =
        ApiResponse.ok(memberService.setSimpleView(id, req.simpleView))

    /** 备注名称。空串是清掉。只有管理员能调，普通成员的接口里不会出现这个字段 */
    @PutMapping("/{id}/real-name")
    @PreAuthorize("hasRole('ADMIN')")
    fun setRealName(@PathVariable id: Long, @Valid @RequestBody req: RealNameBody): ApiResponse<MemberBrief> =
        ApiResponse.ok(memberService.setRealName(id, req.realName))

    /**
     * 删除账号。调用前客户端必须先通过本机指纹；没开指纹的管理员界面上不给点。
     * 服务端再确认是本团队的管理员，并且不是自己、也不是最后一个管理员。
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun delete(@PathVariable id: Long): ApiResponse<Unit> {
        memberService.deleteMember(id)
        return ApiResponse.ok()
    }

    // ---------- 用户 ID 保护名单：名单里的用户只能被名单里的用户主动发起会话 ----------

    @GetMapping("/id-protection")
    @PreAuthorize("hasRole('ADMIN')")
    fun protectedIds(): ApiResponse<List<ProtectedIdView>> = ApiResponse.ok(memberService.listProtectedIds())

    /** 加进名单，按用户 ID */
    @PostMapping("/id-protection")
    @PreAuthorize("hasRole('ADMIN')")
    fun protectId(@Valid @RequestBody req: ChatIdBody): ApiResponse<ProtectedIdView> =
        ApiResponse.ok(memberService.protectId(req.chatId))

    /** 从名单里拿掉 */
    @DeleteMapping("/id-protection/{chatId}")
    @PreAuthorize("hasRole('ADMIN')")
    fun unprotectId(@PathVariable chatId: String): ApiResponse<Unit> {
        memberService.unprotectId(chatId)
        return ApiResponse.ok()
    }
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
    @PreAuthorize("hasRole('ADMIN')")
    fun get(): ApiResponse<RetentionView> = ApiResponse.ok(retentionService.get())

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun update(@Valid @RequestBody req: RetentionRequest): ApiResponse<RetentionView> =
        ApiResponse.ok(retentionService.update(req.months))
}
