package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lensen.one.ui.NotificationSettingItem
import com.lensen.one.ui.notificationIssue

/**
 * 「通知与后台连接」：系统通知被关了、或省电策略还管着这个 App 时，「我」页才出现这个入口。
 * 里面是去开启通知 / 把 ONE 设为不受限制这两行（见 NotificationSettingItem），都正常时只有一句说明
 */
@Composable
fun NotificationSettingsScreen(onClose: () -> Unit) {
    // 从系统设置页回来后重新看还有没有问题：都解决了，两行收起来，换成一句「都正常」
    var tick by remember { mutableIntStateOf(0) }
    val issue = remember(tick) { notificationIssue() }

    SettingPage("通知与后台连接", onClose) {
        Column(Modifier.padding(16.dp)) {
            SettingHint("ONE 的消息提醒靠一条到服务器的长连接。系统通知被关掉、或者省电策略在后台把 ONE 清掉时，那段时间收不到新消息和还款提醒。")
        }
        if (issue == null) {
            SettingHint("目前都正常：系统通知已开启，ONE 也没有被省电策略限制。", Modifier.padding(horizontal = 16.dp))
        }
        Spacer(Modifier.height(4.dp))
        NotificationSettingItem(onChanged = { tick++ })
    }
}
