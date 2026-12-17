package com.lensen.one.server.push

import com.aliyun.push20160801.Client
import com.aliyun.push20160801.models.PushRequest
import com.aliyun.tea.TeaException
import com.aliyun.teaopenapi.models.Config
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper
import com.fasterxml.jackson.databind.ObjectMapper
import com.lensen.one.server.config.PushProperties
import com.lensen.one.server.dto.PushNotice
import com.lensen.one.server.entity.Member
import com.lensen.one.server.entity.Role
import com.lensen.one.server.mapper.MemberMapper
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 阿里云 EMAS 推送：使用 128-bit 随机不可枚举的 [Member.pushAlias] 作为 TargetValue（彻底杜绝按自增 memberId 窃听推送）。
 */
@Service
@ConditionalOnExpression("'\${app.push.provider:sse}' == 'emas' || '\${app.push.provider:sse}' == 'both'")
class EmasPushService(
    private val props: PushProperties,
    private val objectMapper: ObjectMapper,
    private val memberMapper: MemberMapper,
) : PushService {

    private val log = LoggerFactory.getLogger(EmasPushService::class.java)

    private val executor = ThreadPoolExecutor(
        2,
        4,
        60L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(512),
        { r -> Thread(r, "emas-push").apply { isDaemon = true } },
    ) { _, _ -> log.warn("EMAS 推送队列已满（512），丢弃一条异步推送以防内存膨胀") }

    val configured: Boolean = props.emas.appKey != 0L &&
        props.emas.accessKeyId.isNotBlank() && props.emas.accessKeySecret.isNotBlank()

    private val client: Client? by lazy {
        if (!configured) {
            log.warn("推送配置里选了阿里云 EMAS，但 AppKey / AccessKey 没配全：阿里云这一路什么都不发")
            return@lazy null
        }
        runCatching {
            Client(
                Config()
                    .setAccessKeyId(props.emas.accessKeyId)
                    .setAccessKeySecret(props.emas.accessKeySecret)
                    .setEndpoint(ENDPOINT)
                    .setRegionId(REGION)
                    .setConnectTimeout(5_000)
                    .setReadTimeout(8_000),
            )
        }.onFailure { log.warn("阿里云推送的客户端建不起来：{}", it.toString()) }.getOrNull()
    }

    @PreDestroy
    fun shutdown() = executor.shutdownNow()

    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        val alias = member.pushAlias?.takeIf { it.isNotBlank() } ?: return false
        val messageId = notice(listOf(alias), title, content, clickData)
        if (messageId != null) log.info("EMAS 通知：memberId={}「{}」已受理 {}", member.id, title, messageId)
        return messageId != null
    }

    override fun sendToMemberAsync(member: Member, title: String, content: String, clickData: Map<String, String>) {
        val alias = member.pushAlias?.takeIf { it.isNotBlank() } ?: return
        submit("sendToMemberAsync") {
            val messageId = notice(listOf(alias), title, content, clickData)
            if (messageId != null) log.info("EMAS 通知：memberId={}「{}」已受理 {}", member.id, title, messageId)
        }
    }

    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) =
        dataChanged(tenantId, memberIds, includeAdmins)

    override fun feedbackAdded(tenantId: Long, memberIds: Collection<Long>) =
        dataChanged(tenantId, memberIds, includeAdmins = true)

    override fun memberChanged(tenantId: Long, memberId: Long) =
        memberChanged(tenantId, memberId, forceEmas = false)

    fun memberChanged(tenantId: Long, memberId: Long, forceEmas: Boolean) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = "", me = true))
        submit("memberChanged") {
            val member = memberMapper.selectById(memberId) ?: return@submit
            if (member.tenantId != tenantId) return@submit
            if (!forceEmas && member.pushSse) return@submit
            val alias = member.pushAlias?.takeIf { it.isNotBlank() } ?: return@submit
            message(listOf(alias), payload)?.let { log.debug("EMAS 透传 meChanged：memberId={} 已受理 {}", memberId, it) }
        }
    }

    private fun dataChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = ""))
        submit("dataChanged") {
            val accounts = (emasAccounts(tenantId, memberIds) + if (includeAdmins) adminAccounts(tenantId) else emptyList()).distinct()
            accounts.chunked(MAX_TARGETS).forEach { batch ->
                message(batch, payload)?.let { log.debug("EMAS 透传：{} 个账号，已受理 {}", batch.size, it) }
            }
        }
    }

    private fun submit(op: String, block: () -> Unit) {
        executor.execute {
            runCatching(block).onFailure { log.warn("EMAS 异步任务 {} 异常: {}", op, it.message) }
        }
    }

    private fun emasAccounts(tenantId: Long, memberIds: Collection<Long>): List<String> {
        val ids = memberIds.distinct()
        if (ids.isEmpty()) return emptyList()
        return memberMapper.selectBatchIds(ids)
            .filter { it.tenantId == tenantId && !it.pushSse }
            .mapNotNull { it.pushAlias?.takeIf(String::isNotBlank) }
    }

    private fun adminAccounts(tenantId: Long): List<String> =
        memberMapper.selectList(
            QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", Role.ADMIN.name).eq("push_sse", false)
        ).mapNotNull { it.pushAlias?.takeIf(String::isNotBlank) }

    private fun notice(accounts: List<String>, title: String, content: String, extras: Map<String, String>): String? = call(
        request(accounts)
            .setPushType("NOTICE")
            .setTitle(title)
            .setBody(content)
            .setAndroidNotificationChannel(NOTIFICATION_CHANNEL)
            .setAndroidOpenType("APPLICATION")
            .setStoreOffline(true)
            .setExpireTime(DateTimeFormatter.ISO_INSTANT.format(Instant.now().plusSeconds(OFFLINE_HOURS * 3600).truncatedTo(ChronoUnit.SECONDS)))
            .setAndroidPopupActivity(POPUP_ACTIVITY)
            .setAndroidPopupTitle(title)
            .setAndroidPopupBody(content)
            .setAndroidExtParameters(objectMapper.writeValueAsString(extras)),
    )

    private fun message(accounts: List<String>, payload: String): String? = call(
        request(accounts).setPushType("MESSAGE").setTitle("ONE").setBody(payload),
    )

    private fun request(accounts: List<String>) = PushRequest()
        .setAppKey(props.emas.appKey)
        .setDeviceType("ANDROID")
        .setTarget("ACCOUNT")
        .setTargetValue(accounts.joinToString(","))

    private fun call(request: PushRequest): String? {
        val api = client ?: return null
        return try {
            api.push(request).body.messageId
        } catch (e: TeaException) {
            log.info("EMAS 推送没受理：code={} {}", e.code, e.message)
            null
        } catch (e: Exception) {
            log.warn("EMAS 推送出错：{}", e.toString())
            null
        }
    }

    private companion object {
        const val ENDPOINT = "cloudpush.aliyuncs.com"
        const val REGION = "cn-hangzhou"
        const val MAX_TARGETS = 1000
        const val OFFLINE_HOURS = 72L
        const val NOTIFICATION_CHANNEL = "notice"
        const val POPUP_ACTIVITY = "com.lensen.one.push.PushPopupActivity"
    }
}
