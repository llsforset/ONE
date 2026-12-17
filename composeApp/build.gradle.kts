@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

// Compose Desktop 的桌面依赖按当前操作系统选择对应构件
fun currentDesktopComposeArtifact(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val isArm = "aarch64" in arch || "arm" in arch
    return when {
        "mac" in os -> if (isArm) "org.jetbrains.compose.desktop:desktop-jvm-macos-arm64"
                       else "org.jetbrains.compose.desktop:desktop-jvm-macos-x64"
        "windows" in os -> "org.jetbrains.compose.desktop:desktop-jvm-windows-x64"
        "linux" in os -> if (isArm) "org.jetbrains.compose.desktop:desktop-jvm-linux-arm64"
                         else "org.jetbrains.compose.desktop:desktop-jvm-linux-x64"
        else -> error("Compose Desktop 不支持的操作系统: $os")
    }
}

// ---------- 阿里云推送的厂商通道（App 的进程不在时由手机厂商的系统弹通知）----------
// 哪一家配了，就把那一家的适配包打进包里、App 启动时注册它（见 push/VendorPush.kt）。没配的不进包。
// 参数放 local.properties（不入库），键名：
//   one.push.huawei.appId             华为 App ID
//   one.push.honor.appId              荣耀 App ID
//   one.push.xiaomi.appId / appKey    小米 AppID、AppKey
//   one.push.oppo.appKey / appSecret  OPPO AppKey、AppSecret（给客户端的是 AppSecret；MasterSecret 填在阿里云控制台）
//   one.push.vivo.appId / appKey      vivo AppID、AppKey
// 要填两个的那几家，两个都填了才算配了
val pushLocal = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun pushParam(key: String): String? = pushLocal.getProperty("one.push.$key")?.trim()?.takeIf { it.isNotEmpty() }

fun pushPair(first: String, second: String): Pair<String, String>? =
    pushParam(first)?.let { a -> pushParam(second)?.let { b -> a to b } }

val emasAppKey = pushLocal.getProperty("one.emas.appKey")?.trim()?.takeIf { it.isNotEmpty() }
val emasAppSecret = pushLocal.getProperty("one.emas.appSecret")?.trim()?.takeIf { it.isNotEmpty() }

