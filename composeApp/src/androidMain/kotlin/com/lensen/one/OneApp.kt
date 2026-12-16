package com.lensen.one

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import com.lensen.one.data.AppLog
import com.lensen.one.data.TokenStore
import com.lensen.one.push.EmasPush
import java.io.File
import kotlin.concurrent.thread

/**
 * 自定义 Application：把全局上下文交给 TokenStore、初始化推送，并在主进程清理历史临时缓存文件。
 * App 的每个进程都会走一遍这里（主进程 + 阿里云 SDK 自己的通道进程），主进程专属逻辑按进程名区分。
 */
class OneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        TokenStore.applicationContext = applicationContext
        AppLog.enabled = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val mainProcess = isMainProcess()
        EmasPush.init(this, isMainProcess = mainProcess)
        if (mainProcess) cleanupStaleTempFiles()
    }

    private fun isMainProcess(): Boolean {
        if (Build.VERSION.SDK_INT >= 28) {
            return getProcessName() == packageName
        }
        val pid = Process.myPid()
        val am = getSystemService(ActivityManager::class.java) ?: return true
        val proc = am.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        return proc == null || proc == packageName
    }

    /** 后台清理历史下载的 APK 安装包和遗留语音临时文件，避免缓存目录无限膨胀或残存敏感录音 */
    private fun cleanupStaleTempFiles() {
        val dir = cacheDir
        thread(name = "one-cache-clean", isDaemon = true) {
            val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
            runCatching {
                File(dir, "apk").listFiles()?.forEach { file ->
                    if (file.isFile && file.lastModified() < cutoff) file.delete()
                }
                dir.listFiles()?.forEach { file ->
                    if (file.isFile &&
                        (file.name.startsWith("voice_") || file.name.startsWith("play_")) &&
                        file.name.endsWith(".m4a") &&
                        file.lastModified() < cutoff
                    ) {
                        file.delete()
                    }
                }
            }
        }
    }
}
