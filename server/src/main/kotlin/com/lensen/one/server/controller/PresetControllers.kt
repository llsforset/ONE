package com.lensen.one.server.controller

import com.lensen.one.server.common.ApiResponse
import com.lensen.one.server.dto.PersonCreateRequest
import com.lensen.one.server.dto.PresetRequest
import com.lensen.one.server.dto.PresetView
import com.lensen.one.server.service.PresetService
import jakarta.validation.Valid
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/persons")
class PersonController(private val presetService: PresetService) {

    /** 人物下拉数据源：普通成员仅能看到「全租户共享」+「分配给自己」的人物 */
    @GetMapping
    fun list(): ApiResponse<List<PresetView>> = ApiResponse.ok(presetService.listPersons())

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun create(@Valid @RequestBody req: PersonCreateRequest): ApiResponse<PresetView> =
        ApiResponse.ok(presetService.createPerson(req))

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun delete(@PathVariable id: Long): ApiResponse<Unit> {
        presetService.deletePerson(id)
        return ApiResponse.ok()
    }
}

@RestController
@RequestMapping("/api/channels")
class ChannelController(private val presetService: PresetService) {

    @GetMapping
    fun list(): ApiResponse<List<PresetView>> = ApiResponse.ok(presetService.listChannels())

    @PostMapping
    fun create(@Valid @RequestBody req: PresetRequest): ApiResponse<PresetView> =
        ApiResponse.ok(presetService.createChannel(req.name))

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun delete(@PathVariable id: Long): ApiResponse<Unit> {
        presetService.deleteChannel(id)
        return ApiResponse.ok()
    }
}
