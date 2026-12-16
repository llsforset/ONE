package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

actual class TokenStore actual constructor() {

    private val prefs: SharedPreferences =
        applicationContext.getSharedPreferences("one_session", Context.MODE_PRIVATE)

    // 会话 JSON 使用 Android Keystore AES-256-GCM 透明加密落盘（前缀 enc1:）；
    // 升级后首次读取老版本明文 JSON 会无缝兼容，并在下次写入时自动升级为密文（不丢现有登录态）。
    private val store = AccountStore(
        load = { prefs.getString(KEY_ACCOUNTS, null)?.let(SessionCipher::decrypt) },
        save = { text -> prefs.edit().putString(KEY_ACCOUNTS, SessionCipher.encrypt(text)).apply() },
        legacy = {
            val access = prefs.getString(KEY_ACCESS, null)
            val refresh = prefs.getString(KEY_REFRESH, null)
            val baseUrl = prefs.getString(KEY_BASE_URL, null)
            if (access == null || refresh == null || baseUrl == null) null else StoredSession(access, refresh, baseUrl)
        },
        clearLegacy = { prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_BASE_URL).apply() },
    )

    actual fun read(): StoredSession? = store.read()

    actual fun write(session: StoredSession) = store.write(session)

    /** 只去掉当前账号；深色模式等本机偏好、登录过的别的账号都保留 */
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

    actual fun readThemeMode(): String? {
        prefs.getString(KEY_THEME, null)?.let { return it }
        // 旧版只存过「深色模式」开关：动过开关的沿用当时的取值，没动过的跟随系统
        if (prefs.contains(KEY_DARK_LEGACY)) return if (prefs.getBoolean(KEY_DARK_LEGACY, false)) "DARK" else "LIGHT"
        return null
    }

    actual fun writeThemeMode(mode: String) {
        prefs.edit().putString(KEY_THEME, mode).remove(KEY_DARK_LEGACY).apply()
    }

    actual fun readFontScale(): Float? =
        if (prefs.contains(KEY_FONT_SCALE)) prefs.getFloat(KEY_FONT_SCALE, 1f) else null

    actual fun writeFontScale(scale: Float) {
        prefs.edit().putFloat(KEY_FONT_SCALE, scale).apply()
    }

    actual fun readChatFontScale(): Float? =
        if (prefs.contains(KEY_CHAT_FONT_SCALE)) prefs.getFloat(KEY_CHAT_FONT_SCALE, 1f) else null

    // 传 null = 改回跟随全局：把这一项删掉
    actual fun writeChatFontScale(scale: Float?) =
        prefs.edit().apply { if (scale == null) remove(KEY_CHAT_FONT_SCALE) else putFloat(KEY_CHAT_FONT_SCALE, scale) }.apply()

    actual fun readExpenseView(): Boolean = prefs.getBoolean(KEY_EXPENSE_VIEW, false)

    actual fun writeExpenseView(on: Boolean) = prefs.edit().putBoolean(KEY_EXPENSE_VIEW, on).apply()

    actual fun readIgnoredUpdateVersion(): Int? =
        if (prefs.contains(KEY_IGNORED_UPDATE)) prefs.getInt(KEY_IGNORED_UPDATE, 0) else null

    actual fun writeIgnoredUpdateVersion(versionCode: Int?) =
        prefs.edit().apply { if (versionCode == null) remove(KEY_IGNORED_UPDATE) else putInt(KEY_IGNORED_UPDATE, versionCode) }.apply()

    actual fun readLockPin(): String? = prefs.getString(KEY_LOCK_PIN, null)

    actual fun writeLockPin(hash: String?) = prefs.edit().putString(KEY_LOCK_PIN, hash).apply()

    actual fun readDecoyPin(): String? = prefs.getString(KEY_DECOY_PIN, null)

    actual fun writeDecoyPin(hash: String?) = prefs.edit().putString(KEY_DECOY_PIN, hash).apply()

    actual fun readBioUnlock(): Boolean = prefs.getBoolean(KEY_BIO_UNLOCK, false)

    actual fun writeBioUnlock(enabled: Boolean) = prefs.edit().putBoolean(KEY_BIO_UNLOCK, enabled).apply()

    actual fun readDecoySeed(): Long? = if (prefs.contains(KEY_DECOY_SEED)) prefs.getLong(KEY_DECOY_SEED, 0L) else null

    actual fun writeDecoySeed(seed: Long) = prefs.edit().putLong(KEY_DECOY_SEED, seed).apply()

    actual fun readLockFailures(): Int = prefs.getInt(KEY_LOCK_FAILURES, 0)

    actual fun writeLockFailures(count: Int) = prefs.edit().putInt(KEY_LOCK_FAILURES, count).apply()

    actual fun readLockUntilEpochMs(): Long = prefs.getLong(KEY_LOCK_UNTIL, 0L)

    actual fun writeLockUntilEpochMs(untilMs: Long) = prefs.edit().putLong(KEY_LOCK_UNTIL, untilMs).apply()

    actual fun readLastVersionCode(): Int? =
        if (prefs.contains(KEY_LAST_VERSION)) prefs.getInt(KEY_LAST_VERSION, 0) else null

    actual fun writeLastVersionCode(code: Int) = prefs.edit().putInt(KEY_LAST_VERSION, code).apply()

    actual fun readReviewSeenId(accountKey: String): Long? =
        if (prefs.contains(KEY_REVIEW_SEEN + accountKey)) prefs.getLong(KEY_REVIEW_SEEN + accountKey, 0L) else null

    actual fun writeReviewSeenId(accountKey: String, id: Long) =
        prefs.edit().putLong(KEY_REVIEW_SEEN + accountKey, id).apply()

    companion object {
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_BASE_URL = "baseUrl"
        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_THEME = "themeMode"
        private const val KEY_FONT_SCALE = "fontScale"
        private const val KEY_CHAT_FONT_SCALE = "chatFontScale"
        private const val KEY_EXPENSE_VIEW = "expenseView"
        private const val KEY_DARK_LEGACY = "darkTheme"
        private const val KEY_LOCK_PIN = "lockPin"
        private const val KEY_DECOY_PIN = "decoyPin"
        private const val KEY_BIO_UNLOCK = "bioUnlock"
        private const val KEY_DECOY_SEED = "decoySeed"
        private const val KEY_LOCK_FAILURES = "lockFailures"
        private const val KEY_LOCK_UNTIL = "lockUntil"
        private const val KEY_LAST_VERSION = "lastVersion"
        private const val KEY_IGNORED_UPDATE = "ignoredUpdate"
        private const val KEY_REVIEW_SEEN = "reviewSeen."

        /** Android Application 上下文，由 OneApp / MainActivity 注入 */
        @Volatile
        lateinit var applicationContext: Context
    }
}

