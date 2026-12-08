package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.PersonSuggestion
import com.lensen.one.server.service.PersonService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/persons")
class PersonController(private val personService: PersonService) {

    /** 关联人预选名单（管理员）：记一笔、改账单时选关联人用，最近记过账的在前 */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun list(): ApiResponse<List<PersonSuggestion>> = ApiResponse.ok(personService.suggestions())

    /** 从预选里删掉一个手写的姓名（管理员）；账单上的关联人不变 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun remove(@PathVariable id: Long): ApiResponse<Unit> {
        personService.remove(id)
        return ApiResponse.ok()
    }
}
