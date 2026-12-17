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
import kotlin.concurrent.thread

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
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0L
    private var player: MediaPlayer? = null
    private var playingFile: File? = null
    private var onEnd: (() -> Unit)? = null
    private var prepared = false

    actual fun play(bytes: ByteArray, onEnd: () -> Unit) {
        val prevCallback: (() -> Unit)?
        val prevPlayer: MediaPlayer?
        val prevFile: File?
        val wasPrepared: Boolean
        val gen: Long
        synchronized(lock) {
            prevCallback = this.onEnd
            prevPlayer = this.player
            prevFile = this.playingFile
            wasPrepared = this.prepared
            this.onEnd = onEnd
            this.player = null
            this.playingFile = null
            this.prepared = false
            gen = ++generation
        }
        releaseQuietly(prevPlayer, prevFile, wasPrepared)
        dispatchMain(prevCallback)

        val cacheDir = TokenStore.applicationContext.cacheDir
        // 写临时文件与 MediaPlayer.prepareAsync 都放到后台线程，避免阻塞主线程
        thread(name = "voice-prep", isDaemon = true) {
            val target = File(cacheDir, "play_${System.currentTimeMillis()}_$gen.m4a")
            val p = try {
                target.writeBytes(bytes)
                if (!synchronized(lock) { generation == gen }) {
                    target.delete()
                    return@thread
                }
                MediaPlayer()
            } catch (_: Exception) {
                target.delete()
                finished(expectedGen = gen)
                return@thread
            }
            try {
                p.setDataSource(target.absolutePath)
                p.setOnCompletionListener { finished(expectedGen = gen) }
                p.setOnErrorListener { _, _, _ ->
                    finished(expectedGen = gen)
                    true
                }
                p.setOnPreparedListener { mp ->
                    val shouldStart = synchronized(lock) {
                        if (generation == gen && player === mp) {
                            prepared = true
                            true
                        } else {
                            false
                        }
                    }
                    if (shouldStart) {
                        try {
                            mp.start()
                        } catch (_: Exception) {
                            finished(expectedGen = gen)
                        }
                    } else {
                        runCatching { mp.release() }
                    }
                }
                val attached = synchronized(lock) {
                    if (generation == gen) {
                        player = p
                        playingFile = target
                        p.prepareAsync()
                        true
                    } else {
                        false
                    }
                }
                if (!attached) {
                    runCatching { p.release() }
                    target.delete()
                }
            } catch (_: Exception) {
                val owned = synchronized(lock) { player === p }
                if (!owned) {
                    runCatching { p.release() }
                    target.delete()
                }
                finished(expectedGen = gen)
            }
        }
    }

    actual fun stop() {
        finished(expectedGen = null)
    }

    /** 收尾：放开着的那条（只会调一次），再把临时文件删掉。expectedGen != null 时仅在仍是当前代才生效 */
    private fun finished(expectedGen: Long?) {
        val callback: (() -> Unit)?
        val currentPlayer: MediaPlayer?
        val currentFile: File?
        val wasPrepared: Boolean
        synchronized(lock) {
            if (expectedGen != null && generation != expectedGen) return
            if (expectedGen == null) generation++
            callback = onEnd
            onEnd = null
            currentPlayer = player
            player = null
            currentFile = playingFile
            playingFile = null
            wasPrepared = prepared
            prepared = false
        }
        releaseQuietly(currentPlayer, currentFile, wasPrepared)
        dispatchMain(callback)
    }

    private fun releaseQuietly(p: MediaPlayer?, file: File?, wasPrepared: Boolean) {
        if (p != null) {
            if (wasPrepared) runCatching { p.stop() }
            runCatching { p.release() }
        }
        file?.delete()
    }

    private fun dispatchMain(callback: (() -> Unit)?) {
        if (callback == null) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback()
        } else {
            main.post { callback() }
        }
    }
}

actual fun hasMicPermission(): Boolean =
    ContextCompat.checkSelfPermission(TokenStore.applicationContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
actual fun rememberMicPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> onResult(granted) }
    return { launcher.launch(Manifest.permission.RECORD_AUDIO) }
}
