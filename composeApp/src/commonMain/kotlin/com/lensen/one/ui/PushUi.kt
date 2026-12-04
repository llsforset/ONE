package com.lensen.one.ui

import androidx.compose.runtime.Composable

/**
 * 登录后请求「允许发送通知」的系统权限（安卓 13 及以上才有这个权限；更早的系统装上就能发）。
 * 只问一次；桌面和 Web 是空实现。
 */
@Composable
expect fun NotificationPermissionRequest()

/**
 * 设置页「通用」里的一项：系统通知被关掉时显示一行「去开启」（拒绝过权限、或在系统设置里关掉的）。
 * 通知正常时不显示任何东西。
 */
@Composable
expect fun NotificationSettingItem()
