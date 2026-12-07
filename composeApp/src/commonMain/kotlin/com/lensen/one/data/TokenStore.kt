package com.lensen.one.data

data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val baseUrl: String,
)

/** 会话令牌本地存储：Android 用 SharedPreferences，桌面/Web 为内存实现 */
expect class TokenStore() {
    fun read(): StoredSession?
    fun write(session: StoredSession)
    fun clear()
    /** 主题模式：SYSTEM=跟随系统 / LIGHT / DARK；null = 没设置过（按跟随系统） */
    fun readThemeMode(): String?
    fun writeThemeMode(mode: String)
    /** 字体大小（本机偏好）：1 = 默认；null = 没调过 */
    fun readFontScale(): Float?
    fun writeFontScale(scale: Float)
    /** 聊天界面单独的字体大小（见 FontScale）：设了就优先于全局的；null = 跟随全局 */
    fun readChatFontScale(): Float?
    fun writeChatFontScale(scale: Float?)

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

    /** 上次打开时 App 的版本号：装了新版第一次打开时弹更新公告；null = 这个版本之前还没记过 */
    fun readLastVersionCode(): Int?
    fun writeLastVersionCode(code: Int)

    /** 打开 App 时「有新版本」的提醒，点过「不再弹出」的那个版本号（versionCode）；换了一个新版本会再弹。null = 没忽略过 */
    fun readIgnoredUpdateVersion(): Int?
    fun writeIgnoredUpdateVersion(versionCode: Int?)
}
