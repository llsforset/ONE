package com.lensen.one.ui

import androidx.compose.runtime.Composable

/** Web 端不接管浏览器返回 */
@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
