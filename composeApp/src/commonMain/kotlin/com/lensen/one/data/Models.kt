package com.lensen.one.data

import kotlinx.serialization.Serializable

/** 服务端统一响应包裹 */
@Serializable
data class ApiEnvelope<T>(val code: Int, val message: String, val data: T? = null)

@Serializable
data class TokenResponse(val accessToken: String, val refreshToken: String, val member: MemberInfo)

@Serializable
data class MemberInfo(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    val tenantId: Long,
    val tenantName: String,
    val joinCode: String? = null,
)

@Serializable
data class PresetView(val id: Long, val name: String)

@Serializable
data class MemberBrief(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
)

@Serializable
data class UploadView(val path: String, val mime: String)

/** 日期字段一律使用服务端格式字符串：yyyy-MM-dd HH:mm:ss */
@Serializable
data class RecordView(
    val id: Long,
    val type: String,
    val status: String? = null,
    val personId: Long,
    val personName: String,
    val channelId: Long,
    val channelName: String,
    val direction: String,
    val amount: Double,
    val occurAt: String? = null,
    val remindAt: String? = null,
    val isFuture: Boolean = false,
    val remark: String? = null,
    val rejectReason: String? = null,
    val imagePath: String? = null,
    val submittedByMemberId: Long,
    val submittedByName: String,
    val approvedByName: String? = null,
    val createdAt: String? = null,
)

/** 业务异常：code 对应服务端错误码 */
class ApiException(val code: Int, override val message: String) : Exception(message)

/** 登录已过期（刷新失败），需回登录页 */
class SessionExpiredException : Exception("登录已过期")

// ---------- 请求体 DTO ----------

@Serializable
data class LoginBody(val username: String, val password: String)

@Serializable
data class RegisterBody(
    val username: String,
    val password: String,
    val displayName: String,
    val mode: String,
    val joinCode: String? = null,
    val tenantName: String? = null,
)

@Serializable
data class RefreshBody(val refreshToken: String)

@Serializable
data class PersonBody(val name: String, val visibleAll: Boolean, val memberIds: List<Long> = emptyList())

@Serializable
data class ChannelBody(val name: String)

@Serializable
data class CreateRecordBody(
    val type: String,
    val personId: Long,
    val channelId: Long,
    val direction: String,
    val amount: String,
    val occurAt: String? = null,
    val remindAt: String? = null,
    val imagePath: String? = null,
    val remark: String? = null,
)

@Serializable
data class ApproveBody(val occurAt: String, val amount: String? = null)

@Serializable
data class RejectBody(val reason: String)

@Serializable
data class RetentionBody(val months: Int)
