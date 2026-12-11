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
    /**
     * 报销视图（字段名沿用刚上线时的「简洁视图」）：true = 这个账号只有待办和报销。
     * 新账号默认是 true；成员要管理员在用户管理里给 TA 打开账目视图才是 false（改完服务端会推个信号，App 马上换过去）。
     * 对管理员不起作用：管理员两种视图都有，在日历页的悬浮按钮上来回切（记在本机，见 TokenStore.readExpenseView）
     */
    val simpleView: Boolean = false,
    /**
     * 在「我 → 通知与推送」里打开了内置的长连接推送：这个账号的通知只走长连接，不走阿里云（服务器按它分流）。
     * 默认关着。按账号记：同一个账号在别的设备上也是这个设置
     */
    val pushSse: Boolean = false,
    /** 服务器开没开阿里云推送这一路（配置了才是 true）。没开的话 App 直接用自己的长连接 */
    val emasPush: Boolean = false,
)

@Serializable
data class MemberBrief(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    /** 报销视图（新账号默认是）；false = 管理员给 TA 打开过账目视图。字段名沿用「简洁视图」 */
    val simpleView: Boolean = false,
    /** 管理员备注的名称。成员的接口不会带回 */
    val realName: String? = null,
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
    /** 关联人账号的名称备注。只有管理员能看到 */
    val personRealName: String? = null,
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
    /** 第一张材料；没有材料为 null */
    val imagePath: String? = null,
    /** 全部材料（按顺序）；没有材料为空 */
    val imagePaths: List<String> = emptyList(),
    val submittedByMemberId: Long,
    val submittedByName: String,
    /** 提交人的名称备注。只有管理员能看到 */
    val submittedByRealName: String? = null,
    val approvedByName: String? = null,
    /** 审批人的名称备注。只有管理员能看到 */
    val approvedByRealName: String? = null,
    val createdAt: String? = null,
    /** 待办重复规则：NONE / DAILY / WEEKLY / MONTHLY / YEARLY */
    val repeat: String = "NONE",
    /** 待办里已完成的那些次（起始日期 yyyy-MM-dd） */
    val doneDates: List<String> = emptyList(),
)

/** 报销单：类目（title）+ 金额 + 日期，提交后审核，通过后待结算。没有关联人、渠道、还款这些 */
val RecordView.isExpense: Boolean get() = type == "EXPENSE"

/** 这笔账的全部材料（按顺序）。老服务端只返回第一张 imagePath，那就按它算 */
val RecordView.materials: List<String> get() = imagePaths.ifEmpty { listOfNotNull(imagePath) }

/** 这笔账有没有材料（列表卡片上的「有材料」用它） */
val RecordView.hasMaterial: Boolean get() = imagePath != null || imagePaths.isNotEmpty()

@Serializable
data class ConversationView(
    val id: Long,
    val peerMemberId: Long,
    val peerName: String,
    /** 对方的名称备注。只有管理员能看到 */
    val peerRealName: String? = null,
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
    /** 第一张材料（上传后的路径）：旧服务端只认这一张 */
    val imagePath: String? = null,
    /** 全部材料（上传后的路径，按顺序）；没有材料不带 */
    val imagePaths: List<String>? = null,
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
    /** 还款时间（账单审批必填；报销单不传） */
    val repayAt: String? = null,
    /** 单独设置的还款提醒时间（选填）：到还款时间本来就会提醒一次，填了就在这个时间另外再提醒一次 */
    val repayRemindAt: String? = null,
    /** 不填则沿用提交时绑定的账号 */
    val personId: Long? = null,
    val channelId: Long? = null,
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
    /** 改材料：传改完之后的整份清单（已上传后的路径，全删掉就传空清单）；不传 = 不动 */
    val imagePaths: List<String>? = null,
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
data class RealNameBody(val realName: String = "")

@Serializable
data class SimpleViewBody(val simpleView: Boolean)

/** 「我 → 通知与推送」：开 / 关内置的长连接推送 */
@Serializable
data class PushSseBody(val sse: Boolean)

// ---------- 使用反馈 ----------

@Serializable
data class FeedbackBody(val content: String)

/** 一条使用反馈。memberRealName（名称备注）只有管理员拿得到 */
@Serializable
data class FeedbackView(
    val id: Long,
    val memberId: Long,
    val memberName: String,
    val memberRealName: String? = null,
    val content: String,
    val createdAt: String,
)

/** 还没看过的反馈有几条（管理员「我」上的红点） */
@Serializable
data class FeedbackUnread(val count: Int = 0)

/** 看过了：maxId = 这次看到过的最后一条反馈的 id，比它新的才算没看过 */
@Serializable
data class FeedbackSeenBody(val maxId: Long)

/** 把一个用户 ID 加进保护名单 */
@Serializable
data class ChatIdBody(val chatId: String)

/** 用户 ID 保护名单里的一项 */
@Serializable
data class ProtectedIdView(
    val memberId: Long,
    val chatId: String,
    val displayName: String,
    val username: String,
)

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
