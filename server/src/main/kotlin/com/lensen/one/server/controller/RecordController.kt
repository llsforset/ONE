package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordUpdateRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.dto.RejectRequest
import com.lensen.one.server.entity.materials
import com.lensen.one.server.security.SecurityUtils
import com.lensen.one.server.service.FileStorageService
import com.lensen.one.server.service.RecordService
import jakarta.validation.Valid
import org.springframework.core.io.FileSystemResource
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/records")
class RecordController(
    private val recordService: RecordService,
    private val fileStorageService: FileStorageService,
) {

    /**
     * 查询账目：
     * - month=yyyy-MM → 日历月视图（已通过账单：管理员全租户、成员只有自己名下的 + 已通过的报销单）
     * - future=true   → 未来账单列表（成员只有自己名下的，管理员除外）
     * - pending=true  → 待审核列表（仅管理员，按审核分配过滤；账单、报销单都在）
     * - reviewed=true → 已审核列表（仅管理员，全部可见）
     * - mine=true     → 我的提交（含审批状态与驳回原因）
     * - all=true      → 全部已审核账单（不分月份；管理员全租户、成员只有自己名下的）：账目总览用
     * - expenses=true → 全部已通过的报销单（不分月份；管理员全租户、成员只有自己提交的）：报销总览用
     */
    @GetMapping
    fun list(
        @RequestParam(required = false) month: String?,
        @RequestParam(required = false) future: Boolean?,
        @RequestParam(required = false) pending: Boolean?,
        @RequestParam(required = false) reviewed: Boolean?,
        @RequestParam(required = false) mine: Boolean?,
        @RequestParam(required = false) all: Boolean?,
        @RequestParam(required = false) expenses: Boolean?,
    ): ApiResponse<List<RecordView>> {
        val data = when {
            pending == true -> recordService.pendingList()
            reviewed == true -> recordService.reviewedList()
            mine == true -> recordService.mine()
            future == true -> recordService.futureList()
            all == true -> recordService.allBills()
            expenses == true -> recordService.allExpenses()
            !month.isNullOrBlank() -> recordService.monthView(month)
            else -> throw ApiException(ErrorCode.BAD_REQUEST, "需提供 month / future / pending / reviewed / mine / all / expenses 参数之一")
        }
        return ApiResponse.ok(data)
    }

    @GetMapping("/{id}")
    fun detail(@PathVariable id: Long): ApiResponse<RecordView> = ApiResponse.ok(recordService.detail(id))

    /** 第一张材料 */
    @GetMapping("/{id}/image")
    fun image(@PathVariable id: Long): ResponseEntity<FileSystemResource> = serveImage(id, 0)

    /** 第 index 张材料（从 0 起） */
    @GetMapping("/{id}/image/{index}")
    fun imageAt(@PathVariable id: Long, @PathVariable index: Int): ResponseEntity<FileSystemResource> =
        serveImage(id, index)

    /** 账目材料（鉴权后按可见性及租户归属访问） */
    private fun serveImage(id: Long, index: Int): ResponseEntity<FileSystemResource> {
        val record = recordService.readable(id)
        val path = record.materials().getOrNull(index) ?: throw ApiException(ErrorCode.NOT_FOUND)
        val file = fileStorageService.openForRead(path, SecurityUtils.principal().tenantId)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(fileStorageService.mimeOf(path)))
            .header("Cache-Control", "private, max-age=3600")
            .header("X-Content-Type-Options", "nosniff")
            .body(FileSystemResource(file))
    }

    @PostMapping
    fun create(@Valid @RequestBody req: RecordRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.create(req))

    /** 管理员修改已审核账单/报销单 */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun update(@PathVariable id: Long, @Valid @RequestBody req: RecordUpdateRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.update(id, req))

    /** 审批通过（管理员）：补日期并可修正内容 */
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    fun approve(@PathVariable id: Long, @Valid @RequestBody req: ApproveRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.approve(id, req))

    /** 驳回（管理员）：填写原因 */
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    fun reject(@PathVariable id: Long, @Valid @RequestBody req: RejectRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.reject(id, req.reason))

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long): ApiResponse<Unit> {
        recordService.delete(id)
        return ApiResponse.ok()
    }
}
