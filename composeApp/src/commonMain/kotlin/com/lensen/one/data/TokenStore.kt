package com.lensen.one.data

data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val baseUrl: String,
)

/**
 * 登录态的本机存储：Android 用 SharedPreferences，桌面/Web 为内存实现。
 *
 * 多账号：登录过的账号都存着（见 [AccountStore]），其中一个是「当前账号」。[read] / [write] / [clear] 管的就是当前账号——
 * App 里所有发请求的地方只用这三个，和以前只有一份会话时一样；别的账号在设置里能直接切过来，不用重新登录
 */
expect class TokenStore() {
    /** 当前账号的会话；null = 没有当前账号（从没登录过，或者都退出了） */
    fun read(): StoredSession?

    /** 当前账号换了令牌（续签成功）。没有当前账号时等于一次登录 */
    fun write(session: StoredSession)

    /** 退出登录：只去掉当前这个账号，登录过的别的账号还在 */
    fun clear()

    /** 清空所有已保存账号（忘记解锁密码重置时用） */
    fun clearAll()

    /** 移除指定账号（仅移除该 key，绝不误清用户刚切换的新账号） */
    fun clearAccount(key: String)

    // ---------- 多账号 ----------

    /** 登录过的账号，最近用的在前 */
    fun accounts(): List<SavedAccount>

    /** 按 key 查账号 */
    fun account(key: String): SavedAccount?

    /** 现在用的是哪个账号（[SavedAccount.key]）；null = 没有当前账号 */
    fun currentAccountKey(): String?

    /** 登录 / 添加账号：它成为当前账号 */
    fun openSession(session: StoredSession, username: String): SavedAccount

    /** 切到另一个登录过的账号。当前这个原样留着，随时能切回来 */
    fun switchAccount(key: String): SavedAccount?

    /** 「我是谁」回来了：把资料记到当前账号上 */
    fun updateAccount(member: MemberInfo)

    /** 刚用过当前账号：账号列表按最近用的排 */
    fun touchAccount()

    /** 替某个账号换令牌（当前账号走 [write]，这里给别的账号用） */
    fun updateTokens(key: String, session: StoredSession)

    /** CAS 更新指定账号令牌 */
    fun updateTokensIfMatches(key: String, oldRefreshToken: String, session: StoredSession): Boolean
    /** 主题模式：SYSTEM=跟随系统 / LIGHT / DARK；null = 没设置过（按跟随系统） */
    fun readThemeMode(): String?
    fun writeThemeMode(mode: String)
    /** 字体大小（本机偏好）：1 = 默认；null = 没调过 */
    fun readFontScale(): Float?
    fun writeFontScale(scale: Float)
    /** 聊天界面单独的字体大小（见 FontScale）：设了就优先于全局的；null = 跟随全局 */
    fun readChatFontScale(): Float?
    fun writeChatFontScale(scale: Float?)

    /**
     * 这台设备上最后一次停在哪种视图（日历页上那个悬浮按钮切的）：true = 报销视图，false / 没切过 = 账目视图。
     * 只对有账目视图的账号有用（管理员，和被管理员打开过账目视图的成员）；只有报销视图的账号不看它
     */
    fun readExpenseView(): Boolean
    fun writeExpenseView(on: Boolean)

    // ---------- 应用锁（见 ui/AppLock.kt）。密码存的都是加盐哈希（PinHash），不存明文 ----------

    /** 解锁密码的哈希；null = 还没设置（第一次打开会要求设置） */
    fun readLockPin(): String?
    fun writeLockPin(hash: String?)

    /** 保护密码的哈希：解锁页输入它进的是假界面；null = 没设置 */
    fun readDecoyPin(): String?
    fun writeDecoyPin(hash: String?)

    /** 指纹 / 面容解锁开着没有（开着也不能进假界面） */
    fun readBioUnlock(): Boolean
    fun writeBioUnlock(enabled: Boolean)

    /** 假数据的随机种子：每次进假界面看到的都是同一批数据 */
    fun readDecoySeed(): Long?
    fun writeDecoySeed(seed: Long)

    /** 应用锁连续输错次数与冷却截止时间（持久化，防止杀进程重置绕过） */
    fun readLockFailures(): Int
    fun writeLockFailures(count: Int)
    fun readLockUntilEpochMs(): Long
    fun writeLockUntilEpochMs(untilMs: Long)

    /** 上次打开时 App 的版本号：装了新版第一次打开时弹更新公告；null = 这个版本之前还没记过 */
    fun readLastVersionCode(): Int?
    fun writeLastVersionCode(code: Int)

    /** 打开 App 时「有新版本」的提醒，点过「不再弹出」的那个版本号（versionCode）；换了一个新版本会再弹。null = 没忽略过 */
    fun readIgnoredUpdateVersion(): Int?
    fun writeIgnoredUpdateVersion(versionCode: Int?)

    /**
     * 管理员在「审核」页的红点记到哪儿了：上一次打开「审核」页的待审核时，里面最大的一条的 id。
     * 比它新的待审核才算没看过、才出红点，看过一眼就消。按账号各记各的（[accountKey]）；null = 这个账号还没打开过
     */
    fun readReviewSeenId(accountKey: String): Long?
    fun writeReviewSeenId(accountKey: String, id: Long)
}
