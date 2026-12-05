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
}
