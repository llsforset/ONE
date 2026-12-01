package com.lensen.one.data

/** Web 端内存实现（V1 仅 Android 端发布） */
actual class TokenStore actual constructor() {

    private var session: StoredSession? = null

    actual fun read(): StoredSession? = session

    actual fun write(session: StoredSession) {
        this.session = session
    }

    actual fun clear() {
        session = null
    }
}
