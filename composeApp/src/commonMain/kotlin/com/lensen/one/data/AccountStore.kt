package com.lensen.one.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.time.Clock

/** 登录过的一个账号：各带各的令牌，在设置里可以直接切过来，不用重新登录 */
@Serializable
data class SavedAccount(
    /** 本机的唯一标识（建这一条的时候随机取的） */
    val key: String,
    val baseUrl: String,
    /** 登录名 */
    val username: String,
    val accessToken: String,
    val refreshToken: String,
    /** 上一次换到新令牌是什么时候（毫秒）。续签令牌 7 天不用会过期，太久没换的要替它续一下（见 ApiClient.keepOtherAccountsAlive） */
    val refreshedAt: Long,
    /** 上一次用它是什么时候（毫秒）：账号列表按它排，最近用的在前 */
    val usedAt: Long,
    /** 账号的资料；还没拿到「我是谁」的时候是空的 */
    val member: MemberInfo? = null,
) {
    val session: StoredSession get() = StoredSession(accessToken, refreshToken, baseUrl)

    /** 列表上显示的名字：还没拿到资料时先显示用户名 */
    val title: String get() = member?.displayName?.takeIf { it.isNotBlank() } ?: username

    /** 用户 ID（资料还没回来时是空的） */
    val chatId: String? get() = member?.chatId

    fun withTokens(session: StoredSession, refreshedAt: Long) =
        copy(accessToken = session.accessToken, refreshToken = session.refreshToken, baseUrl = session.baseUrl, refreshedAt = refreshedAt)
}

/** 存在磁盘上的样子：账号列表 + 当前是哪一个 */
@Serializable
private data class StoredAccounts(val current: String? = null, val accounts: List<SavedAccount> = emptyList())

/**
 * 多账号的登录态。登录过的账号都存着（各带各的令牌），其中一个是「当前账号」：
 * TokenStore 的 read / write / clear 管的就是当前账号；其余的在设置里可以直接切过来，不用重新登录；
 * 只有主动「退出登录」才把当前这个去掉。
 *
 * 存储就是一个 JSON 字符串，每次操作都是「读出来、改、写回去」，全部放在临界区里（见 [withAccountLock]）：
 * 界面线程和长连接服务各有各的 TokenStore，不加锁的话两边的「读改写」会互相盖掉——
 * 丢了刚换到的续签令牌，下次再拿旧的来续，服务端会当成令牌被盗，把这个账号的登录全部吊销
 */
