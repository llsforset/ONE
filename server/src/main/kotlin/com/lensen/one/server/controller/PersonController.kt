package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.PersonSuggestion
import com.lensen.one.server.service.PersonService
import org.springframework.security.access.prepost.PreAuthorize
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
}
