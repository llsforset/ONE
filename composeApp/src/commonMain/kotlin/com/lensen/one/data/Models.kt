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
    val chatId: String? = null,
    val joinCode: String? = null,
    /** 账号对应的账目人物；账目总览按它认出自己的账，没有账过的账号为空 */
    val personId: Long? = null,
    /** 简洁视图（管理员指定）：只用聊天、待办和设置，记账、审核相关的都隐去 */
    val simpleView: Boolean = false,
)

@Serializable
data class MemberBrief(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    /** 简洁视图（管理员指定） */
    val simpleView: Boolean = false,
)

@Serializable
data class PresetView(val id: Long, val name: String)

@Serializable
data class UploadView(val path: String, val mime: String)

@Serializable
data class ProfileView(val displayName: String, val chatId: String? = null)

@Serializable
data class ReviewAssignmentView(
    val memberId: Long,
    val memberName: String,
    val adminId: Long? = null,
    val adminName: String? = null,
)

/** 日期字段一律使用服务端格式字符串：yyyy-MM-dd HH:mm:ss */
@Serializable
data class RecordView(
    val id: Long,
    val type: String,
    val title: String? = null,
    val status: String? = null,
    /** 结算状态（挂在转账日条目上）：SETTLED / UNSETTLED；成员端和未生效的账单为 null */
    val settlement: String? = null,
    /** 还款状态（挂在还款日条目上）：REPAID / UNPAID；和结算状态相互独立；成员端为 null */
    val repayment: String? = null,
    val personId: Long? = null,
    val personName: String,
    /** 这个人物对应的账号；手写的关联人为 null */
    val personMemberId: Long? = null,
    /** 这个人物名下一共有几笔账单（改关联人时它们会一起改） */
    val personRecordCount: Int = 0,
    val channelId: Long? = null,
    val channelName: String,
    val amount: Double,
    val occurAt: String? = null,
    val endAt: String? = null,
    /** 账单还款时间：管理员审批或直接添加时填写；日历上这一天也显示事件 */
    val repayAt: String? = null,
    /** 单独设置的还款提醒时间：到还款时间本来就会提醒一次，设了就在这个时间另外再提醒一次。成员端为 null */
    val repayRemindAt: String? = null,
    val remindAt: String? = null,
    val isFuture: Boolean = false,
    val remark: String? = null,
    /** 备注（待办的补充说明） */
    val note: String? = null,
    /** 收款方（手输，选填）；没填为 null，界面上显示「无」 */
    val payee: String? = null,
    val rejectReason: String? = null,
    val imagePath: String? = null,
    val submittedByMemberId: Long,
    val submittedByName: String,
    val approvedByName: String? = null,
    val createdAt: String? = null,
    /** 待办重复规则：NONE / DAILY / WEEKLY / MONTHLY / YEARLY */
    val repeat: String = "NONE",
    /** 待办里已完成的那些次（起始日期 yyyy-MM-dd） */
    val doneDates: List<String> = emptyList(),
)

@Serializable
data class ConversationView(
    val id: Long,
    val peerMemberId: Long,
    val peerName: String,
    val peerChatId: String,
    val lastMessage: String? = null,
    val lastMessageAt: String? = null,
    /** 最后一条消息的 id（标记已读时回传） */
    val lastMessageId: Long? = null,
    /** 对方发来、还没读的消息数 */
    val unread: Int = 0,
)

@Serializable
data class MessageView(
    val id: Long,
    val conversationId: Long,
    val senderId: Long,
    val mine: Boolean,
    val content: String,
    val createdAt: String? = null,
    /** TEXT 文字 / IMAGE 图片 / VOICE 语音（文件在 content 之外，按消息 id 另取） */
    val type: String = "TEXT",
    /** 语音消息的时长（秒）。字段名和服务端一致（audioSec） */
    val audioSec: Int? = null,
    /** 图片的像素宽高：先按它留好位置，图到了不跳动 */
    val imageW: Int? = null,
    val imageH: Int? = null,
    /** 引用的快照：哪一条、谁发的、内容摘要（图片写「[图片]」）。原消息被清理后快照还在 */
    val quoteId: Long? = null,
    val quoteName: String? = null,
    val quoteText: String? = null,
) {
    val isImage: Boolean get() = type == "IMAGE"
    val isVoice: Boolean get() = type == "VOICE"

    /** 引用、列表预览里的摘要 */
    val summary: String get() = when {
        isImage -> "[图片]"
        isVoice -> "[语音]"
        else -> content
    }
}

/** 关联人预选名单里的一项：账号人物带 memberId（按它对上账号），手写的没有 */
@Serializable
data class PersonSuggestion(
    val id: Long,
    val name: String,
    val memberId: Long? = null,
)

/** 收款方名单里的一项（最近用过的在前） */
@Serializable
data class PayeeView(
    val id: Long,
    val name: String,
)

