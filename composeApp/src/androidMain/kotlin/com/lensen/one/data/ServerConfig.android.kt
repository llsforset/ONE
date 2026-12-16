package com.lensen.one.data

import com.lensen.one.BuildConfig

/** 安卓按构建类型区分（build.gradle.kts 里的 buildConfigField）：调试包连模拟器宿主机上的开发服务，发布包连线上 */
actual val DEFAULT_BASE_URL: String = BuildConfig.DEFAULT_BASE_URL

actual val REQUIRE_HTTPS: Boolean = !BuildConfig.DEBUG
