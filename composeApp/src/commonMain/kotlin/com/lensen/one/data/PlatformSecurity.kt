package com.lensen.one.data

/** 密码学安全随机字节（用于 PIN 盐与内部 nonce） */
internal expect fun secureRandomBytes(size: Int): ByteArray

/** 单调递增毫秒时钟（不受系统改时间影响，用于应用锁后台超时与防爆破退避） */
internal expect fun monotonicMillis(): Long

/** 锁定最近任务缩略图（Android 13+ 在首次设好应用锁后立即生效） */
internal expect fun enableRecentsProtection()

/** 在密码输入页（锁屏/登录/设锁）临时开启/关闭 FLAG_SECURE 防截屏与录屏 */
internal expect fun setScreenSecure(secure: Boolean)

/** 清除本应用已弹出的全部系统通知（进入假界面、忘记密码重置时调用） */
internal expect fun cancelAllNotifications()
