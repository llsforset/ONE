package com.lensen.one.server.dto

import com.fasterxml.jackson.annotation.JsonInclude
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
    @field:Size(max = 16) val mode: String = "CREATE",
    @field:Size(max = 32) val joinCode: String? = null,
    @field:Size(max = 64) val tenantName: String? = null,
)

data class LoginRequest(
    @field:NotBlank @field:Size(max = 64) val username: String,
    @field:NotBlank @field:Size(max = 128) val password: String,
)

data class RefreshRequest(
    @field:NotBlank @field:Size(max = 256) val refreshToken: String,
)

/**
 * 顺着长连接推给 App 的一条通知；conversationId 非空时点通知直接进到那个会话。
 * type=records 是「账单 / 报销单有变动」的信号：App 只重新拉数据，不弹系统通知。
 * 为空的字段不发（Jackson 默认会写成 "me":null）：App 那边的 me 是个布尔，带 null 过去它解析不了、整条通知就丢了
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class PushNotice(
    val title: String,
    val content: String,
    val conversationId: String? = null,
    val type: String = TYPE_MESSAGE,
    /**
     * true = 这个账号的「我是谁」在服务端变了（管理员给 TA 打开 / 关掉了账目视图），
     * App 要重新取一次 /api/auth/me。只在 type=records 的信号里出现：旧版 App 不认得这个字段，会忽略它，
     * 只当「数据变了」重新拉一遍，不会弹出一条空的通知
     */
    val me: Boolean? = null,
) {
    companion object {
        const val TYPE_MESSAGE = "message"
        const val TYPE_RECORDS = "records"
    }
}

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
    val chatId: String? = null,
    /** 只有管理员可见（用于邀请新成员） */
    val joinCode: String?,
    /** 账号对应的账目人物（账目总览按它认出自己的账）；没有账过的账号为空 */
    val personId: Long? = null,
    /**
     * 报销视图（字段名沿用刚上线时的「简洁视图」）：true = 这个账号只有报销。
     * 新账号默认是 true；成员要管理员在用户管理里给 TA 打开账目视图才是 false。对管理员不起作用（两种视图都有）
     */
    val simpleView: Boolean = true,
    /** 这个账号在 App 的设置里打开了内置的长连接推送：推送只走长连接，不走阿里云。默认关着 */
    val pushSse: Boolean = false,
    /** 服务器有没有开阿里云推送这一路（配置了才会是 true）。App 按它决定能不能用阿里云推送，没开就用自己的长连接 */
    val emasPush: Boolean = false,
    /** 128-bit 随机推送别名：客户端绑定 EMAS 时使用，防枚举自增 memberId 窃听 */
    val pushAlias: String? = null,
)

/** 「我 → 通知与推送」里开 / 关内置的长连接推送 */
data class PushSseBody(val sse: Boolean)

// ---------- 预设 ----------

data class PresetRequest(
    @field:NotBlank
    @field:Size(max = 64)
    val name: String,
)

data class PresetView(val id: Long, val name: String)

// ---------- 上传 ----------

data class UploadView(val path: String, val mime: String)

// ---------- 账目 ----------

