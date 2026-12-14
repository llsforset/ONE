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
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors

/**
 * 阿里云 EMAS 推送：服务器调阿里云的「高级推送」接口（Push，2016-08-01），由阿里云推到设备上。
 * 只有 app.push.provider 是 emas 或 both 时才有这个 Bean；和长连接（[RealtimePushService]）怎么分工见 [PushRouter]。
 *
 * 按**账号**推：App 登录后把设备绑到成员 id 上（客户端见 EmasPush.kt 的 bindAccount），这里 Target=ACCOUNT、TargetValue=成员 id。
 * 一个账号可以有多台设备（同一个账号在几台手机上登录），一次调用最多带 1000 个账号。
 *
 * 两类东西，和长连接那边发的是同一套 [PushNotice]：
 * - 通知（新消息、审核提醒、还款提醒）：PushType=NOTICE。App 的进程在着，走阿里云自己的长连接，SDK 送到 App，
 *   系统通知由 App 自己弹（和长连接那套一样）；App 的进程不在（被系统清掉、用户划掉），阿里云改走手机厂商的系统通道，
 *   由系统直接弹通知（要带「辅助弹窗」那三项，见 notice；厂商通道要在阿里云控制台和各厂商那边登记过才有）。
 *   会话 id 放在扩展参数里，点通知进那个会话。
 *   StoreOffline 打开：连厂商通道也走不了的话阿里云先存着，设备连上自己的通道再送（最多存 [OFFLINE_HOURS] 小时）
 * - 「数据变了」「我是谁变了」的信号：PushType=MESSAGE（透传），不弹通知，只在 App 开着时由 SDK 交给 App。
 *   App 没开着就收不到，本来也不需要：下次打开会全量拉
 *
 * 在 App 设置里打开了内置长连接推送的账号（[Member.pushSse]）不走这里，只走长连接：是不是这样的账号由 [PushRouter] 判断，
 * 「数据变了」的名单在这里筛（见 emasAccounts）
 *
 * 调阿里云的接口要 AccessKey（RAM 子账号的），AppKey / AppSecret 只够 App 端初始化 SDK。没配 AccessKey 时这里什么都不发（[configured]）
 */
