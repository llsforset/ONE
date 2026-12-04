package com.lensen.one.ui

/**
 * 主页面上「再按一次返回」之后退出 App：安卓关掉当前页面回到桌面
 * （长连接服务是前台服务，页面关了通知照常收）；桌面和 Web 没有返回键，是空实现
 */
expect fun exitApp()
