package com.lensen.one.data

/** 默认连的服务器地址：没存过会话时用它。各平台 / 构建类型自己定，见 ServerConfig.*.kt */
expect val DEFAULT_BASE_URL: String

/** 是否强制仅允许 HTTPS（Android 发布包为 true，调试包与本地桌面端为 false） */
expect val REQUIRE_HTTPS: Boolean