class AccountStore(
    /** 读出存的 JSON；null = 还没存过 */
    private val load: () -> String?,
    /** 写回去 */
    private val save: (String) -> Unit,
    /** 旧版只存过一份会话：第一次用的时候把它认成一个账号 */
    private val legacy: () -> StoredSession?,
    private val clearLegacy: () -> Unit,
) {
    private val json = Json { ignoreUnknownKeys = true }
    /** Keystore 瞬态解密失败标志：为 true 时拒绝由后台写回覆盖磁盘密文，仅显式 clearAll() 或新登录解除 */
    private var readCorrupt = false

    /** 当前账号的会话；没有当前账号返回 null */
    fun read(): StoredSession? = withAccountLock {
        val state = decoded()
        state.accounts.firstOrNull { it.key == state.current }?.session
    }

    /** 当前账号换了令牌：马上落盘 */
    fun write(session: StoredSession) {
        withAccountLock {
            val state = decoded()
            val key = state.current
            if (key == null) {
                // 没有当前账号却被写进了会话：当成一次登录
                openLocked(session, "")
            } else {
                val now = now()
                save(state.copy(accounts = state.accounts.map { if (it.key == key) it.withTokens(session, now) else it }))
            }
        }
    }

    /** 退出登录：只去掉当前这个账号，登录过的别的账号还在 */
    fun clear() = withAccountLock {
        val state = decoded()
        save(state.copy(current = null, accounts = state.accounts.filterNot { it.key == state.current }))
    }

    /** 忘记密码清空本机所有已保存账号 */
    fun clearAll() = withAccountLock {
        readCorrupt = false
        save(StoredAccounts())
    }

    /** 移除指定账号（只删 key 对应的那条，不影响用户刚切到的其他账号） */
    fun clearAccount(key: String) = withAccountLock {
        val state = decoded()
        val nextCurrent = if (state.current == key) null else state.current
        save(state.copy(current = nextCurrent, accounts = state.accounts.filterNot { it.key == key }))
    }

    /** 按 key 查账号（含令牌） */
    fun account(key: String): SavedAccount? = withAccountLock {
        decoded().accounts.firstOrNull { it.key == key }
    }

    /** 登录过的账号，最近用的在前 */
    fun accounts(): List<SavedAccount> = withAccountLock { decoded().accounts.sortedByDescending { it.usedAt } }

    fun currentKey(): String? = withAccountLock { decoded().current }

    /** 登录 / 添加账号：它成为当前账号。同一个服务器上的同一个用户名之前登录过的话，沿用那一条 */
    fun open(session: StoredSession, username: String): SavedAccount = withAccountLock { openLocked(session, username) }

    private fun openLocked(session: StoredSession, username: String): SavedAccount {
        val state = decoded()
        readCorrupt = false
        val name = username.trim()
        val at = now()
        val same = state.accounts.firstOrNull {
            name.isNotEmpty() && it.username.equals(name, ignoreCase = true) && it.baseUrl.trimEnd('/') == session.baseUrl.trimEnd('/')
        }
        val account = (same ?: SavedAccount(newKey(), session.baseUrl, name, session.accessToken, session.refreshToken, at, at))
            .withTokens(session, at)
            .copy(usedAt = at, username = name.ifEmpty { same?.username.orEmpty() })
        save(state.copy(current = account.key, accounts = listOf(account) + state.accounts.filterNot { it.key == account.key }))
        return account
    }

    /** 切到另一个账号：它成为当前账号。当前这个原样留着（令牌都在），随时能切回来 */
    fun switchTo(key: String): SavedAccount? = withAccountLock {
        val state = decoded()
        val target = state.accounts.firstOrNull { it.key == key } ?: return@withAccountLock null
        val used = target.copy(usedAt = now())
        save(state.copy(current = key, accounts = state.accounts.map { if (it.key == key) used else it }))
        used
    }

    /** 「我是谁」回来了：把资料记到当前账号上（列表上显示昵称、用户 ID 用）。没变就不写 */
    fun updateMember(member: MemberInfo) = withAccountLock {
        val state = decoded()
        val current = state.accounts.firstOrNull { it.key == state.current } ?: return@withAccountLock
        if (current.member == member && current.username == member.username) return@withAccountLock
        save(state.copy(accounts = state.accounts.map { if (it.key == current.key) it.copy(member = member, username = member.username) else it }))
    }

    /** 刚用过当前账号（打开 App 的时候）：账号列表按最近用的排。一会儿之内用过的不再写 */
    fun touch() = withAccountLock {
        val state = decoded()
        val current = state.accounts.firstOrNull { it.key == state.current } ?: return@withAccountLock
        val now = now()
        if (now - current.usedAt < TOUCH_EVERY_MS) return@withAccountLock
        save(state.copy(accounts = state.accounts.map { if (it.key == current.key) it.copy(usedAt = now) else it }))
    }

    /** 替某个账号换令牌（当前账号走 [write]，这里给别的账号用） */
    fun updateTokens(key: String, session: StoredSession) = withAccountLock {
        val state = decoded()
        val now = now()
        save(state.copy(accounts = state.accounts.map { if (it.key == key) it.withTokens(session, now) else it }))
    }

    /** CAS 更新指定账号令牌：仅当该账号仍存在且旧 refreshToken 匹配时写入，避免覆盖新登录态 */
    fun updateTokensIfMatches(key: String, oldRefreshToken: String, session: StoredSession): Boolean = withAccountLock {
        val state = decoded()
        val target = state.accounts.firstOrNull { it.key == key } ?: return@withAccountLock false
        if (target.refreshToken != oldRefreshToken) return@withAccountLock false
        val now = now()
        save(state.copy(accounts = state.accounts.map { if (it.key == key) it.withTokens(session, now) else it }))
        true
    }

    /** 现在存的是什么。第一次用的时候把旧版那一份会话认成一个账号（资料等「我是谁」回来再补上） */
    private fun decoded(): StoredAccounts {
        val raw = load() ?: return migrate() ?: StoredAccounts()
        if (raw == CORRUPT_SENTINEL) {
            readCorrupt = true
            return StoredAccounts()
        }
        val state = runCatching { json.decodeFromString<StoredAccounts>(raw) }.getOrNull() ?: return StoredAccounts()
        readCorrupt = false
        val accounts = state.accounts.map { account ->
            val url = httpsBaseUrl(account.baseUrl)
            if (url == account.baseUrl) account else account.copy(baseUrl = url)
        }
        if (accounts == state.accounts) return state
        val migrated = state.copy(accounts = accounts)
        save(migrated)
        return migrated
    }

    private fun migrate(): StoredAccounts? {
        val old = legacy() ?: return null
        val account = SavedAccount(newKey(), httpsBaseUrl(old.baseUrl), "", old.accessToken, old.refreshToken, 0L, 0L)
        val state = StoredAccounts(account.key, listOf(account))
        save(state)
        clearLegacy()
        return state
    }

    private fun save(state: StoredAccounts) {
        if (readCorrupt) return
        save(json.encodeToString(state))
    }

    private fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun newKey(): String = Random.nextLong().toULong().toString(16)

    internal companion object {
        /** 哨兵值：底层密文解密失败（区别于「尚未存储」null），防止误覆写已有登录态 */
        const val CORRUPT_SENTINEL = "\u0000ONE_DECRYPT_FAILED"
        const val TOUCH_EVERY_MS = 60_000L

        /** 线上曾经用明文 443。换成 IP 证书之后，已登录的账号自动改走 HTTPS，不用重新登录 */
        const val LEGACY_PRODUCTION_URL = "http://47.103.65.160:443"
        const val PRODUCTION_URL = "https://47.103.65.160"

        fun httpsBaseUrl(url: String): String =
            if (url.trimEnd('/') == LEGACY_PRODUCTION_URL) PRODUCTION_URL else url
    }
}

/**
 * 存登录态的临界区。界面线程和长连接服务（各有一个 TokenStore）会同时改它，必须一次只让一个进；
 * 安卓和桌面是真加锁，Web 是单线程的，直接执行
 */
internal expect fun <T> withAccountLock(block: () -> T): T