data class RecordRequest(
    /**
     * BILL=账单（渠道+金额+转账时间，截图选填，提交审核，人物自动取提交人账号；管理员带关联人+转账/还款时间可直接添加）
     * EXPENSE=报销单（报销事由 title + 金额 + 日期 occurAt，材料选填，提交审核，通过后待结算；人物不适用）
     * 待办 2026-12-14 下线：再传 TODO 会被拒
     */
    val type: String = "BILL",
    /** 报销单的报销事由 */
    @field:Size(max = 120) val title: String? = null,
    val channelId: Long? = null,
    /** 管理员直接添加时关联的账号 */
    val relatedMemberId: Long? = null,
    /** 管理员直接添加时手写的关联人姓名（未选账号时使用） */
    @field:Size(max = 64) val personName: String? = null,
    /** 收款方（手输，选填）：记在账单上，并记进这个团队的收款方名单 */
    @field:Size(max = 64) val payee: String? = null,
    /** 必填，而且必须大于 0（在 RecordService 里校验） */
    @field:Digits(integer = 10, fraction = 2, message = "金额最多 10 位整数、2 位小数")
    @field:DecimalMax(value = "99999999.99", message = "金额超出范围")
    val amount: BigDecimal? = null,
    /** 转账/发生时间：提交审核的账单不填默认当前时刻；管理员直接添加与报销单必填 */
    val occurAt: LocalDateTime? = null,
    /** 账单还款时间：管理员直接添加时必填；提交审核时忽略，由管理员审批时填写 */
    val repayAt: LocalDateTime? = null,
    /** 单独设置的还款提醒时间（直接添加时选填）：到还款时间本来就会提醒一次，填了就在这个时间另外再提醒一次 */
    @field:Future(message = "提醒时间必须是未来时间")
    val repayRemindAt: LocalDateTime? = null,
    /** 未来账的提醒时间；不填则默认为发生时间 */
    @field:Future(message = "提醒时间必须是未来时间")
    val remindAt: LocalDateTime? = null,
    /** 全部材料（选填，最多 9 张） */
    @field:Size(max = 9, message = "材料最多 9 张")
    val imagePaths: List<String>? = null,
)

data class ApproveRequest(
    /** 转账时间：不填则沿用提交时的值，都没有则取当前时刻 */
    val occurAt: LocalDateTime? = null,
    /** 还款时间：账单审批时填写；报销单不使用 */
    val repayAt: LocalDateTime? = null,
    /** 单独设置的还款提醒时间（选填）：到还款时间本来就会提醒一次，填了就在这个时间另外再提醒一次 */
    @field:Future(message = "提醒时间必须是未来时间")
    val repayRemindAt: LocalDateTime? = null,
    /** 不填则沿用提交时绑定的账号 */
    val personId: Long? = null,
    /** 账单审批时填写；报销单不使用 */
    val channelId: Long? = null,
    @field:Digits(integer = 10, fraction = 2, message = "金额最多 10 位整数、2 位小数")
    @field:DecimalMin(value = "0.01", message = "金额必须大于 0")
    @field:DecimalMax(value = "99999999.99", message = "金额超出范围")
    val amount: BigDecimal? = null,
    @field:Future(message = "提醒时间必须是未来时间")
    val remindAt: LocalDateTime? = null,
)

data class RejectRequest(
    @field:NotBlank
    @field:Size(max = 255)
    val reason: String,
)

/** 管理员修改已审核账单（PUT /api/records/{id}）：不传的字段保持不变；结算和还款相互独立 */
data class RecordUpdateRequest(
    val channelId: Long? = null,
    @field:Digits(integer = 10, fraction = 2, message = "金额最多 10 位整数、2 位小数")
    @field:DecimalMin(value = "0.01", message = "金额必须大于 0")
    @field:DecimalMax(value = "99999999.99", message = "金额超出范围")
    val amount: BigDecimal? = null,
    val occurAt: LocalDateTime? = null,
    val repayAt: LocalDateTime? = null,
    /** 单独设置的还款提醒时间；clearRepayRemind=true 表示关掉它（只留到还款时间那一次提醒），两者互斥 */
    @field:Future(message = "提醒时间必须是未来时间")
    val repayRemindAt: LocalDateTime? = null,
    val clearRepayRemind: Boolean = false,
    /** SETTLED / UNSETTLED（转账日条目），与 repayment 相互独立 */
    val settlement: String? = null,
    /** REPAID / UNPAID（还款日条目），与 settlement 相互独立 */
    val repayment: String? = null,
    /** 改材料：传改完之后的整份清单（全删掉就传空清单），不传 = 不动 */
    @field:Size(max = 9, message = "材料最多 9 张")
    val imagePaths: List<String>? = null,
    /** 改关联人：挂到这个账号的人物下（带下面的 personName 时以账号为准）。改的是这个人物名下的所有账单，见 RecordService.changePerson */
    val relatedMemberId: Long? = null,
    /** 改关联人：手写姓名，挂到同名人物下（没有则新建） */
    @field:Size(max = 64) val personName: String? = null,
    /** 收款方：不传不动；传空串 = 清掉；传名字 = 改成它（并记进名单） */
    @field:Size(max = 64) val payee: String? = null,
)

