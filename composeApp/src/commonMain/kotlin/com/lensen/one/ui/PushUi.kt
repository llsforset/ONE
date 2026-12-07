package com.lensen.one.ui

import androidx.compose.runtime.Composable

/**
 * 登录后请求「允许发送通知」的系统权限（安卓 13 及以上才有这个权限；更早的系统装上就能发）。
 * 只问一次；桌面和 Web 是空实现。
 */
@Composable
expect fun NotificationPermissionRequest()

/**
 * 「我 → 通知与后台连接」里的一项：系统通知被关掉时显示一行「去开启」（拒绝过权限、或在系统设置里关掉的）。
 * 从系统设置页回来后调 onChanged：调用方据此重新判断还有没有问题
 * 通知正常时不显示任何东西。
 */
@Composable
expect fun NotificationSettingItem(onChanged: () -> Unit = {})

/**
 * 通知和后台连接现在有没有要用户处理的事（系统通知被关了、省电策略还管着这个 App）。
 * 有就返回一句话说明，「我」页据此显示「通知与后台连接」这个入口；都正常返回 null。桌面和 Web 没有这些，恒为 null
 */
expect fun notificationIssue(): String?
