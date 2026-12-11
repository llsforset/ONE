package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PushManager
import com.lensen.one.data.PushPath
import com.lensen.one.ui.NotificationSettingItem
import com.lensen.one.ui.notificationIssue
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/**
 * 「通知与推送」（「我」页上常驻的入口）：
 * - 推送方式：内置推送的开关（安卓才有，假界面里不给）。默认关着，通知走阿里云推送；阿里云推送收不到时打开它当备用——
 *   打开后 ONE 在后台保持到服务器的连接（通知栏常驻一条提示），这个账号的通知都由它接收，服务器也不再走阿里云。
 *   开关下面一行写现在实际走的是哪条路：这个安装包 / 这个服务器用不了阿里云推送时，App 自己会改用内置推送，这时开关看着还是关的
 * - 系统通知被关了、或省电策略还管着这个 App 时的两行（见 NotificationSettingItem），都正常时只有一句说明
 */
@Composable
fun NotificationSettingsScreen(
    member: MemberInfo,
    repo: OneRepository,
    /** 假界面里不出开关：那是真账号的设置 */
    decoy: Boolean,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    /** 开关拨动后：把服务器返回的「我是谁」交回去，推送换成新的走法也是这时候 */
    onUpdated: (MemberInfo) -> Unit,
    onClose: () -> Unit,
) {
    // 从系统设置页回来后重新看还有没有问题：都解决了，两行收起来，换成一句「都正常」
    var tick by remember { mutableIntStateOf(0) }
    val issue = remember(tick) { notificationIssue() }
    val path by PushManager.path.collectAsState()
    val scope = rememberCoroutineScope()
    // 开关只在这台设备有后台推送、并且不是假界面时才有
    val showSwitch = PushManager.supported && !decoy

    fun turn(on: Boolean) {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val fresh = repo.setPushSse(on)
                onUpdated(fresh)
                showMessage(if (on) "已打开内置推送" else "已关掉内置推送")
            }
        }
    }

    SettingPage("通知与推送", onClose) {
        Column(Modifier.padding(16.dp)) {
            SettingHint("新消息、审核和还款提醒都靠推送送来。")
        }
        if (showSwitch) {
            SettingsSection("推送方式")
            SettingLine(
                title = "内置推送（备用）",
                // 三种情况各说一句：没开（平时）、开着（当备用）、没开但这个安装包 / 服务器用不了阿里云推送（App 自己改走内置推送的，不用打开）
                text = when {
                    member.pushSse ->
                        "打开着：ONE 会在后台一直连着服务器，通知由它自己收，不再走阿里云推送。" +
                            "通知栏会常驻一条「消息通知已开启」的提示。"
                    path == PushPath.SSE ->
                        "现在用不了阿里云推送，通知一直由内置推送接收，不用打开它。"
                    else ->
                        "没打开，通知走阿里云推送。经常收不到的话可以打开它：" +
                            "打开后 ONE 会在后台一直连着服务器，自己收通知。"
                },
                trailing = { Switch(checked = member.pushSse, onCheckedChange = { turn(it) }) },
            )
            val current = when (path) {
                PushPath.EMAS -> "通知现在走的是：阿里云推送"
                PushPath.SSE -> "通知现在走的是：内置推送"
                PushPath.NONE -> null
            }
            current?.let { SettingHint(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        if (issue == null) {
            SettingHint("目前都正常：系统通知已开启，ONE 也没有被省电策略限制。", Modifier.padding(16.dp))
        }
        Spacer(Modifier.height(4.dp))
        NotificationSettingItem(onChanged = { tick++ })
    }
}
