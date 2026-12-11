package com.lensen.one.data

/**
 * 更新公告：每装完一个新版本，第一次打开时弹一次，告诉他这个版本改了什么。
 * key 是那个版本的 versionCode（和 build.gradle.kts 里的一致）；装新版的那一步不弹，只管下载安装。
 *
 * 公告也分「视图」：一个人只看到和自己有关的那几条，别的功能他本来就用不上——
 * - 普通的：所有人都用得上（聊天、待办、应用锁、账号这些）
 * - 账目相关的（[Note.bills]）：简洁视图的人看不到
 * - 只属于管理员的（[Note.adminOnly]）：只有管理员登录时才看得到，排在通用内容的下面，单独一段
 */
object ReleaseNotes {
    /** 一条公告。[bills] = 和记账有关，[adminOnly] = 只有管理员才有的功能 */
    data class Note(val text: String, val bills: Boolean = false, val adminOnly: Boolean = false)

    /** 某个人这次升级该看的公告：通用内容，和管理员才有的那一段 */
    class NotesFor(val common: List<String>, val adminExtra: List<String>)

    /** 所有人都用得上的 */
    private fun note(text: String) = Note(text)

    /** 和记账有关的：简洁视图的人用不上 */
    private fun bill(text: String) = Note(text, bills = true)

    /** 只有管理员才有的功能（和记账无关） */
    private fun admin(text: String) = Note(text, adminOnly = true)

    /** 只有管理员才有、而且和记账有关（记一笔、改账单这类）：简洁视图的管理员也用不上 */
    private fun adminBill(text: String) = Note(text, bills = true, adminOnly = true)

