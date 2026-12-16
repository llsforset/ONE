package com.lensen.one.data

import kotlinx.browser.window

/** Web 端默认连页面所在的服务器（本地开发和线上部署都不用改） */
actual val DEFAULT_BASE_URL: String = window.location.origin.trimEnd('/')

actual val REQUIRE_HTTPS: Boolean = false
