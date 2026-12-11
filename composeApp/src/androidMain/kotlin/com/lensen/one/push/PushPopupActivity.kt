package com.lensen.one.push

import com.alibaba.sdk.android.push.AndroidPopupActivity

/**
 * 厂商通道的通知被点了先进这里（阿里云 SDK 要的「辅助弹窗」中转页）。App 的进程不在时通知是手机厂商的系统弹的，
 * 点开之后系统拉起的是这个页面，阿里云的 SDK 在这里把通知的内容解析出来，再交给 [EmasMessageReceiver.onNotificationOpened]。
 * 这个页面自己不显示东西（清单里是透明的），事情交完就结束。
 *
 * 类名要和服务器推送时填的 AndroidPopupActivity 一致，清单里的 scheme / host / path（agoo://包名/thirdpush）是阿里云规定的
 */
class PushPopupActivity : AndroidPopupActivity()
