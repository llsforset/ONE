package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * 「发现新版本」的弹窗。「我」页点「检查更新」和打开 App 时的自动提醒共用这一份。
 * 自动提醒多一个「不再弹出」（这个版本不再提醒，出了更新的版本才再弹）；不点它、点窗口外面收起来，下次打开还会弹
 */
@Composable
fun UpdateDialog(
    versionName: String,
    onDownload: () -> Unit,
    /** 收起来（点窗口外面），下次还会弹；不给的话点窗口外面没反应 */
    onLater: (() -> Unit)?,
    /** 这个版本不再提醒；不给就不显示这个按钮 */
    onIgnore: (() -> Unit)? = null,
    /** 「关掉」那个按钮上的字；null = 不放这个按钮，只能点窗口外面收起来 */
    laterLabel: String? = "取消",
) {
    AlertDialog(
        onDismissRequest = { onLater?.invoke() },
        title = { Text("发现新版本 v$versionName") },
        text = { Text("将下载安装包并覆盖安装，现有数据不受影响。安装时如系统提示，请允许「安装未知应用」。") },
        confirmButton = {
            TextButton(onClick = onDownload) { Text("下载并安装") }
        },
        dismissButton = {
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
        },
    )
}
