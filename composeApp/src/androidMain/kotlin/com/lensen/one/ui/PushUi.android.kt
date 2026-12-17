package com.lensen.one.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.lensen.one.data.PushManager
import com.lensen.one.data.TokenStore

private const val PREFS = "one_push"
private const val KEY_PERMISSION_ASKED = "notificationPermissionAsked"

private fun notificationsEnabled(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()

/** 省电策略不管这个 App（用户在系统里把它设成了「不受限制」） */
private fun ignoringBatteryOptimizations(context: Context): Boolean =
    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
        ?.isIgnoringBatteryOptimizations(context.packageName) ?: true

/** 权限只问一次：拒绝过就不再弹（系统本身也不允许反复问），入口改放到设置页 */
@Composable
actual fun NotificationPermissionRequest() {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // 常驻的连接通知是服务启动时就发的，那时权限还没给、被系统丢了：给了就让它再发一次
        if (granted) PushManager.onLoggedIn(null)
    }
    LaunchedEffect(Unit) {
        // 安卓 13 以前装上就能发通知，没有这个权限可问
        if (Build.VERSION.SDK_INT < 33 || notificationsEnabled(context)) return@LaunchedEffect
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PERMISSION_ASKED, false)) return@LaunchedEffect
        prefs.edit().putBoolean(KEY_PERMISSION_ASKED, true).apply()
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * 「我 → 通知与后台连接」里：有需要用户处理的情况才显示（都正常时什么都不画，调用方自己显示「都正常」）。
 * - 系统通知被关掉（拒绝过权限、或在系统设置里关的）：一行「去开启」
 * - 省电策略还管着这个 App：一行「设为不受限制」——长连接靠前台服务维持，
 *   被省电策略在后台清掉的话就收不到通知
 */
@Composable
actual fun NotificationSettingItem(onChanged: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(notificationsEnabled(context)) }
    var unrestricted by remember { mutableStateOf(ignoringBatteryOptimizations(context)) }
    // 从系统设置页回来时刷新（用启动设置页的回调，不依赖生命周期 API）
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        enabled = notificationsEnabled(context)
        unrestricted = ignoringBatteryOptimizations(context)
        onChanged()
    }
    if (enabled && unrestricted) return

    Column(Modifier.fillMaxWidth()) {
        if (!enabled) {
            SettingRow(
                title = "系统通知",
                text = "没开启。新消息、还款提醒不会弹出通知，点这里去开启",
                warn = true,
            ) {
                runCatching {
                    val intent = if (Build.VERSION.SDK_INT >= 26) {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    } else {
                        Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                            .putExtra("app_package", context.packageName)
                            .putExtra("app_uid", context.applicationInfo.uid)
                    }
                    opener.launch(intent)
                }.onFailure {
                    runCatching {
                        opener.launch(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(Uri.parse("package:${context.packageName}")),
                        )
                    }
                }
            }
        }
        if (!unrestricted) {
            SettingRow(
                title = "后台保持连接",
                text = "省电策略可能在后台清理 ONE，那段时间收不到通知。点这里把 ONE 设为「不受限制」",
                warn = false,
            ) {
                runCatching {
                    opener.launch(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                            .setData(Uri.parse("package:${context.packageName}")),
                    )
                }.onFailure {
                    // 个别系统没有这个弹窗：退回到省电设置列表页
                    runCatching { opener.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }
        }
    }
}

actual fun notificationIssue(): String? {
    // Application 还没初始化这类情况一律当作「没问题」
    return runCatching {
        val context = TokenStore.applicationContext
        when {
            !notificationsEnabled(context) -> "系统通知没开启，收不到提醒"
            !ignoringBatteryOptimizations(context) -> "省电策略可能清理后台的 ONE"
            else -> null
        }
    }.getOrNull()
}

@Composable
private fun SettingRow(title: String, text: String, warn: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
    }
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}