data class RecordView(
    val id: Long,
    val type: String,
    val title: String? = null,
    val status: String? = null,
    /** 结算状态（转账日条目）：SETTLED / UNSETTLED；成员端为 null */
    val settlement: String? = null,
    /** 还款状态（还款日条目）：REPAID / UNPAID；成员端为 null */
    val repayment: String? = null,
    val personId: Long?,
    val personName: String,
    /** 这个人物对应的账号；手写的关联人为 null */
    val personMemberId: Long? = null,
    /** 这个人物名下一共有几笔账单（改关联人时它们会一起改，界面据此先说清楚） */
    val personRecordCount: Int = 0,
    val channelId: Long?,
    val channelName: String,
    val amount: BigDecimal,
    val occurAt: LocalDateTime?,
    val repayAt: LocalDateTime?,
    /** 单独设置的还款提醒时间（到还款时间另有一次提醒）；成员端不返回 */
    val repayRemindAt: LocalDateTime? = null,
    val remindAt: LocalDateTime?,
    val isFuture: Boolean,
    /** 早期版本的备注；现在的账单、报销单都是空的 */
    val remark: String?,
    /** 收款方（手输）；没填为 null */
    val payee: String? = null,
    val rejectReason: String?,
    /** 全部材料（按顺序）；没有材料为空 */
    val imagePaths: List<String> = emptyList(),
    val submittedByMemberId: Long,
    val submittedByName: String,
    /** 提交人的真名备注。只有管理员的响应里有值 */
    val submittedByRealName: String? = null,
    /** 关联人账号的真名备注。只有管理员的响应里有值 */
    val personRealName: String? = null,
    val approvedByName: String?,
    /** 审批人的真名备注。只有管理员的响应里有值 */
    val approvedByRealName: String? = null,
    val createdAt: LocalDateTime,
)

data class MemberBrief(
    val id: Long,
    val username: String,
    val displayName: String,
    val role: String,
    /** 报销视图（新账号默认是）；false = 管理员给 TA 打开过账目视图。字段名沿用「简洁视图」 */
    val simpleView: Boolean = true,
    /** 名称备注（界面上叫「备注名称」）。这个接口只有管理员能调 */
    val realName: String? = null,
    /** 用户 ID：管理员在用户管理里直接看得到、能复制 */
    val chatId: String? = null,
)

data class RealNameBody(
    /** 空串 = 清掉备注 */
    @field:Size(max = 64) val realName: String = "",
)

/** 关联人预选名单里的一项：账号人物带 memberId（客户端按它对上账号），手写的没有 */
data class PersonSuggestion(
    val id: Long,
    val name: String,
    val memberId: Long? = null,
)

/** 收款方名单里的一项（最近用过的在前） */
data class PayeeView(
    val id: Long,
    val name: String,
)

// ---------- 保留期 ----------

data class RetentionRequest(
    @field:NotNull val months: Int,
)

/** affected = 各可选保留月数下，改过去后会被清理的账单笔数（未结算的不会清理，不计入） */
data class RetentionView(val months: Int, val affected: Map<Int, Int> = emptyMap())

// ---------- 个人资料 / 密码 ----------

data class ProfileBody(
    @field:NotBlank
    @field:Size(max = 64)
    val displayName: String,
)

data class PasswordBody(
    @field:NotBlank @field:Size(max = 128) val oldPassword: String,
    @field:NotBlank
    @field:Size(min = 8, max = 64, message = "新密码长度需为 8-64 位")
    val newPassword: String,
)

data class ProfileView(val displayName: String, val chatId: String?)

// ---------- 用户管理（管理员） ----------

data class CreateUserBody(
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
    /** MEMBER / ADMIN */
    val role: String = "MEMBER",
)

