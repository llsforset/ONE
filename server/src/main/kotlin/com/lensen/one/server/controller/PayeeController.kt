package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.PayeeView
import com.lensen.one.server.service.PayeeService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/payees")
class PayeeController(private val payeeService: PayeeService) {

    /** 收款方名单（最近用过的在前）：记一笔时预选用 */
    @GetMapping
    fun list(): ApiResponse<List<PayeeView>> = ApiResponse.ok(payeeService.list())

    /** 从名单里删掉一个（管理员）：账单上记着的收款方不变 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun remove(@PathVariable id: Long): ApiResponse<Unit> {
        payeeService.remove(id)
        return ApiResponse.ok()
    }
}
