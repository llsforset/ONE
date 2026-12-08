@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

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
            }
        }
    }
}

android {
    namespace = "com.lensen.one"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.lensen.one"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = 11
        versionName = "1.1.7"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        // 默认连的服务器按构建类型区分：调试包是模拟器访问开发机的地址，发布包连线上（见 ServerConfig.android.kt）
        debug {
            buildConfigField("String", "DEFAULT_BASE_URL", "\"http://10.0.2.2:8090\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "DEFAULT_BASE_URL", "\"http://47.103.65.160:443\"")
            // 项目还没有正式签名证书，发布包先用调试证书签：已装的也都是调试证书签的，能直接覆盖升级。
            // 换正式证书前要记得：换过之后旧包都得卸载重装
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