@Service
@ConditionalOnExpression("'\${app.push.provider:sse}' == 'emas' || '\${app.push.provider:sse}' == 'both'")
class EmasPushService(
    private val props: PushProperties,
    private val objectMapper: ObjectMapper,
    private val memberMapper: MemberMapper,
) : PushService {

    private val log = LoggerFactory.getLogger(EmasPushService::class.java)

    /** 阿里云的接口是同步的 HTTP。不用等结果的（「数据变了」）放到后台线程里发，别占着业务线程 */
    private val executor = Executors.newFixedThreadPool(2) { r -> Thread(r, "emas-push").apply { isDaemon = true } }

    /** AppKey / AccessKey 配全了没有。没配全时这里什么都不发；App 问「我是谁」时带回去，它好决定用哪条路（见 PushRouter） */
    val configured: Boolean = props.emas.appKey != 0L &&
        props.emas.accessKeyId.isNotBlank() && props.emas.accessKeySecret.isNotBlank()

    /** 阿里云的客户端。没配全 AppKey / AccessKey 的话是 null：第一次推送时记一条警告，之后每次都直接放弃 */
    private val client: Client? by lazy {
        if (!configured) {
            log.warn("推送配置里选了阿里云 EMAS，但 AppKey / AccessKey 没配全（EMAS_APP_KEY、EMAS_ACCESS_KEY_ID、EMAS_ACCESS_KEY_SECRET）：阿里云这一路什么都不发")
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

    /**
     * 给一个人发通知。阿里云受理了返回 true——定时任务里的提醒靠它决定要不要记「已经提醒过」；
     * 这个人一台设备都没绑过（还是老版本 App、或者新版没在这台设备上登录过）时阿里云按失败回，返回 false
     */
    override fun sendToMember(member: Member, title: String, content: String, clickData: Map<String, String>): Boolean {
        val messageId = notice(listOf(account(member.id!!)), title, content, clickData)
        if (messageId != null) log.info("EMAS 通知：memberId={}「{}」已受理 {}", member.id, title, messageId)
        return messageId != null
    }

    /** 账单 / 报销单有变动（见 [PushService.recordsChanged]）：给相关的账号发一条「数据变了」的透传消息 */
    override fun recordsChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean) =
        dataChanged(tenantId, memberIds, includeAdmins, me = false)

    /** 有人提了使用反馈：同租户的管理员都收到「数据变了」（和长连接那边一样） */
    override fun feedbackAdded(tenantId: Long, memberIds: Collection<Long>) =
        dataChanged(tenantId, memberIds, includeAdmins = true, me = false)

    /**
     * 这个账号的「我是谁」变了：只给 TA 发，多带一个 me=true（见 [PushService.memberChanged]）。
     * 不看 TA 有没有打开内置推送：在设置里开 / 关内置推送时也要靠它，让这个账号在别的设备上的 App 换成新的走法
     */
    override fun memberChanged(tenantId: Long, memberId: Long) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = "", me = true))
        submit(listOf(account(memberId)), payload)
    }

    private fun dataChanged(tenantId: Long, memberIds: Collection<Long>, includeAdmins: Boolean, me: Boolean) {
        val payload = objectMapper.writeValueAsString(PushNotice(type = PushNotice.TYPE_RECORDS, title = "", content = ""))
        // 名单要去库里查，连同调接口一起放到后台
        executor.execute {
            // 在设置里打开了内置推送的账号只走长连接，这里不给它们发
            val accounts = emasAccounts(memberIds) + if (includeAdmins) adminAccounts(tenantId) else emptyList()
            submit(accounts, payload)
        }
    }

    /** 分批（一次最多 1000 个账号）发透传消息，每批一个线程 */
    private fun submit(accounts: List<String>, payload: String) {
        accounts.distinct().chunked(MAX_TARGETS).forEach { batch ->
            executor.execute {
                message(batch, payload)?.let { log.debug("EMAS 透传：{} 个账号，已受理 {}", batch.size, it) }
            }
        }
    }

    /** 这些账号里走阿里云的那些（打开了内置推送的不算）。名单一般只有一两个，一次查出来 */
    private fun emasAccounts(memberIds: Collection<Long>): List<String> {
        val ids = memberIds.distinct()
        if (ids.isEmpty()) return emptyList()
        return memberMapper.selectBatchIds(ids).filter { !it.pushSse }.mapNotNull { it.id?.let(::account) }
    }

    /** 这个租户里走阿里云的管理员（member 表不走租户插件，要自己按 tenant_id 过滤） */
    private fun adminAccounts(tenantId: Long): List<String> =
        memberMapper.selectList(QueryWrapper<Member>().eq("tenant_id", tenantId).eq("role", Role.ADMIN.name).eq("push_sse", false))
            .mapNotNull { it.id?.let(::account) }

    /** 通知：弹系统通知的。阿里云受理了返回消息 id，否则 null */
    private fun notice(accounts: List<String>, title: String, content: String, extras: Map<String, String>): String? = call(
        request(accounts)
            .setPushType("NOTICE")
            .setTitle(title)
            .setBody(content)
            // 通知渠道的 id 要和 App 里建的一致（安卓 PushNotifications.CHANNEL_NOTICE）
            .setAndroidNotificationChannel(NOTIFICATION_CHANNEL)
            // 点通知 = 打开 App；会话 id 放在扩展参数里，App 的回调从里面取（见安卓 EmasMessageReceiver）
            .setAndroidOpenType("APPLICATION")
            // 设备当时不在线：阿里云先存着，等它连上自己的通道再送
            .setStoreOffline(true)
            // 过期时间阿里云只认精确到秒的 UTC（yyyy-MM-dd'T'HH:mm:ss'Z'），带毫秒会被拒（InvalidExpireTime.Format）
            .setExpireTime(DateTimeFormatter.ISO_INSTANT.format(Instant.now().plusSeconds(OFFLINE_HOURS * 3600).truncatedTo(ChronoUnit.SECONDS)))
            // 下面三项是「辅助弹窗」：App 的进程不在（被系统清掉、用户划掉）时，阿里云改走手机厂商的系统通道，
            // 由系统直接弹通知——想要的就是这个效果。不带这三项阿里云不会走厂商通道。
            // 厂商通道的通知被点了，先进 App 里这个中转页，再交给 App 的回调（安卓 PushPopupActivity）；字和上面一样
            .setAndroidPopupActivity(POPUP_ACTIVITY)
            .setAndroidPopupTitle(title)
            .setAndroidPopupBody(content)
            .setAndroidExtParameters(objectMapper.writeValueAsString(extras)),
    )

    /** 透传消息：不弹通知，只在 App 开着时交给它 */
    private fun message(accounts: List<String>, payload: String): String? = call(
        request(accounts).setPushType("MESSAGE").setTitle("ONE").setBody(payload),
    )

    private fun request(accounts: List<String>) = PushRequest()
        .setAppKey(props.emas.appKey)
        .setDeviceType("ANDROID")
        .setTarget("ACCOUNT")
        .setTargetValue(accounts.joinToString(","))

    /** 调一次接口。没配 AccessKey、被阿里云拒了、网络不通都返回 null（原因记在日志里），不往上抛 */
    private fun call(request: PushRequest): String? {
        val api = client ?: return null
        return try {
            api.push(request).body.messageId
        } catch (e: TeaException) {
            // 最常见的是这个账号一台设备都没绑（老版本 App、或者新版还没在这台设备上登录过）：不算故障，只记一行
            log.info("EMAS 推送没受理：code={} {}", e.code, e.message)
            null
        } catch (e: Exception) {
            log.warn("EMAS 推送出错：{}", e.toString())
            null
        }
    }

    /** 账号就是成员 id：客户端绑账号用的也是它（安卓 EmasPush.onAccount） */
    private fun account(memberId: Long) = memberId.toString()

    private companion object {
        const val ENDPOINT = "cloudpush.aliyuncs.com"
        const val REGION = "cn-hangzhou"

        /** 一次调用最多带多少个账号（阿里云的上限） */
        const val MAX_TARGETS = 1000

        /** 设备不在线时让阿里云存多久（小时）。上限是 72 */
        const val OFFLINE_HOURS = 72L

        /** App 里「消息通知」那条渠道的 id */
        const val NOTIFICATION_CHANNEL = "notice"

        /** App 里接厂商通道通知点击的中转页（安卓 PushPopupActivity）。类名要和 App 的清单里登记的一样 */
        const val POPUP_ACTIVITY = "com.lensen.one.push.PushPopupActivity"
    }
}
