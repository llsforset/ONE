package com.lensen.one.data

import java.util.concurrent.ConcurrentHashMap

/** 桌面端内存实现（V1 仅 Android 发布），所有 TokenStore 实例共享同一份状态 */
actual class TokenStore actual constructor() {

    private val store = AccountStore({ accountsRaw }, { accountsRaw = it }, { null }, { })

    actual fun read(): StoredSession? = store.read()
    actual fun write(session: StoredSession) = store.write(session)
    actual fun clear() = store.clear()
    actual fun clearAll() = store.clearAll()
    actual fun clearAccount(key: String) = store.clearAccount(key)
    actual fun accounts(): List<SavedAccount> = store.accounts()
    actual fun account(key: String): SavedAccount? = store.account(key)
    actual fun currentAccountKey(): String? = store.currentKey()
    actual fun openSession(session: StoredSession, username: String): SavedAccount = store.open(session, username)
    actual fun switchAccount(key: String): SavedAccount? = store.switchTo(key)
    actual fun updateAccount(member: MemberInfo) = store.updateMember(member)
    actual fun touchAccount() = store.touch()
    actual fun updateTokens(key: String, session: StoredSession) = store.updateTokens(key, session)
    actual fun updateTokensIfMatches(key: String, oldRefreshToken: String, session: StoredSession): Boolean =
        store.updateTokensIfMatches(key, oldRefreshToken, session)

    actual fun readThemeMode(): String? = themeMode
    actual fun writeThemeMode(mode: String) { themeMode = mode }
    actual fun readFontScale(): Float? = fontScale
    actual fun writeFontScale(scale: Float) { fontScale = scale }
    actual fun readChatFontScale(): Float? = chatFontScale
    actual fun writeChatFontScale(scale: Float?) { chatFontScale = scale }
    actual fun readExpenseView(): Boolean = expenseView
    actual fun writeExpenseView(on: Boolean) { expenseView = on }
    actual fun readIgnoredUpdateVersion(): Int? = ignoredUpdate
    actual fun writeIgnoredUpdateVersion(versionCode: Int?) { ignoredUpdate = versionCode }
    actual fun readLockPin(): String? = lockPin
    actual fun writeLockPin(hash: String?) { lockPin = hash }
    actual fun readDecoyPin(): String? = decoyPin
    actual fun writeDecoyPin(hash: String?) { decoyPin = hash }
    actual fun readBioUnlock(): Boolean = bioUnlock
    actual fun writeBioUnlock(enabled: Boolean) { bioUnlock = enabled }
    actual fun readDecoySeed(): Long? = decoySeed
    actual fun writeDecoySeed(seed: Long) { decoySeed = seed }
    actual fun readLockFailures(): Int = lockFailures
    actual fun writeLockFailures(count: Int) { lockFailures = count }
    actual fun readLockUntilEpochMs(): Long = lockUntilEpochMs
    actual fun writeLockUntilEpochMs(untilMs: Long) { lockUntilEpochMs = untilMs }
    actual fun readLastVersionCode(): Int? = lastVersion
    actual fun writeLastVersionCode(code: Int) { lastVersion = code }
    actual fun readReviewSeenId(accountKey: String): Long? = reviewSeen[accountKey]
    actual fun writeReviewSeenId(accountKey: String, id: Long) { reviewSeen[accountKey] = id }

    companion object {
        @Volatile private var accountsRaw: String? = null
        @Volatile private var themeMode: String? = null
        @Volatile private var fontScale: Float? = null
        @Volatile private var chatFontScale: Float? = null
        @Volatile private var expenseView = false
        @Volatile private var lockPin: String? = null
        @Volatile private var decoyPin: String? = null
        @Volatile private var bioUnlock = false
        @Volatile private var decoySeed: Long? = null
        @Volatile private var lockFailures = 0
        @Volatile private var lockUntilEpochMs = 0L
        @Volatile private var lastVersion: Int? = null
        @Volatile private var ignoredUpdate: Int? = null
        private val reviewSeen = ConcurrentHashMap<String, Long>()
    }
}
