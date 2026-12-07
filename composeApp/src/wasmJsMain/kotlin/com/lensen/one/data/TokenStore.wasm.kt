package com.lensen.one.data

/** Web 端内存实现（V1 仅 Android 发布） */
actual class TokenStore actual constructor() {

    private var session: StoredSession? = null
    private var themeMode: String? = null
    private var fontScale: Float? = null

    actual fun read(): StoredSession? = session

    actual fun write(session: StoredSession) {
        this.session = session
    }

    actual fun clear() {
        session = null
    }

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
}
