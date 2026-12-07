package com.lensen.one.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** Web 端没接指纹 */
actual fun biometricAvailable(): Boolean = false

@Composable
actual fun BiometricUnlock(trigger: Any?, title: String, onSuccess: () -> Unit, onFail: (String) -> Unit) {
    LaunchedEffect(trigger) {
        if (trigger != null) onFail("这台设备不支持指纹解锁")
    }
}
