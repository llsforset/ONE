package com.lensen.one.server.controller

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.MemberBrief
import com.lensen.one.server.dto.RetentionRequest
import com.lensen.one.server.dto.RetentionView
import com.lensen.one.server.entity.Member
import com.lensen.one.server.mapper.MemberMapper
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.service.RetentionService
import jakarta.validation.Valid
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/members")
class MemberController(private val memberMapper: MemberMapper) {

    /** 租户成员列表（仅管理员）。member 表不做租户插件过滤，这里显式按租户过滤 */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun list(): ApiResponse<List<MemberBrief>> {
        val tenantId = SecurityUtils.principal().tenantId
        val members = memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).orderByAsc("id")
        )
        return ApiResponse.ok(
            members.map { MemberBrief(it.id!!, it.username, it.displayName, it.role.name) }
        )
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
