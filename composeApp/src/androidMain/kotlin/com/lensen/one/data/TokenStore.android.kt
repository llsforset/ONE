package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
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
    // 升级后首次读取老版本明文 JSON 会无缝兼容并在下次写入时自动升级为密文（不丢现有登录态）。
    // 搭配进程级 raw->plain 缓存（已在 withAccountLock 内串行），避免 Compose 重组期间在主线程重复触发 Keystore Binder IPC。
    private val store = AccountStore(
        load = {
            val raw = prefs.getString(KEY_ACCOUNTS, null)
            if (raw == null) {
                cachedAccountsRaw = null
                cachedAccountsPlain = null
                null
            } else if (raw == cachedAccountsRaw) {
                cachedAccountsPlain
            } else {
                val plain = when (val res = SessionCipher.decryptStrict(raw)) {
                    is DecryptResult.Ok -> res.plain
                    is DecryptResult.Failed -> AccountStore.CORRUPT_SENTINEL
                }
                if (plain != AccountStore.CORRUPT_SENTINEL) {
                    cachedAccountsRaw = raw
                    cachedAccountsPlain = plain
                }
                plain
            }
        },
        save = { text ->
            val encoded = SessionCipher.encryptStrict(text)
            if (encoded != null) {
                cachedAccountsRaw = encoded
                cachedAccountsPlain = text
                val editor = prefs.edit().putString(KEY_ACCOUNTS, encoded)
                // 非主线程（如 401 刷新续签）同步 commit 落盘，防止崩溃丢失刚轮换的 refreshToken
                if (Looper.myLooper() != Looper.getMainLooper()) editor.commit() else editor.apply()
            } else {
                AppLog.d("store", "refused to write plaintext session (Keystore unavailable)")
            }
        },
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

    actual fun readLockPin(): String? = readProtected(KEY_LOCK_PIN)

    actual fun writeLockPin(hash: String?) = writeProtected(KEY_LOCK_PIN, hash)

    actual fun readDecoyPin(): String? = readProtected(KEY_DECOY_PIN)

    actual fun writeDecoyPin(hash: String?) = writeProtected(KEY_DECOY_PIN, hash)

    private fun readProtected(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        return when (val res = SessionCipher.decryptStrict(raw)) {
            is DecryptResult.Ok -> res.plain
            is DecryptResult.Failed -> null
        }
    }

    private fun writeProtected(key: String, value: String?) {
        val editor = prefs.edit()
        if (value == null) {
            editor.remove(key).apply()
            return
        }
        val encoded = SessionCipher.encryptStrict(value) ?: value
        editor.putString(key, encoded).apply()
    }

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

        /** 进程级密文→明文缓存（仅在 AccountStore 的 withAccountLock 临界区内读写） */
        @Volatile private var cachedAccountsRaw: String? = null
        @Volatile private var cachedAccountsPlain: String? = null
    }
}

internal sealed class DecryptResult {
    data class Ok(val plain: String) : DecryptResult()
    data object Failed : DecryptResult()
}

/**
 * 基于 Android Keystore 的 AES-256-GCM 加解密器（TokenStore 与 LocalCache 共用）：
 * - 密文带 "enc1:" 前缀，老明文自动向后兼容（升级不断登录态）
 * - 密钥损坏/失效时删除并重建重试一次；绝不静默降级为明文落盘
 */
internal object SessionCipher {
    private const val PREFIX = "enc1:"
    private const val ALIAS = "one_session_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val keyLock = Any()

    fun encryptStrict(plain: String): String? {
        runCatching { encryptOnce(plain) }.getOrNull()?.let { return it }
        // 首次失败（如密钥被 ROM 失效/损坏）：重建密钥后再试一次
        return runCatching {
            synchronized(keyLock) { deleteKey() }
            encryptOnce(plain)
        }.onFailure {
            AppLog.d("store", "encrypt failed after key rebuild: ${it::class.simpleName}")
        }.getOrNull()
    }

    private fun encryptOnce(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.encodeToByteArray())
        val combined = ByteArray(iv.size + ct.size)
        iv.copyInto(combined, 0)
        ct.copyInto(combined, iv.size)
        return PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decryptStrict(raw: String): DecryptResult {
        if (!raw.startsWith(PREFIX)) return DecryptResult.Ok(raw)
        return runCatching {
            val combined = Base64.decode(raw.removePrefix(PREFIX), Base64.NO_WRAP)
            if (combined.size <= IV_BYTES) return DecryptResult.Failed
            val iv = combined.copyOfRange(0, IV_BYTES)
            val ct = combined.copyOfRange(IV_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            DecryptResult.Ok(cipher.doFinal(ct).decodeToString())
        }.getOrElse {
            AppLog.d("store", "decrypt failed: ${it::class.simpleName}")
            DecryptResult.Failed
        }
    }

    private fun getOrCreateKey(): SecretKey = synchronized(keyLock) {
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
        gen.generateKey()
    }

    private fun deleteKey() {
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        }
    }
}