// ---------- 请求体 ----------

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
data class CreateRecordBody(
    val type: String,
    val title: String? = null,
    /** 管理员直接添加账单时关联的账号；与 personName 都不填=提交审核 */
    val relatedMemberId: Long? = null,
    /** 管理员直接添加账单时手写的关联人（未选账号时使用） */
    val personName: String? = null,
    val channelId: Long? = null,
    val amount: String? = null,
    /** 转账/计划时间：提交审核不填=当前时刻；直接添加与待办必填 */
    val occurAt: String? = null,
    /** 账单还款时间：直接添加必填；提交审核时由管理员审批填写 */
    val repayAt: String? = null,
    /** 单独设置的还款提醒时间（管理员直接添加时选填）：到还款时间本来就会提醒一次，填了就在这个时间另外再提醒一次 */
    val repayRemindAt: String? = null,
    val endAt: String? = null,
    val remindAt: String? = null,
    val imagePath: String? = null,
    val remark: String? = null,
    /** 备注（待办选填） */
    val note: String? = null,
    /** 收款方（手输，选填） */
    val payee: String? = null,
    /** 待办重复规则：NONE / DAILY / WEEKLY / MONTHLY / YEARLY */
    val repeat: String? = null,
)

@Serializable
data class ApproveBody(
    /** 不填则沿用提交时的转账时间 */
    val occurAt: String? = null,
    /** 还款时间（管理员必填） */
    val repayAt: String,
    /** 单独设置的还款提醒时间（选填）：到还款时间本来就会提醒一次，填了就在这个时间另外再提醒一次 */
    val repayRemindAt: String? = null,
    /** 不填则沿用提交时绑定的账号 */
    val personId: Long? = null,
    val channelId: Long,
    val amount: String? = null,
    val remindAt: String? = null,
)

@Serializable
data class RejectBody(val reason: String)

/** 管理员修改已审核账单：只传改动的字段，不传的保持不变 */
@Serializable
data class UpdateBillBody(
    val channelId: Long? = null,
    val amount: String? = null,
    val occurAt: String? = null,
    val repayAt: String? = null,
    /** 单独设置的还款提醒时间；clearRepayRemind=true 表示关掉它（只留到还款时间那一次提醒），两者互斥 */
    val repayRemindAt: String? = null,
    val clearRepayRemind: Boolean? = null,
    /** SETTLED / UNSETTLED（转账日条目）。改它时要把 repayment 原样带上，服务端才按「两个状态各管各的」处理 */
    val settlement: String? = null,
    /** REPAID / UNPAID（还款日条目）。改它时同理带上 settlement */
    val repayment: String? = null,
    /** 新材料（已上传后的存储路径）；与 removeImage 互斥 */
    val imagePath: String? = null,
    val removeImage: Boolean? = null,
    /** 改关联人：挂到这个账号的人物下（带了 personName 时以账号为准）。这个人物名下的所有账单会一起改 */
    val relatedMemberId: Long? = null,
    /** 改关联人：手写姓名，挂到同名人物下（没有则新建） */
    val personName: String? = null,
    /** 收款方：不传不动；传空串 = 清掉；传名字 = 改成它 */
    val payee: String? = null,
)

/** 修改待办：只传改动的字段，不传的保持不变 */
@Serializable
data class UpdateTodoBody(
    val title: String? = null,
    val remark: String? = null,
    val occurAt: String? = null,
    val endAt: String? = null,
    val clearEnd: Boolean? = null,
    val remindAt: String? = null,
    val clearRemind: Boolean? = null,
    val note: String? = null,
    val repeat: String? = null,
)

/** 待办某一次完成 / 取消完成：date = 这一次的起始日期 */
@Serializable
data class DoneBody(val date: String, val done: Boolean)

/** 会话标记已读 */
@Serializable
data class ReadBody(val messageId: Long)

@Serializable
data class RetentionBody(val months: Int)

/** affected 的键是各档月数（"1" / "3" / "6" / "12"），值 = 改过去之后会被清理的账单笔数 */
@Serializable
data class RetentionView(val months: Int, val affected: Map<String, Int> = emptyMap())

/** 某个人当前还没结清的账（已审核 + 未结算，不分月份） */
@Serializable
data class OutstandingView(
    val personId: Long? = null,
    val personName: String,
    val count: Int,
    val amount: Double,
    val overdueCount: Int = 0,
)

@Serializable
data class ProfileBody(val displayName: String)

@Serializable
data class PasswordBody(val oldPassword: String, val newPassword: String)

@Serializable
data class CreateUserBody(
    val username: String,
    val password: String,
    val displayName: String,
    val role: String = "MEMBER",
)

@Serializable
data class RoleBody(val role: String)

@Serializable
data class SimpleViewBody(val simpleView: Boolean)

@Serializable
data class AssignBody(val adminId: Long? = null)

@Serializable
data class CreateConversationBody(val peerChatId: String)

/** 发消息：文字（content 是内容）或图片（imagePath 是上传后的路径，content 为空）；quoteId = 引用这个会话里的哪一条 */
@Serializable
data class SendMessageBody(
    val conversationId: Long,
    val content: String = "",
    val type: String = "TEXT",
    val imagePath: String? = null,
    val imageW: Int? = null,
    val imageH: Int? = null,
    /** 语音的时长（秒）：type=VOICE 时必填 */
    val audioSec: Int? = null,
    val quoteId: Long? = null,
)

/** 服务端最新版本信息（/api/app/latest） */
@Serializable
data class AppUpdateInfo(
    val hasUpdate: Boolean = false,
    val versionName: String = "",
    val versionCode: Int = 0,
    val url: String = "",
)

/** 业务异常：code 对应服务端错误码 */
class ApiException(val code: Int, override val message: String) : Exception(message)

/** 登录已过期（刷新失败），需回登录页 */
class SessionExpiredException : Exception("登录已过期")
