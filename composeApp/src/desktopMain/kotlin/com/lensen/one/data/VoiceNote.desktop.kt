package com.lensen.one.data

import androidx.compose.runtime.Composable

/** 桌面、Web 没做录音和播放：按住说话会提示不支持，放语音当作放完 */
actual class VoiceRecorder {
    actual var onMax: (() -> Unit)? = null

    actual fun start(): Unit = throw IllegalStateException("这台设备上还不能发语音")

    actual fun cancel() = Unit

    actual fun stop(): RecordedVoice? = null
}

actual class VoicePlayer {
    actual fun play(bytes: ByteArray, onEnd: () -> Unit) = onEnd()

    actual fun stop() = Unit
}

actual fun hasMicPermission(): Boolean = false

@Composable
actual fun rememberMicPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit = { onResult(false) }
