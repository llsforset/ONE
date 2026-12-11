package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiException
import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.common.ErrorCode
import com.lensen.one.server.dto.ApproveRequest
import com.lensen.one.server.dto.DoneBody
import com.lensen.one.server.dto.OutstandingView
import com.lensen.one.server.dto.RecordRequest
import com.lensen.one.server.dto.RecordUpdateRequest
import com.lensen.one.server.dto.RecordView
import com.lensen.one.server.dto.SettlementBody
import com.lensen.one.server.dto.RejectRequest
import com.lensen.one.server.dto.TodoUpdateRequest
import com.lensen.one.server.service.FileStorageService
import com.lensen.one.server.service.RecordService
import com.lensen.one.server.entity.materials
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
     * - month=yyyy-MM → 日历月视图（已通过账单：管理员全租户、成员只有自己名下的 + 已通过的报销单 + 自己的待办）
     * - future=true   → 未来账单/待办列表（账单同样只有自己名下的，管理员除外）
     * - pending=true  → 待审核列表（仅管理员，按审核分配过滤；账单、报销单都在，显不显示哪种由 App 按当前视图定）
     * - reviewed=true → 已审核列表（仅管理员，全部可见）
     * - mine=true     → 我的提交（含审批状态与驳回原因）
     * - all=true      → 全部已审核账单（不分月份；管理员全租户、成员只有自己名下的）：账目总览从这一份算各种统计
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
            else -> throw ApiException(ErrorCode.BAD_REQUEST, "需提供 month / future / pending / reviewed / mine 参数之一")
        }
        return ApiResponse.ok(data)
    }

    /** 每个人当前还没还的账（已审核 + 未还款，不分月份）：账目总览顶部的「当前未还」 */
    @GetMapping("/outstanding")
    fun outstanding(): ApiResponse<List<OutstandingView>> = ApiResponse.ok(recordService.outstanding())

    /** 当前还没还的账单明细（点「当前未还」里的某个人之后看是哪几笔） */
    @GetMapping("/unpaid")
    fun unpaid(): ApiResponse<List<RecordView>> = ApiResponse.ok(recordService.unpaidBills())

    @GetMapping("/{id}")
    fun detail(@PathVariable id: Long): ApiResponse<RecordView> = ApiResponse.ok(recordService.detail(id))

    /** 第一张材料（不带序号：旧版 App 用的是这个地址） */
    @GetMapping("/{id}/image")
    fun image(@PathVariable id: Long, response: HttpServletResponse) = serveImage(id, 0, response)

    /** 第 index 张材料（从 0 起）：一笔账可以有多张，新版 App 按序号一张一张取 */
    @GetMapping("/{id}/image/{index}")
    fun imageAt(@PathVariable id: Long, @PathVariable index: Int, response: HttpServletResponse) =
        serveImage(id, index, response)

    /** 账目材料（鉴权后按可见性访问，不支持无凭证直链） */
    private fun serveImage(id: Long, index: Int, response: HttpServletResponse) {
        val record = recordService.readable(id)
        val path = record.materials().getOrNull(index) ?: throw ApiException(ErrorCode.NOT_FOUND)
        val file = fileStorageService.open(path)
        response.contentType = fileStorageService.mimeOf(path)
        response.setHeader("Cache-Control", "private, max-age=3600")
        Files.copy(file, response.outputStream)
    }

    @PostMapping
    fun create(@Valid @RequestBody req: RecordRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.create(req))

    /** 管理员修改已审核账单（账目详情页）：渠道、金额、转账/还款时间、结算状态、还款状态、材料 */
    @PutMapping("/{id}")
    fun update(@PathVariable id: Long, @Valid @RequestBody req: RecordUpdateRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.update(id, req))

    /** 修改待办（仅创建者）：名称、描述、时间、提醒、备注、重复规则，不传的保持不变 */
    @PutMapping("/{id}/todo")
    fun updateTodo(@PathVariable id: Long, @Valid @RequestBody req: TodoUpdateRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.updateTodo(id, req))

    /** 待办某一次完成 / 取消完成（按起始日期记，重复待办勾掉一次不影响其他次） */
    @PutMapping("/{id}/done")
    fun setDone(@PathVariable id: Long, @Valid @RequestBody req: DoneBody): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.setDone(id, req.date, req.done))

    /** 审批通过（管理员）：补日期并可修正内容 */
    @PostMapping("/{id}/approve")
    fun approve(@PathVariable id: Long, @Valid @RequestBody req: ApproveRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.approve(id, req))

    /** 驳回（管理员）：填写原因 */
    @PostMapping("/{id}/reject")
    fun reject(@PathVariable id: Long, @Valid @RequestBody req: RejectRequest): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.reject(id, req.reason))

    /** 结算状态切换（仅管理员，仅已审核账单）；新版 App 改走 PUT /{id}，这里保留给旧版 App（结算和还款一起改） */
    @PutMapping("/{id}/settlement")
    fun setSettlement(@PathVariable id: Long, @RequestBody req: SettlementBody): ApiResponse<RecordView> =
        ApiResponse.ok(recordService.setSettlement(id, req.settled))

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long): ApiResponse<Unit> {
        recordService.delete(id)
        return ApiResponse.ok()
    }
}