fun releaseSigningParam(key: String, envKey: String): String? =
    pushLocal.getProperty("one.release.$key")?.trim()?.takeIf { it.isNotEmpty() }
        ?: (findProperty("one.release.$key") as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFile = releaseSigningParam("storeFile", "ONE_RELEASE_STORE_FILE")
val releaseStorePassword = releaseSigningParam("storePassword", "ONE_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSigningParam("keyAlias", "ONE_RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSigningParam("keyPassword", "ONE_RELEASE_KEY_PASSWORD") ?: releaseStorePassword
val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

val pushHuaweiAppId = pushParam("huawei.appId")
val pushHonorAppId = pushParam("honor.appId")
val pushXiaomi = pushPair("xiaomi.appId", "xiaomi.appKey")
val pushOppo = pushPair("oppo.appKey", "oppo.appSecret")
val pushVivo = pushPair("vivo.appId", "vivo.appKey")

kotlin {
    // Android
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // macOS / Windows / Linux 桌面端（JVM）
    jvm("desktop")

    // Web（WebAssembly）
    wasmJs {
        browser {
            commonWebpackConfig {
                outputFileName = "composeApp.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        // 三端共享的代码与依赖都放 commonMain
        val commonMain by getting {
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
                implementation(libs.compose.resources)
                implementation(compose.materialIconsExtended) // 线条风格图标（Outlined 系）
            }
        }

        val androidMain by getting {
            dependencies {
                implementation(libs.androidx.activity.compose)
                // 聊天里拍照用的应用内相机页（见 Camera.android.kt），只在安卓上有
                implementation(libs.androidx.camera.core)
                implementation(libs.androidx.camera.camera2)
                implementation(libs.androidx.camera.lifecycle)
                implementation(libs.androidx.camera.view)
                // 应用锁的指纹解锁（见 ui/Biometric.android.kt）
                implementation(libs.androidx.biometric)
                implementation(libs.androidx.fragment.ktx)
                // OkHttp 引擎：连接池自带「服务端已关闭的空闲连接」检测与自动重连。
                // Ktor 默认依赖 OkHttp 5.x（要求 compileSdk 37），这里锁定 4.12
                implementation(libs.ktor.client.okhttp)
                implementation("com.squareup.okhttp3:okhttp") { version { strictly("4.12.0") } }
                // 消息通知的长连接（SSE）：PushConnectionService 用，版本和 OkHttp 引擎保持一致
                implementation("com.squareup.okhttp3:okhttp-sse") { version { strictly("4.12.0") } }
                // 阿里云 EMAS 移动推送：默认的推送方式（见 push/EmasPush.kt、PushMode.kt）。自建的长连接也留着，
                // 在「通知与推送」里可以当备用打开
                implementation(libs.aliyun.push)
                // 厂商通道的基础适配包一定要带：「辅助弹窗」的中转页 PushPopupActivity 继承的类在里面
                implementation(libs.aliyun.push.third)
                // 各家的适配包（会带上那一家自己的推送 SDK）：在 local.properties 里配了哪家才打进哪家，没配的不进包。
                // 注册它们的代码用反射找类（见 push/VendorPush.kt），没打进包的就是没配
                if (pushHuaweiAppId != null) implementation(libs.aliyun.push.huawei)
                if (pushHonorAppId != null) implementation(libs.aliyun.push.honor)
                if (pushXiaomi != null) implementation(libs.aliyun.push.xiaomi)
                if (pushOppo != null) implementation(libs.aliyun.push.oppo)
                if (pushVivo != null) implementation(libs.aliyun.push.vivo)
            }
        }

        commonMain.dependencies {
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
        }

        val desktopMain by getting {
            dependencies {
                implementation("${currentDesktopComposeArtifact()}:${libs.versions.composeMultiplatform.get()}")
                implementation(libs.ktor.client.cio)
            }
        }

        // Web 和桌面一样要有自己的 HTTP 引擎，commonMain 里的 HttpClient 才能编过
        val wasmJsMain by getting {
            dependencies {
                implementation(libs.ktor.client.js)
            }
        }
    }
}

android {
    namespace = "com.lensen.one"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()

    defaultConfig {
        // 包名是 com.albatross.one（阿里云推送只认控制台里登记的这个包名，见 push/EmasPush.kt）。
        // 1.1.8 之前是 com.lensen.one，那个包名没在阿里云登记，所以换了；代码里的类名不变，只是装到手机上的包名变了。
        // 要打旧包名的包：-Pone.applicationId=com.lensen.one
        applicationId = (findProperty("one.applicationId") as String?)?.takeIf { it.isNotBlank() } ?: "com.albatross.one"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = 17
        versionName = "1.1.12-fix"

        // EMAS 与厂商通道的参数编进 BuildConfig（来源于不入库的 local.properties，见 push/EmasPush.kt、push/VendorPush.kt）；
        // 华为、荣耀、vivo 的 SDK 是从清单的 meta-data 里读参数的，也从这里填进清单（没配是空的）
        fun quoted(value: String?) = "\"" + (value ?: "") + "\""
        buildConfigField("String", "EMAS_APP_KEY", quoted(emasAppKey))
        buildConfigField("String", "EMAS_APP_SECRET", quoted(emasAppSecret))
        buildConfigField("String", "PUSH_HUAWEI_APP_ID", quoted(pushHuaweiAppId))
        buildConfigField("String", "PUSH_HONOR_APP_ID", quoted(pushHonorAppId))
        buildConfigField("String", "PUSH_XIAOMI_APP_ID", quoted(pushXiaomi?.first))
        buildConfigField("String", "PUSH_XIAOMI_APP_KEY", quoted(pushXiaomi?.second))
        buildConfigField("String", "PUSH_OPPO_APP_KEY", quoted(pushOppo?.first))
        buildConfigField("String", "PUSH_OPPO_APP_SECRET", quoted(pushOppo?.second))
        buildConfigField("String", "PUSH_VIVO_APP_ID", quoted(pushVivo?.first))
        buildConfigField("String", "PUSH_VIVO_APP_KEY", quoted(pushVivo?.second))
        manifestPlaceholders["pushHuaweiAppId"] = pushHuaweiAppId ?: ""
        manifestPlaceholders["pushHonorAppId"] = pushHonorAppId ?: ""
        manifestPlaceholders["pushVivoAppId"] = pushVivo?.first ?: ""
        manifestPlaceholders["pushVivoAppKey"] = pushVivo?.second ?: ""
        // 仅在确实配置了厂商推送参数时才导出 PushPopupActivity，避免未接入厂商通道时暴露第三方 Intent 入口
        val hasVendorPush = listOf(pushHuaweiAppId, pushHonorAppId, pushXiaomi?.first, pushOppo?.first, pushVivo?.first)
            .any { !it.isNullOrBlank() }
        manifestPlaceholders["pushPopupExported"] = hasVendorPush.toString()
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        // 默认连的服务器按构建类型区分：调试包是模拟器访问开发机的地址，发布包连线上（见 ServerConfig.android.kt）
        debug {
            // 调试包装到真手机上时换成本机的局域网地址：-Pone.baseUrl=http://192.168.0.2:8090（手机和电脑连同一个 Wi-Fi）
            val debugBaseUrl = (findProperty("one.baseUrl") as String?)?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
            buildConfigField("String", "DEFAULT_BASE_URL", "\"" + (debugBaseUrl ?: "http://10.0.2.2:8090") + "\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            buildConfigField("String", "DEFAULT_BASE_URL", "\"https://47.103.65.160\"")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

gradle.taskGraph.whenReady {
    val wantsReleasePackage = allTasks.any {
        it.path.startsWith(":composeApp:") &&
            it.name.contains("Release") &&
            (it.name.startsWith("assemble") || it.name.startsWith("package") || it.name.startsWith("bundle"))
    }
    if (wantsReleasePackage && !hasReleaseSigning) {
        error("缺少正式签名配置：请在 local.properties 设置 one.release.storeFile / storePassword / keyAlias / keyPassword（绝不提交到 Git）")
    }
}

// 桌面端打包配置（./gradlew :composeApp:packageDistributionForCurrentOS）
compose.desktop {
    application {
        mainClass = "com.lensen.one.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "ONE"
            packageVersion = "1.0.0"
        }
    }
}