    private val notes: Map<Int, List<Note>> = mapOf(
        10 to listOf(
            note("日历左右滑动切换月份时有了跟手的平移动画"),
            bill("账目总览里点开的账单按关联人合并显示"),
            adminBill("账目详情里改完点「保存」，直接收回到点开它的那个列表"),
            note("聊天可以发图片和语音（按住说话），长按某一条消息可以引用；「拍照」按一下快门就直接发出去"),
            note("聊天输入栏像微信：左边是语音，右边是表情（emoji）和「+」"),
            note("聊天输入框会随文字换行变高，键盘不再挡住最新的消息"),
            note("点通知进聊天后，名字和聊天内容对不上的问题已修复"),
            adminBill("记一笔、改账单时，关联人可以直接从已有的名字里选，边输边筛"),
            note("新增应用锁：打开 App 要输解锁密码，支持指纹；可以另设一个保护密码，输入它进入的是假数据界面"),
            note("「我」页重新编排：设置拆成了几个各自独立的小页面；聊天界面的字体大小可以单独调，优先于全局"),
            note("以后出了新版本，打开 App 时会提醒你更新；不想被提醒可以点「不再弹出」，出了更新的版本才会再提醒"),
        ),
        11 to listOf(
            bill("账目总览改成按周期统计：上月 29 日到本月 28 日算一期，显示本期和总的付款、未还款；点某个人可以按天、按渠道看他付了多少、还欠多少"),
            bill("记一笔、提交账单可以填「收款方」（选填），输过的下次可以直接选，最近用过的排在前面"),
            bill("账目的材料截图在转账日、还款日两个条目上都能看，全屏时可以保存到相册；选图后马上上传，材料位显示小图，可以预览或撤掉"),
            note("日历往下拉、往上收都跟着手指走，不会再一边收一边换月份"),
            note("聊天：长按整块气泡可以引用、复制；表情和「+」面板移到输入栏下面，不再挤在聊天记录中间；从相册选的图先挂在输入栏上面，点发送才发出去，一次可以选多张"),
            admin("新增「简洁视图」：管理员可以在用户管理里给某个人开启，开启后他只能使用聊天和待办，看不到账目相关的内容"),
            adminBill("改了关联人的名字后，记一笔里的关联人名单也会跟着更新（以前要重新登录才更新）"),
        ),
        // 还没发的版本：版本号定下来之后对得上才会弹（现在按下一个 versionCode 写）
        12 to listOf(
            note("聊天：长按消息弹出的菜单贴在这条消息下面，自己的消息靠右、对方的靠左"),
            note("聊天里拍照后先预览，点「发送」才发出去，不满意可以重拍"),
            note("语音消息换了新的气泡，播放时有动画"),
            note("聊天里的图片都能保存到相册：点开大图，或者长按图片选「保存」"),
            note("聊天里只发一张图片时，外面不再套一层框"),
            note("聊天记录和输入栏之间留出了间距，最后一条消息不再贴着输入栏"),
            note("各处的日期统一写成 2026-12-03 这样的格式"),
            note("支持多个账号：在「我」里点「切换账号」，登录过的账号点一下就切过去，不用重新输密码；点「添加账号」可以再登录一个，原来那个照常留着"),
            note("某个账号登录过期时，会提示是哪个账号，重新输一次密码就能登回来"),
            note("没有登录账号时不再出现锁屏和指纹，直接是登录页；第一次登录之后才要求设置解锁密码"),
            note("「聊天 ID」统一改叫「用户 ID」"),
            bill("账目总览可以左右滑动切换周期，离开本期后顶部有「回到本期」"),
            bill("记一笔、提交账单、改账单的材料可以一次选多张，一笔账最多 9 张"),
            admin("新增「用户 ID 保护名单」（我 → 权限管理）：名单里的人只能被名单里的人主动发起会话，别的人来添加时看到的是「该用户 ID 不存在」；已经建立的会话不受影响"),
            note("新增「使用反馈」（我 → 关于）：可以提意见、报问题，也能看到自己提过的记录"),
            note("有了报销功能：填事由、金额、日期和材料，管理员审核通过后进入待结算，结清后记在日历上"),
            bill("日历页上多了一个能拖着走的圆形悬浮窗，点开可以在「账目视图」和「报销视图」之间切换：账目视图是账单和待办，报销视图是报销和待办，总览跟着换"),
            bill("日历上没结清的账单（未结算、未还款）排在每一天的最上面"),
            note("审核页不分视图，账单和报销单放在一起；审核卡片上的「通过」「驳回」并排一行"),
            note("「通知与推送」里新增「内置推送」开关：阿里云推送经常收不到通知的话，可以打开它当备用"),
            admin("视图的规则改了：新加的用户默认是报销视图（待办和报销），要用账单相关功能的，在用户管理里给 TA 打开「账目视图」；管理员两种视图都有。以前开过「简洁视图」的人，现在就是报销视图"),
            admin("有人提了使用反馈，「我」页签上会有红点提示，打开使用反馈看过就消掉"),
            admin("用户管理重新排版：一个人一行；升 / 降管理员、备注名称、删除账号收在每行末尾的「⋮」里"),
            admin("可以给用户「备注名称」：显示在名字旁边的括号里，只有管理员看得到；删除账号要先在应用锁里打开指纹"),
        ),
    )

    /**
     * 从 fromCode 升到 toCode 之间的全部公告，按这个人用不用得上挑出来：
     * 通用内容放前面，只属于管理员的放下面（[NotesFor.adminExtra]）。一条都和他无关的返回 null（不弹）
     * fromCode 为 null 表示这个版本之前还没记过版本号（更早的版本没有这个功能），
     * 这时按「从上一个版本升上来」算，老的升级用户第一次打开也能看到
     *
     * @param admin 他是不是管理员
     * @param simpleView 他是不是只有报销视图（看不到账目相关的内容；管理员不会是）
     */
    fun forUpgrade(fromCode: Int?, toCode: Int, admin: Boolean, simpleView: Boolean): NotesFor? {
        val from = fromCode ?: (toCode - 1)
        if (from >= toCode) return null
        val mine = (from + 1..toCode).flatMap { notes[it].orEmpty() }
            .filter { (!it.adminOnly || admin) && (!it.bills || !simpleView) }
            .distinct()
        val common = mine.filterNot { it.adminOnly }.map { it.text }
        val adminExtra = mine.filter { it.adminOnly }.map { it.text }
        return if (common.isEmpty() && adminExtra.isEmpty()) null else NotesFor(common, adminExtra)
    }
}
