package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordUpdateRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.dto.SettlementBody
import com.lensen.one.server.dto.RejectRequest
import com.lensen.one.server.service.FileStorageService
import com.lensen.one.server.service.RecordService
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files

@RestController
@RequestMapping("/api/records")
class RecordController(
    private val recordService: RecordService,
    private val fileStorageService: FileStorageService,
) {

    /**
     * 查询账目：
     * - month=yyyy-MM → 日历月视图（已通过账单：管理员全租户、成员只有自己名下的 + 自己的待办）
     * - future=true   → 未来账单/待办列表（账单同样只有自己名下的，管理员除外）
     * - pending=true  → 待审核列表（仅管理员，按审核分配过滤）
     * - reviewed=true → 已审核列表（仅管理员，全部可见）
     * - mine=true     → 我的提交（含审批状态与驳回原因）
     */
    @GetMapping
    fun list(
        @RequestParam(required = false) month: String?,
        @RequestParam(required = false) future: Boolean?,
        @RequestParam(required = false) pending: Boolean?,
        @RequestParam(required = false) reviewed: Boolean?,
        @RequestParam(required = false) mine: Boolean?,
    ): ApiResponse<List<RecordView>> {
        val data = when {
            pending == true -> recordService.pendingList()
            reviewed == true -> recordService.reviewedList()
            mine == true -> recordService.mine()
            future == true -> recordService.futureList()
            !month.isNullOrBlank() -> recordService.monthView(month)
            else -> throw ApiException(ErrorCode.BAD_REQUEST, "需提供 month / future / pending / reviewed / mine 参数之一")
        }
        return ApiResponse.ok(data)
    }

    @GetMapping("/{id}")
    fun detail(@PathVariable id: Long): ApiResponse<RecordView> = ApiResponse.ok(recordService.detail(id))

    /** 账目材料（鉴权后按可见性访问，不支持无凭证直链） */
    @GetMapping("/{id}/image")
    fun image(@PathVariable id: Long, response: HttpServletResponse) {
        val record = recordService.readable(id)
        val path = record.imagePath ?: throw ApiException(ErrorCode.NOT_FOUND)
        val file = fileStorageService.open(path)
        response.contentType = fileStorageService.mimeOf(path)
        response.setHeader("Cache-Control", "private, max-age=3600")
        Files.copy(file, response.outputStream)
    }

    @PostMapping
    fun create(@Valid @RequestBody req: RecordRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.create(req))

    /** 管理员修改已审核账单（账目详情页）：渠道、金额、转账/还款时间、结算状态、材料 */
    @PutMapping("/{id}")
    fun update(@PathVariable id: Long, @Valid @RequestBody req: RecordUpdateRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.update(id, req))

    /** 审批通过（管理员）：补日期并可修正内容 */
    @PostMapping("/{id}/approve")
    fun approve(@PathVariable id: Long, @Valid @RequestBody req: ApproveRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.approve(id, req))

    /** 驳回（管理员）：填写原因 */
    @PostMapping("/{id}/reject")
    fun reject(@PathVariable id: Long, @Valid @RequestBody req: RejectRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.reject(id, req.reason))

    /** 结算状态切换（仅管理员，仅已审核账单）；新版 App 改走 PUT /{id}，这里保留给旧版 App */
    @PutMapping("/{id}/settlement")
    fun setSettlement(@PathVariable id: Long, @RequestBody req: SettlementBody): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.setSettlement(id, req.settled))

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long): ApiResponse<Unit> {
        recordService.delete(id)
        return ApiResponse.ok()
    }
}