/**
 * 基于 Android Keystore 的 AES-256-GCM 会话加解密器：
 * - 密文带 "enc1:" 前缀，明文自动向后兼容（升级不断登录态）
 * - 密钥由系统硬件/TEE 保管，永不离开 Keystore
 */
private object SessionCipher {
    private const val PREFIX = "enc1:"
    private const val ALIAS = "one_session_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun encrypt(plain: String): String = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.encodeToByteArray())
        val combined = ByteArray(iv.size + ct.size)
        iv.copyInto(combined, 0)
        ct.copyInto(combined, iv.size)
        PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrElse {
        // 极端 ROM 的 Keystore 故障时降级保留，不丢失用户登录态
        AppLog.d("store", "encrypt fallback: ${it::class.simpleName}")
        plain
    }

    fun decrypt(raw: String): String? {
        if (!raw.startsWith(PREFIX)) return raw
        return runCatching {
            val combined = Base64.decode(raw.removePrefix(PREFIX), Base64.NO_WRAP)
            if (combined.size <= IV_BYTES) return null
            val iv = combined.copyOfRange(0, IV_BYTES)
            val ct = combined.copyOfRange(IV_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(ct).decodeToString()
        }.getOrElse {
            AppLog.d("store", "decrypt failed: ${it::class.simpleName}")
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return gen.generateKey()
    }
}
