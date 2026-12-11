package com.lensen.one.push

import android.app.Application
import android.content.Context
import com.lensen.one.BuildConfig
import com.lensen.one.data.AppLog

/**
 * 阿里云推送的厂商通道（华为、荣耀、小米、OPPO、vivo）：App 的进程不在时，阿里云自己的通道已经断了，
 * 通知要靠手机厂商的系统通道才能弹出来。各家都要先在那边登记一个应用，把参数填到 local.properties（键名见 build.gradle.kts），
 * 并在阿里云控制台里配好这一家——都配了，哪家适配包才会打进安装包。
 *
 * 这里在初始化阿里云 SDK 之后把它们注册上：各家拿到自己的设备令牌后交给阿里云的 SDK，服务器推送时阿里云自己选路。
 * 用反射找类：没配的那一家适配包不在包里，类找不到，跳过就行
 */
internal object VendorPush {

    private const val TAG = "vendor"

    /** 配了的都注册一遍。哪一家没登记过（或网络不通）它自己会失败，不影响别的 */
    fun registerAll(app: Application) {
        BuildConfig.PUSH_HUAWEI_APP_ID.ifBlank { null }?.let {
            call("华为", "com.alibaba.sdk.android.push.huawei.HuaWeiRegister", arrayOf(Application::class.java), arrayOf(app))
        }
        BuildConfig.PUSH_HONOR_APP_ID.ifBlank { null }?.let {
            call("荣耀", "com.alibaba.sdk.android.push.HonorRegister", arrayOf(Application::class.java), arrayOf(app))
        }
        val xiaomiId = BuildConfig.PUSH_XIAOMI_APP_ID
        val xiaomiKey = BuildConfig.PUSH_XIAOMI_APP_KEY
        if (xiaomiId.isNotBlank() && xiaomiKey.isNotBlank()) {
            call("小米", "com.alibaba.sdk.android.push.register.MiPushRegister", arrayOf(Context::class.java, String::class.java, String::class.java), arrayOf(app, xiaomiId, xiaomiKey))
        }
        val oppoKey = BuildConfig.PUSH_OPPO_APP_KEY
        val oppoSecret = BuildConfig.PUSH_OPPO_APP_SECRET
        if (oppoKey.isNotBlank() && oppoSecret.isNotBlank()) {
            call("OPPO", "com.alibaba.sdk.android.push.register.OppoRegister", arrayOf(Context::class.java, String::class.java, String::class.java), arrayOf(app, oppoKey, oppoSecret))
        }
        val vivoId = BuildConfig.PUSH_VIVO_APP_ID
        val vivoKey = BuildConfig.PUSH_VIVO_APP_KEY
        if (vivoId.isNotBlank() && vivoKey.isNotBlank()) {
            call("vivo", "com.alibaba.sdk.android.push.register.VivoRegister", arrayOf(Context::class.java), arrayOf(app))
        }
    }

    /** 调阿里云那家的注册方法（都是静态的）。它回 false = 这台的系统不是这家 / 参数不对 */
    private fun call(vendor: String, className: String, parameterTypes: Array<Class<*>>, args: Array<Any>) {
        runCatching {
            val method = Class.forName(className).getMethod("register", *parameterTypes)
            val ok = method.invoke(null, *args) as? Boolean
            AppLog.d(TAG, "$vendor register: $ok")
        }.onFailure {
            AppLog.d(TAG, "$vendor register failed: ${it.javaClass.simpleName} ${it.message}")
        }
    }
}
