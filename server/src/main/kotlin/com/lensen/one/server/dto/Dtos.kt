package com.lensen.one.server.dto

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.Future
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.LocalDateTime

// ---------- 认证 ----------

data class RegisterRequest(
    @field:NotBlank
    @field:Size(min = 3, max = 32)
    @field:Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "用户名仅限字母、数字、下划线")
    val username: String,
    @field:NotBlank
    @field:Size(min = 8, max = 64, message = "密码长度需为 8-64 位")
    val password: String,
    @field:NotBlank
    @field:Size(max = 64)
    val displayName: String,
    /** CREATE=新建租户（成为管理员）；JOIN=凭加入码加入现有租户 */
    val mode: String = "CREATE",
    val joinCode: String? = null,
    val tenantName: String? = null,
)

data class LoginRequest(
    @field:NotBlank val username: String,
    @field:NotBlank val password: String,
)

data class RefreshRequest(
    @field:NotBlank val refreshToken: String,
)

data class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val member: MemberInfo,
)

data class MemberInfo(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    val tenantId: Long,
    val tenantName: String,
    /** 只有管理员可见（用于邀请新成员） */
    val joinCode: String?,
)

// ---------- 预设 ----------

data class PresetRequest(
    @field:NotBlank
    @field:Size(max = 64)
    val name: String,
)

data class PersonCreateRequest(
    @field:NotBlank
    @field:Size(max = 64)
    val name: String,
    /** true=全租户可见；false=仅 memberIds 里分配的成员可见（防联系人名单泄漏） */
    val visibleAll: Boolean = true,
    val memberIds: List<Long> = emptyList(),
)

data class PresetView(val id: Long, val name: String)

// ---------- 上传 ----------

data class UploadView(val path: String, val mime: String)

// ---------- 账目 ----------

data class RecordRequest(
    /** BILL=转账账单（成员提交需审批+截图必填；管理员直接生效） TODO=待办（永久保存） */
    val type: String = "BILL",
    @field:NotNull val personId: Long,
    @field:NotNull val channelId: Long,
    /** IN=收 OUT=支 */
    val direction: String = "OUT",
    @field:NotNull
    @field:Digits(integer = 10, fraction = 2, message = "金额最多 10 位整数、2 位小数")
    @field:DecimalMin(value = "0.01", message = "金额必须大于 0")
    @field:DecimalMax(value = "99999999.99", message = "金额超出范围")
    val amount: BigDecimal,
    /** 发生/计划时间：成员提交账单时留空（审批时管理员补）；管理员记账与 TODO 必填 */
    val occurAt: LocalDateTime? = null,
    /** 未来账的提醒时间；不填则默认为发生时间 */
    @field:Future(message = "提醒时间必须是未来时间")
    val remindAt: LocalDateTime? = null,
    /** 转账截图（成员提交账单必填） */
    val imagePath: String? = null,
    @field:Size(max = 255) val remark: String? = null,
)

data class ApproveRequest(
    /** 审批时由管理员敲定发生日期 */
    @field:NotNull val occurAt: LocalDateTime,
    val personId: Long? = null,
    val channelId: Long? = null,
    @field:Digits(integer = 10, fraction = 2, message = "金额最多 10 位整数、2 位小数")
    @field:DecimalMin(value = "0.01", message = "金额必须大于 0")
    val amount: BigDecimal? = null,
    @field:Future(message = "提醒时间必须是未来时间")
    val remindAt: LocalDateTime? = null,
    @field:Size(max = 255) val remark: String? = null,
)

data class RejectRequest(
    @field:NotBlank
    @field:Size(max = 255)
    val reason: String,
)

data class RecordView(
    val id: Long,
    val type: String,
    val status: String?,
    val personId: Long,
    val personName: String,
    val channelId: Long,
    val channelName: String,
    val direction: String,
    val amount: BigDecimal,
    val occurAt: LocalDateTime?,
    val remindAt: LocalDateTime?,
    val isFuture: Boolean,
    val remark: String?,
    val rejectReason: String?,
    val imagePath: String?,
    val submittedByMemberId: Long,
    val submittedByName: String,
    val approvedByName: String?,
    val createdAt: LocalDateTime,
)

data class MemberBrief(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
)

// ---------- 保留期 ----------

data class RetentionRequest(
    @field:NotNull val months: Int,
)

data class RetentionView(val months: Int)
