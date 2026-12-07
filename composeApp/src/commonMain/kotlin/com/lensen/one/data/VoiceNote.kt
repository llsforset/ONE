package com.lensen.one.data

/** 录好的一段语音：文件的字节 + 有多少秒 */
class RecordedVoice(val bytes: ByteArray, val seconds: Int)

/**
 * 聊天的录音：按住说话时用。安卓走系统的录音（AAC，存成 m4a）；
 * 桌面和 Web 没做录音，[start] 会抛异常
 */
expect class VoiceRecorder() {
    /** 录到上限（60 秒）了：平台在主线程回调，调用方按「松手」处理 */
    var onMax: (() -> Unit)?

    /** 开始录音。没有麦克风权限、设备不支持都会抛异常，消息是给人看的 */
    fun start()

    /** 不录了，这段丢掉 */
    fun cancel()

    /** 录完了，返回这段语音；没在录、或者没录到东西返回 null */
    fun stop(): RecordedVoice?
}

/**
 * 放一段聊天语音。安卓走系统的播放器；桌面和 Web 没做，[play] 直接当作放完
 */
expect class VoicePlayer() {
    /** 放一段语音；放完、出错、被 [stop] 打断，都会在主线程调一次 onEnd */
    fun play(bytes: ByteArray, onEnd: () -> Unit)

    /** 不放了（放完之后再调没有影响） */
    fun stop()
}

/** 现在有没有麦克风权限 */
expect fun hasMicPermission(): Boolean

/** 拿到一个函数：调用它就弹系统的权限框，用户的选择走 onResult（桌面和 Web 直接回 false） */
@androidx.compose.runtime.Composable
expect fun rememberMicPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit
