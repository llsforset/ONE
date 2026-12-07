package com.lensen.one.ui

import androidx.compose.runtime.Composable

/** 这台设备能不能用指纹 / 面容（有硬件并且录入过）。桌面和 Web 不能 */
expect fun biometricAvailable(): Boolean

/**
 * 弹系统的指纹 / 面容验证框。trigger 每换一个新值就弹一次（为 null 时不弹）；
 * 验证通过回调 onSuccess；用户取消、放弃、设备不支持都回调 onFail。
 * 同一个页面上放一个就够了：想再弹一次就把 trigger 换个新值
 */
@Composable
expect fun BiometricUnlock(trigger: Any?, title: String, onSuccess: () -> Unit, onFail: (String) -> Unit)
