package com.lensen.one.data

/**
 * 更新公告：每装完一个新版本，第一次打开时弹一次，告诉他这个版本改了什么。
 * key 是那个版本的 versionCode（和 build.gradle.kts 里的一致）；装新版的那一步不弹，只管下载安装
 */
object ReleaseNotes {
    private val notes: Map<Int, List<String>> = mapOf(
        10 to listOf(
            "日历左右滑动切换月份时有了跟手的平移动画",
            "账目总览里点开的账单按关联人合并显示",
            "账目详情里改完点「保存」，直接收回到点开它的那个列表",
            "聊天可以发图片和语音（按住说话），长按某一条消息可以引用；「拍照」按一下快门就直接发出去",
            "聊天输入栏像微信：左边是语音，右边是表情（emoji）和「+」",
            "聊天输入框会随文字换行变高，键盘不再挡住最新的消息",
            "点通知进聊天后，名字和聊天内容对不上的问题已修复",
            "记一笔、改账单时，关联人可以直接从已有的名字里选，边输边筛",
            "新增应用锁：打开 App 要输解锁密码，支持指纹；可以另设一个保护密码，输入它进入的是假数据界面",
            "「我」页重新编排：设置拆成了几个各自独立的小页面；聊天界面的字体大小可以单独调，优先于全局",
            "以后出了新版本，打开 App 时会提醒你更新；不想被提醒可以点「不再弹出」，出了更新的版本才会再提醒",
        ),
    )

    /**
     * 从 fromCode 升到 toCode 之间的全部公告，合成一份；没有可公告的返回 null（不弹）。
     * fromCode 为 null 表示这个版本之前还没记过版本号（更早的版本没有这个功能），
     * 这时按「从上一个版本升上来」算，老的升级用户第一次打开也能看到
     */
    fun forUpgrade(fromCode: Int?, toCode: Int): List<String>? {
        val from = fromCode ?: (toCode - 1)
        if (from >= toCode) return null
        return (from + 1..toCode).flatMap { notes[it].orEmpty() }.distinct().ifEmpty { null }
    }
}
