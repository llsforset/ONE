package com.lensen.one.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.lensen.one.data.AppLog
import com.lensen.one.data.TokenStore
import com.lensen.one.data.findActivity
import kotlinx.coroutines.delay

/** 有指纹 / 面容的硬件，并且用户录入过。强度不限：解锁 App 不涉及密钥，弱一点的（比如面容）也认 */
actual fun biometricAvailable(): Boolean = try {
    BiometricManager.from(TokenStore.applicationContext)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
} catch (e: Exception) {
    false
}

/**
 * 系统的指纹验证框（androidx.biometric，要挂在 FragmentActivity 上——MainActivity 就是）。
 * 不带「用设备密码」的退路：那样别人拿手机的开机密码也能解开
 */
@Composable
actual fun BiometricUnlock(trigger: Any?, title: String, onSuccess: () -> Unit, onFail: (String) -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() as? FragmentActivity }
    val currentOnSuccess by rememberUpdatedState(onSuccess)
    val currentOnFail by rememberUpdatedState(onFail)
    /** 验证框正开着：页面没了的时候才去把它收掉（已经验完的不用管） */
    var showing by remember { mutableStateOf(false) }
    // 同一个页面只建一个，验证框重复用
    val prompt = remember(activity) {
        activity?.let {
            BiometricPrompt(it, ContextCompat.getMainExecutor(it), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    showing = false
                    LockEvents.biometricShowing.value = false
                    currentOnSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // 取消、试了几次没认出来放弃了、系统不让弹，都走这里
                    showing = false
                    LockEvents.biometricShowing.value = false
                    currentOnFail(errString.toString())
                }
            })
        }
    }
    LaunchedEffect(trigger) {
        if (trigger == null) return@LaunchedEffect
        // 刚回到前台时系统不一定马上让弹，稍等一下
        delay(250)
        if (prompt == null || !biometricAvailable()) {
            currentOnFail("这台设备没有可用的指纹")
            return@LaunchedEffect
        }
        showing = true
        LockEvents.biometricShowing.value = true
        // 只认指纹、不给「用开机密码」的退路时，系统要求验证框上必须有取消按钮，不给会直接抛异常
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setConfirmationRequired(false)
            .setNegativeButtonText("取消")
            .build()
        try {
            prompt.authenticate(info)
        } catch (e: Exception) {
            // 系统这时候不让弹（页面状态已保存之类）：按失败处理，别把 App 带崩
            AppLog.d("biometric", "prompt failed: ${e::class.simpleName}: ${e.message}")
            showing = false
            LockEvents.biometricShowing.value = false
            currentOnFail("系统暂时没法弹出指纹验证")
        }
    }
    DisposableEffect(prompt) {
        onDispose {
            if (showing) {
                prompt?.cancelAuthentication()
                showing = false
                LockEvents.biometricShowing.value = false
            }
        }
    }
}