data class RoleBody(
    @field:NotBlank
    @field:Pattern(regexp = "^(ADMIN|MEMBER)$", message = "角色仅支持 ADMIN / MEMBER")
    val role: String,
)

/** 给成员开 / 关账目视图（字段名沿用 simpleView）：true = 报销视图（账目视图关着），false = 账目视图已打开 */
data class SimpleViewBody(val simpleView: Boolean)

// ---------- 使用反馈 ----------

/** 提交一条使用反馈 */
data class FeedbackBody(
    @field:Size(max = 1000, message = "反馈最多 1000 字")
    val content: String,
)

/** 一条使用反馈 */
data class FeedbackView(
    val id: Long,
    val memberId: Long,
    /** 提交人的昵称 */
    val memberName: String,
    /** 提交人的名称备注。只有管理员的响应里有值 */
    val memberRealName: String? = null,
    val content: String,
    val createdAt: LocalDateTime,
)

/** 还没看过的反馈有几条（管理员「我」上的红点） */
data class FeedbackUnread(val count: Int)

/** 看过了：maxId = 这次看到过的最后一条反馈的 id（列表里最大的那个），比它新的才算没看过 */
data class FeedbackSeenBody(val maxId: Long)

/** 把一个用户 ID 加进保护名单 */
data class ChatIdBody(@field:NotBlank @field:Size(max = 16) val chatId: String)

/** 用户 ID 保护名单里的一项 */
data class ProtectedIdView(
    val memberId: Long,
    val chatId: String,
    val displayName: String,
    val username: String,
)

// ---------- 审核分配 ----------

data class AssignBody(val adminId: Long?)

data class ReviewAssignmentView(val memberId: Long, val memberName: String, val adminId: Long?, val adminName: String?)

// ---------- 聊天 ----------

data class CreateConversationBody(
    @field:NotBlank
    @field:Size(max = 12)
    val peerChatId: String,
)

data class ConversationView(
    val id: Long,
    val peerMemberId: Long,
    val peerName: String,
    /** 对方的真名备注。只有管理员的响应里有值 */
    val peerRealName: String? = null,
    val peerChatId: String,
    val lastMessage: String?,
    val lastMessageAt: LocalDateTime?,
    /** 最后一条消息的 id（客户端标记已读时回传） */
    val lastMessageId: Long? = null,
    /** 对方发来、我还没读的消息数 */
    val unread: Int = 0,
)

data class ReadBody(val messageId: Long)

/** 发消息：文字（type=TEXT，content 是内容）、图片（type=IMAGE）或语音（type=VOICE，audioSec 是秒数）。
 *  图片和语音的文件都是 imagePath（上传后的路径）；这三种都不带文字内容也可以。
 *  quoteId = 引用这个会话里的哪一条（选填）。内容的校验放在 ChatService 里 */
data class SendMessageBody(
    @field:NotNull val conversationId: Long,
    @field:Size(max = 600, message = "消息最多 500 个字") val content: String = "",
    @field:Size(max = 16) val type: String = "TEXT",
    @field:Size(max = 256) val imagePath: String? = null,
    /** 图片的像素宽高（选填）：客户端先留好位置 */
    val imageW: Int? = null,
    val imageH: Int? = null,
    /** 语音的时长（秒）：语音消息必填 */
    val audioSec: Int? = null,
    val quoteId: Long? = null,
)

data class MessageView(
    val id: Long,
    val conversationId: Long,
    val senderId: Long,
    val mine: Boolean,
    val content: String,
    val createdAt: LocalDateTime?,
    /** TEXT / IMAGE / VOICE */
    val type: String = "TEXT",
    val imageW: Int? = null,
    val imageH: Int? = null,
    /** 语音消息的时长（秒） */
    val audioSec: Int? = null,
    /** 引用的快照：哪一条、谁发的、内容摘要（图片写「[图片]」） */
    val quoteId: Long? = null,
    val quoteName: String? = null,
    val quoteText: String? = null,
)
