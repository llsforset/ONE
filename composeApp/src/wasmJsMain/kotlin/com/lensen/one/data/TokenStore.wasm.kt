package com.lensen.one.data

/** Web 端内存实现（V1 仅 Android 发布） */
actual class TokenStore actual constructor() {

    private var themeMode: String? = null
    private var fontScale: Float? = null

    // 会话是一个 JSON（登录过的账号列表 + 当前是哪一个，见 AccountStore），存在下面 companion 的 accountsRaw 里：
    // 同一个进程里各个 TokenStore 共用一份（界面有一份，别处可能又建一份）
    private val store = AccountStore({ accountsRaw }, { accountsRaw = it }, { null }, { })

    actual fun read(): StoredSession? = store.read()

    actual fun write(session: StoredSession) = store.write(session)

    /** 只去掉当前账号；深色模式等本机偏好、登录过的别的账号都保留 */
    actual fun clear() = store.clear()

    actual fun accounts(): List<SavedAccount> = store.accounts()

    actual fun currentAccountKey(): String? = store.currentKey()

    actual fun openSession(session: StoredSession, username: String): SavedAccount = store.open(session, username)

    actual fun switchAccount(key: String): SavedAccount? = store.switchTo(key)

    actual fun updateAccount(member: MemberInfo) = store.updateMember(member)

    actual fun touchAccount() = store.touch()

    actual fun updateTokens(key: String, session: StoredSession) = store.updateTokens(key, session)

    actual fun readThemeMode(): String? = themeMode

    actual fun writeThemeMode(mode: String) {
        themeMode = mode
    }

    actual fun readFontScale(): Float? = fontScale

    actual fun writeFontScale(scale: Float) {
        fontScale = scale
    }

    private var chatFontScale: Float? = null

    actual fun readChatFontScale(): Float? = chatFontScale

    actual fun writeChatFontScale(scale: Float?) {
        chatFontScale = scale
    }

    private var expenseView = false

    actual fun readExpenseView(): Boolean = expenseView

    actual fun writeExpenseView(on: Boolean) {
        expenseView = on
    }

    // 退出登录不会清这些：解锁密码、外观都是这台设备上的设置
    private var lockPin: String? = null
    private var decoyPin: String? = null
    private var bioUnlock = false
    private var decoySeed: Long? = null
    private var lastVersion: Int? = null

    private var ignoredUpdate: Int? = null

    actual fun readIgnoredUpdateVersion(): Int? = ignoredUpdate

    actual fun writeIgnoredUpdateVersion(versionCode: Int?) {
        ignoredUpdate = versionCode
    }

    actual fun readLockPin(): String? = lockPin

    actual fun writeLockPin(hash: String?) {
        lockPin = hash
    }

    actual fun readDecoyPin(): String? = decoyPin

    actual fun writeDecoyPin(hash: String?) {
        decoyPin = hash
    }

    actual fun readBioUnlock(): Boolean = bioUnlock

    actual fun writeBioUnlock(enabled: Boolean) {
        bioUnlock = enabled
    }

    actual fun readDecoySeed(): Long? = decoySeed

    actual fun writeDecoySeed(seed: Long) {
        decoySeed = seed
    }

    actual fun readLastVersionCode(): Int? = lastVersion

    actual fun writeLastVersionCode(code: Int) {
        lastVersion = code
    }

    private val reviewSeen = mutableMapOf<String, Long>()

    actual fun readReviewSeenId(accountKey: String): Long? = reviewSeen[accountKey]

    actual fun writeReviewSeenId(accountKey: String, id: Long) {
        reviewSeen[accountKey] = id
    }

    companion object {
        /** 登录过的账号 + 当前是哪一个（JSON） */
        private var accountsRaw: String? = null
    }
}
