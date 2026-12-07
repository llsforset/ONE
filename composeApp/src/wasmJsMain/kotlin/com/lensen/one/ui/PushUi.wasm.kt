package com.lensen.one.ui

import androidx.compose.runtime.Composable

@Composable
actual fun NotificationPermissionRequest() = Unit

@Composable
actual fun NotificationSettingItem(onChanged: () -> Unit) = Unit

/** Web 没有系统通知和省电策略 */
actual fun notificationIssue(): String? = null
