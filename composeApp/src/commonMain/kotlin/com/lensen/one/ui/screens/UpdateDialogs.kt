package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApkInstaller
import com.lensen.one.data.InstallMode
import com.lensen.one.data.UpdateProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 「发现新版本」的弹窗。「我」页点「检查更新」和打开 App 时的自动提醒共用这一份。
 * - 自动对比目标包名与签名指纹：仅在非覆盖更新（新包名 / 换正式签名）时展示「会安装新应用、请删除旧应用」提示。
 * - 点击「下载并安装」后直接在弹窗内即时展示连接 / 下载进度条（百分比与 MB）/ 校验 / 调起安装状态，并支持取消或失败重试。
 */
@Composable
fun UpdateDialog(
    versionName: String,
    downloadUrl: String,
    expectedSha256: String?,
    targetPackageName: String? = null,
    targetSigningSha256: String? = null,
    /** 收起来（点取消或窗口外面），下次还会弹；不给的话点窗口外面没反应 */
    onLater: (() -> Unit)?,
    /** 这个版本不再提醒；不给就不显示这个按钮 */
    onIgnore: (() -> Unit)? = null,
    /** 「关掉」那个按钮上的字；null = 不放这个按钮，只能点窗口外面收起来 */
    laterLabel: String? = "取消",
    /** 调起系统安装器或浏览器后的提示 */
    onDone: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val mode = remember(targetPackageName, targetSigningSha256) {
        ApkInstaller.installModeFor(targetPackageName, targetSigningSha256)
    }
    var progress by remember { mutableStateOf<UpdateProgress?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val busy = progress != null

    DisposableEffect(Unit) {
        onDispose { job?.cancel() }
    }

    fun startDownload() {
        if (busy) return
        error = null
        if (mode == InstallMode.NEW_SIGNATURE) {
            runCatching { ApkInstaller.openInBrowser(downloadUrl) }
                .onSuccess {
                    onLater?.invoke()
                    onDone("已打开浏览器下载；下载完成后请先卸载旧应用，再安装新应用")
                }
                .onFailure { e ->
                    error = e.message ?: "无法打开浏览器，请手动访问下载地址"
                }
            return
        }
        progress = UpdateProgress.Connecting
        job = scope.launch {
            val active = coroutineContext[Job]
            try {
                ApkInstaller.downloadAndInstall(
                    url = downloadUrl,
                    expectedSha256 = expectedSha256,
                    expectedPackageName = targetPackageName,
                    expectedSigningSha256 = targetSigningSha256,
                    onProgress = { if (active?.isActive == true && job === active) progress = it },
                )
                progress = null
                job = null
                onLater?.invoke()
                onDone(
                    if (mode == InstallMode.NEW_PACKAGE) "下载完成，请确认安装新应用，安装完成后请删除旧应用"
                    else "下载完成，请在系统弹窗中确认安装"
                )
            } catch (e: CancellationException) {
                progress = null
                job = null
                throw e
            } catch (e: Exception) {
                progress = null
                job = null
                error = e.message ?: "下载失败，请稍后重试"
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onLater?.invoke() },
        title = { Text("发现新版本 v$versionName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val p = progress
                if (p != null) {
                    Text(progressLabel(p), style = MaterialTheme.typography.bodyMedium)
                    if (p is UpdateProgress.Downloading && p.totalBytes > 0L) {
                        val fraction = (p.bytesRead.toFloat() / p.totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                } else {
                    when (mode) {
                        InstallMode.OVERWRITE -> {
                            Text("将下载安装包并覆盖安装，现有数据不受影响。安装时如系统提示，请允许「安装未知应用」。")
                        }
                        InstallMode.NEW_PACKAGE -> {
                            Text(
                                "本次升级会安装新应用，安装完成后请手动删除旧应用，旧版本将不再维护。",
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text("安装时如系统提示，请允许「安装未知应用」。")
                        }
                        InstallMode.NEW_SIGNATURE -> {
                            Text(
                                "本次升级会安装新应用（已更换正式签名，无法直接覆盖），请先在浏览器下载安装包，再卸载旧应用后安装新应用，旧版本将不再维护。",
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text("云端数据不受影响，安装后重新登录即可。")
                        }
                    }
                    error?.let { msg ->
                        Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            val label = when (progress) {
                UpdateProgress.Connecting -> "连接中…"
                is UpdateProgress.Downloading -> "下载中…"
                UpdateProgress.Verifying -> "校验中…"
                UpdateProgress.Launching -> "正在安装…"
                null -> when {
                    mode == InstallMode.NEW_SIGNATURE -> "浏览器下载"
                    error != null -> "重试"
                    else -> "下载并安装"
                }
            }
            TextButton(onClick = ::startDownload, enabled = !busy) { Text(label) }
        },
        dismissButton = {
            if (busy) {
                TextButton(onClick = {
                    job?.cancel()
                    job = null
                    progress = null
                }) { Text("取消下载") }
            } else {
                Row {
                    // 「不再弹出」放最左边、颜色淡一些：它是关掉提醒的，别让人顺手点到
                    if (onIgnore != null) {
                        TextButton(onClick = onIgnore) {
                            Text("不再弹出", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (onLater != null && laterLabel != null) {
                        TextButton(onClick = onLater) { Text(laterLabel) }
                    }
                }
            }
        },
    )
}

private fun progressLabel(p: UpdateProgress): String = when (p) {
    UpdateProgress.Connecting -> "正在连接服务器…"
    is UpdateProgress.Downloading -> if (p.totalBytes > 0L) {
        val pct = ((p.bytesRead * 100L) / p.totalBytes).coerceIn(0L, 100L)
        "正在下载… $pct%（${formatMb(p.bytesRead)} / ${formatMb(p.totalBytes)} MB）"
    } else {
        "正在下载… ${formatMb(p.bytesRead)} MB"
    }
    UpdateProgress.Verifying -> "下载完成，正在校验安装包…"
    UpdateProgress.Launching -> "校验通过，正在打开系统安装程序…"
}

private fun formatMb(bytes: Long): String {
    val tenths = (bytes.coerceAtLeast(0L) * 10L) / (1024L * 1024L)
    return "${tenths / 10}.${tenths % 10}"
}
