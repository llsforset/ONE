package com.lensen.one.data

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import java.io.File

/** 录音最长多少毫秒：到了系统自己停，再通过 onMax 告诉界面 */
private const val MAX_MS = 60_000

@Suppress("DEPRECATION") // MediaRecorder 从 API 31 起标了弃用，但各版本都还能用，minSdk 24
actual class VoiceRecorder {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private val main = Handler(Looper.getMainLooper())

    actual var onMax: (() -> Unit)? = null

    actual fun start() {
        val context = TokenStore.applicationContext
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw IllegalStateException("没有麦克风权限，不能发语音")
        }
        cancel()
        val target = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        val r = MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            // 人声：单声道、16k 采样、32kbps，一分钟 200 多 KB
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(32_000)
            r.setMaxDuration(MAX_MS)
            r.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) main.post { onMax?.invoke() }
            }
            r.setOutputFile(target.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            runCatching { r.release() }
            target.delete()
            throw IllegalStateException("录音没有启动，再试一次")
        }
        recorder = r
        file = target
        startedAt = System.currentTimeMillis()
    }

    actual fun cancel() {
        val r = recorder
        recorder = null
        if (r != null) {
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        file?.delete()
        file = null
    }

    actual fun stop(): RecordedVoice? {
        val r = recorder ?: return null
        val target = file
        recorder = null
        file = null
        // 时长按实际经过的时间算（录满 60 秒时系统已经自己停了，文件里没有可信的时长）
        val seconds = ((System.currentTimeMillis() - startedAt) / 1000L).toInt()
        try {
            r.stop()
        } catch (_: RuntimeException) {
            // 几乎没录到数据就停，或者录满后系统已经停过：stop 会抛，下面按文件里有没有东西判断
        }
        runCatching { r.release() }
        val bytes = try {
            target?.takeIf { it.length() > 0 }?.readBytes()
        } catch (_: Exception) {
            null
        } finally {
            target?.delete()
        }
        return bytes?.let { RecordedVoice(it, seconds) }
    }
}

actual class VoicePlayer {
    private var player: MediaPlayer? = null
    private var playingFile: File? = null
    private var onEnd: (() -> Unit)? = null

    actual fun play(bytes: ByteArray, onEnd: () -> Unit) {
        stop()
        val target = File(TokenStore.applicationContext.cacheDir, "play_${System.currentTimeMillis()}.m4a")
        this.onEnd = onEnd
        val p = MediaPlayer()
        try {
            target.writeBytes(bytes)
            playingFile = target
            p.setDataSource(target.absolutePath)
            p.setOnCompletionListener { finished() }
            p.setOnErrorListener { _, _, _ ->
                finished()
                true
            }
            p.prepare()
            p.start()
            player = p
        } catch (e: Exception) {
            runCatching { p.release() }
            finished()
        }
    }

    actual fun stop() = finished()

    /** 收尾：放开着的那条（只会调一次），再把临时文件删掉 */
    private fun finished() {
        val callback = onEnd
        onEnd = null
        player?.let { p ->
            player = null
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        playingFile?.delete()
        playingFile = null
        callback?.invoke()
    }
}

actual fun hasMicPermission(): Boolean =
    ContextCompat.checkSelfPermission(TokenStore.applicationContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
actual fun rememberMicPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> onResult(granted) }
    return { launcher.launch(Manifest.permission.RECORD_AUDIO) }
}
