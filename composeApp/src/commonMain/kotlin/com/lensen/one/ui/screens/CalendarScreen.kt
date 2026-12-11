package com.lensen.one.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RecordView
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.isExpense
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.excludeSystemGestures
import com.lensen.one.ui.expandRecurring
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.MergedBillCard
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.TodoCard
import com.lensen.one.ui.formatMoney
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

// 事件颜色：转账日的条看结算状态（未结算紫 / 已结算绿），还款日的条看还款状态（未还款红 / 已还款绿），
// 两个状态各管各的，没完成的用紫、红两种颜色区分。成员端拿不到状态和还款时间：只有转账条，而且是中性灰蓝。待办横条=紫
@Composable
private fun colorBillUnsettled() = OnePalette.colors.billUnsettled

@Composable
private fun colorBillUnpaid() = OnePalette.colors.billUnpaid

@Composable
private fun colorBillSettled() = OnePalette.colors.billSettled

@Composable
private fun colorBillTransfer() = OnePalette.colors.billTransfer

@Composable
private fun colorTodoBar() = Color(0xFFB65CD6)

// 事件条排版：日期数字下方起排，每行高 15、行距 2，紧挨堆叠。
// 比最初（起点 22、条高 16、行高 84）压矮了一点，给月历下面的「详情条目」腾空间
/** 星期标题行的高度 */
private val WEEKDAY_HEIGHT = 40.dp

private val BAR_TOP = 20.dp
private val BAR_HEIGHT = 15.dp
private val BAR_GAP = 2.dp
private val ROW_HEIGHT = 74.dp // 容纳 3 行

/** 这一次拖动的方向：手指一动过系统的门槛就定下来，这一次拖动里不再改 */
private enum class DragAxis { NONE, VERTICAL, HORIZONTAL }

/**
 * 日历页显示哪一套（两种视图，见 App.kt 的 MainScreen）。两种视图只管日历上显示什么、总览看什么：
 * - BILLS 账目视图：账单 + 待办，管理员的操作条是「记待办 / 记一笔」，总览是账目总览
 * - EXPENSES 报销视图：报销单 + 待办，管理员的操作条是「记待办 / 报销费用」，总览是报销总览。
 *   假界面用的也是这一套（数据另生成、不给切），看不出这是个记账的工具
 * 成员的提交入口不跟着视图走：两种视图有的是「记待办 / 提一笔」，只有报销视图的是「记待办 / 报销审核」（见 MemberSubmitEntry）
 */
enum class CalendarMode { BILLS, EXPENSES }

/** 这一条记录在当前视图下显不显示：账目视图不看报销单，报销视图不看账单 */
private fun RecordView.shownIn(mode: CalendarMode): Boolean = when (mode) {
    CalendarMode.BILLS -> !isExpense
    CalendarMode.EXPENSES -> type != "BILL"
}

/** 顶上年月那一行的高度（里面是 48 的图标按钮） */
private val HEADER_ROW_HEIGHT = 48.dp

/** 切换视图的悬浮窗（见 ViewSwitchFloating）：圆泡本身 46，外面再留一圈好点、好拖 */
private val VIEW_SWITCH_BUBBLE_SIZE = 46.dp
private val VIEW_SWITCH_TOUCH_SIZE = 56.dp
private val VIEW_SWITCH_GAP = 10.dp

/** 展开的面板：圆角矩形（不是两头全圆的胶囊），大小是定死的（两行 + 上下的留白），离屏幕边至少留这么多 */
private val VIEW_OPTION_HEIGHT = 52.dp
private val VIEW_PANEL_PADDING = 8.dp
private val VIEW_PANEL_RADIUS = 20.dp
private val VIEW_OPTION_RADIUS = VIEW_PANEL_RADIUS - VIEW_PANEL_PADDING
private val VIEW_SWITCH_PANEL_WIDTH = 216.dp
private val VIEW_SWITCH_PANEL_HEIGHT = VIEW_OPTION_HEIGHT * 2 + VIEW_PANEL_PADDING * 2
private val VIEW_SWITCH_EDGE = 12.dp

/** 悬浮窗上一次停的地方（贴的哪条边、离顶多高）。换页签再回来还在那儿；App 重启回到默认的地方 */
private object ViewSwitchAnchor {
    var atRight = true

    /** 占整个页面高度的比例；没拖过时是无穷大 */
    var yFraction = Float.POSITIVE_INFINITY
}

/**
 * 竖横锁定的拖动跟踪。手指一动过系统认的「拖动门槛」就先定方向：竖着为主定成竖、横着为主定成横，
 * 这一次拖动里不再改——所以不会出现「月历一边收、月份一边翻」。只在 Initial 阶段读事件，没定方向之前不拦（点击照常）。
 * - 定成竖：onVertical 不为空就接管——canStart 认这个方向现在能收 / 能展才真的跟手：之后手指每挪一下回调一次
 *   onVertical（自按下起、扣掉门槛那一段的竖向位移，px），松手 onDragEnd 带着竖向速度（px/s）。
 *   不接管（比如摊开着还在往下拖）也照样拦，只是什么都不做。onVertical 为空（列表上）：竖向的不拦，交给列表自己滚
 * - 定成横：横着挪过 threshold 回调一次 onHorizontal（往左 = true）。定了横向的拖动整段都拦下来
 *   （下面的列表不会跟着抖）；passHorizontal 为 true 时横向的不拦，交给下面的横向分页自己跟手（格子跟着手指走）
 * 拦的只是手指按着时的移动，抬手那一下从不拦——拦了的话分页 / 列表自己的滚动检测会卡在「等下一回」，紧接着的第一次滑动就没了。
 * 每一次拖动结束（接没接管都一样）回调 onGestureEnd。回调总是取最新的，界面刷新不会让拖到一半的手势丢掉
 */
@Composable
private fun Modifier.axisDrag(
    onVertical: ((Float) -> Unit)?,
    canStart: (Float) -> Boolean,
    onStart: () -> Unit,
    onDragEnd: (Float) -> Unit,
    onHorizontal: (left: Boolean) -> Unit,
    onGestureEnd: () -> Unit,
    threshold: Dp = 48.dp,
    passHorizontal: Boolean = false,
): Modifier {
    val vertical by rememberUpdatedState(onVertical)
    val can by rememberUpdatedState(canStart)
    val start by rememberUpdatedState(onStart)
    val end by rememberUpdatedState(onDragEnd)
    val horizontal by rememberUpdatedState(onHorizontal)
    val gestureEnd by rememberUpdatedState(onGestureEnd)
    return pointerInput(threshold) {
        val limit = threshold.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var axis = DragAxis.NONE
            var taken = false
            var paged = false
            // 自按下起累计的位移。用一段段的位移累加，不用「当前位置 − 按下位置」：详情栏的标题和空着的那一块
            // 会随着收 / 展自己上下挪，当前位置是相对它自己的，它一挪减出来的就不对了
            var dx = 0f
            var dy = 0f
            // 接管那一刻手指已经挪过门槛那一段：扣掉它，收 / 展从这一刻起跟手
            var base = 0f
            // 最近 100ms 的采样（毫秒，累计竖向位移），松手时算速度
            val samples = ArrayList<Pair<Long, Float>>()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val pressed = change.pressed
                if (pressed) {
                    val delta = change.positionChangeIgnoreConsumed()
                    dx += delta.x
                    dy += delta.y
                    samples += change.uptimeMillis to dy
                    while (samples.size > 2 && samples.last().first - samples.first().first > 100) samples.removeAt(0)
                }
                val takesVertical = vertical != null
                if (axis == DragAxis.NONE) {
                    val slop = viewConfiguration.touchSlop
                    if (abs(dy) >= slop || abs(dx) >= slop) {
                        if (abs(dy) > abs(dx)) {
                            axis = DragAxis.VERTICAL
                            if (takesVertical && can(dy)) {
                                taken = true
                                base = sign(dy) * slop
                                start()
                            }
                        } else {
                            axis = DragAxis.HORIZONTAL
                        }
                    }
                } else if (axis == DragAxis.HORIZONTAL) {
                    if (!paged && pressed && abs(dx) >= limit) {
                        paged = true
                        horizontal(dx < 0)
                    }
                }
                // 方向定了就拦住之后按着时的移动：竖向（onVertical 不为空时，接没接管都拦，横着为主的斜滑才不会被
                // 分页当成翻月）和横向（格子上的横向交给分页自己跟手，不拦）
                val locks = when (axis) {
                    DragAxis.VERTICAL -> takesVertical
                    DragAxis.HORIZONTAL -> !passHorizontal
                    DragAxis.NONE -> false
                }
                if (pressed && locks) change.consume()
                if (taken && pressed) vertical?.invoke(dy - base)
                if (!pressed) break
            }
            val vy = if (samples.size >= 2) {
                val dt = samples.last().first - samples.first().first
                if (dt > 0) (samples.last().second - samples.first().second) * 1000f / dt else 0f
            } else {
                0f
            }
            if (taken) end(vy)
            gestureEnd()
        }
    }
}

/**
 * 月历里的一行（星期标题或某一周）：fraction 是现在露出多高（0 ~ 1），由外面的收起进度给。
 * 里面的内容始终保持自己的高度、从顶部开始画，多出来的裁掉——所以收起、展开时看到的是被「卷」进去的过程。
 * fraction 到排版阶段才读：手指挪一下只重新排版这一块，不重组
 */
@Composable
private fun GridCell(fraction: () -> Float, height: Dp, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val h = (height.roundToPx() * fraction().coerceIn(0f, 1f)).roundToInt()
                val placeable = measurable.measure(
                    Constraints(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth, minHeight = h, maxHeight = h),
                )
                layout(constraints.maxWidth, h) { placeable.place(0, 0) }
            }
            .clipToBounds(),
    ) {
        Box(Modifier.height(height)) { content() }
    }
}

/** 行高随行数加高：3 行以内 74，4 行 90 */
private fun rowHeightFor(lanes: Int): Dp =
    maxOf(ROW_HEIGHT, BAR_TOP + BAR_HEIGHT * lanes + BAR_GAP * (lanes - 1) + 4.dp)

/** 一个月的格子怎么排：几周、每周多高、最多排几行、每天的事件落在哪一行 */
private class MonthLayout(
    val weeks: List<List<LocalDate?>>,
    val rowHeight: Dp,
    val maxLanes: Int,
    val placements: List<List<Pair<WeekEvent, Int>>>,
)

private fun monthLayout(month: LocalDate, records: List<RecordView>): MonthLayout {
    val weeks = DateUtil.monthGrid(month).chunked(7)
    val expanded = expandedFor(month, records)
    // 每周各事件落在哪一行；6 行的月份下方空间紧，最多排 3 行，其余月份 4 行，再多的折叠成 +N
    val maxLanes = if (weeks.size >= 6) 3 else 4
    val placements = weeks.map { layoutWeek(it, expanded, maxLanes) }
    val lanesNeeded = (placements.maxOfOrNull { w -> w.maxOfOrNull { it.second } ?: -1 } ?: -1) + 1
    return MonthLayout(weeks, rowHeightFor(minOf(lanesNeeded, maxLanes)), maxLanes, placements)
}

/**
 * 月历分页里的一页，就是一个月的日期格子（星期标题在分页外面，不跟着滑）。
 * selected 是当前页上选中的那一天；相邻的月份不是当前页，传 null（不高亮）。
 * collapse 是外面的收起进度（排版阶段才读）：收起成一行时留的是 selected（没有就看这个月的「同一天」）所在的那一周，
 * 两边翻过来正好接上
 */
@Composable
private fun MonthPage(
    month: LocalDate,
    records: List<RecordView>,
    selected: LocalDate?,
    collapse: () -> Float,
    onSelect: (LocalDate) -> Unit,
) {
    val layout = remember(month, records) { monthLayout(month, records) }
    val keepIndex = layout.weeks.indexOfFirst { week -> week.any { it == (selected ?: month) } }.coerceAtLeast(0)

    // 分页里的一页是个盒子，几周要自己竖着摞起来
    Column(Modifier.fillMaxWidth()) {
        layout.weeks.forEachIndexed { i, week ->
            GridCell(fraction = { if (i == keepIndex) 1f else 1f - collapse() }, height = layout.rowHeight) {
                WeekRow(
                    week = week,
                    placed = layout.placements[i],
                    maxLanes = layout.maxLanes,
                    rowHeight = layout.rowHeight,
                    selected = selected,
                    onSelect = { it?.let(onSelect) },
                )
            }
        }
    }
}

/** 月历分页里「今天」所在的页号。页号没有上下限，往两边都能一直翻，所以放在一个很大的数的正中间 */
private const val HOME_PAGE = 1 shl 30

/**
 * 并行拉几个月的账单和待办。哪个月失败就跳过哪个月（onFailed 里报告），不让一个月拖住整页；
 * 会话失效、页面被切走照常往上抛
 */
private suspend fun loadMonths(
    repo: OneRepository,
    keys: List<String>,
    onFailed: (String) -> Unit,
): Map<String, List<RecordView>> = coroutineScope {
    keys.map { key ->
        async {
            try {
                key to repo.recordsMonth(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: Exception) {
                onFailed(key)
                null
            }
        }
    }.awaitAll().filterNotNull().toMap()
}

/** 这个月的月历网格里，重复待办展开成每一次之后、真正会落进网格的记录。
 *  首尾两周带着上月/下月的几天（网格里是空位），范围按整周的头尾算 */
private fun expandedFor(month: LocalDate, records: List<RecordView>): List<RecordView> {
    val weeks = DateUtil.monthGrid(month).chunked(7)
    val firstLead = weeks.first().indexOfFirst { it != null }
    val lastTail = weeks.last().indexOfLast { it != null }
    val from = weeks.first()[firstLead]!!.minus(firstLead, DateTimeUnit.DAY)
    val to = weeks.last()[lastTail]!!.plus(6 - lastTail, DateTimeUnit.DAY)
    return expandRecurring(records, from, to)
}

/**
 * 日历（苹果日历式）：事件横条直接画在行画布上。
 * - 账单：转账日与还款日各一条，同一天合并成一条，条上一律只显示金额（文字只留给待办）。
 *   同一天、同一个关联人的账单再合成一条，金额相加（合并只是为了看着省事，底下的记录还是各管各的）。
 *   转账日的条按结算状态着色（未结算紫 / 已结算绿），还款日的条按还款状态着色（未还款红 / 已还款绿），
 *   两个状态相互独立。成员端不展示还款日和状态，只看得到中性灰蓝的转账条
 * - 报销单（报销视图）：按报销日期各一条，条上是金额，待结算紫 / 已结算绿；同一天的也不合并
 * - 待办：紫色横条显示名称；跨天待办连成一条直线；重复待办按规则在每一天各出一次，完成了的那一次变淡
 * - 事件按天找空位逐行紧挨堆叠，不留空行；没完成的（未结算 / 未还款 / 报销单待结算）排在每天最上面，两种视图都一样
 * - 点格子查看下方「详情条目」；点条目打开条目详情；卡片上可以直接「标记已结 / 已还」，
 *   合并的卡片（MergedBillCard）点状态按钮里面所有账单一起变；
 *   底部固定操作条双入口：记待办 / 记一笔（报销视图里是报销费用；成员是提一笔，见 MemberSubmitEntry），不悬浮、不压卡片；
 *   顶部「账目总览」（报销视图里是「报销总览」）按周期（上月 29 日 ~ 本月 28 日）看总的数和按人的统计
 * - 在两种视图之间来回切：一个能拖着走的圆泡（见 ViewSwitchFloating），没拖过时贴着屏幕右边、和「详情条目」那一行对齐，
 *   拖过松手就贴到近的那条边；点一下，朝屏幕里面冒出一块面板才列出两种视图。只在日历页上有；只有报销视图的成员、还有假界面里没有
 * - 翻月：月历是一个月一页的横向分页，日期格子跟着手指走，松手过了半页才翻过去（和别的日历软件一样）；
 *   两边各一个月的数据提前备好。顶上年月那一行、下面的列表上左右滑也能翻月（那种是整页滑过去）
 * - 其他手势（月历、顶上年月那一行、「详情条目」的标题、空着的那块和列表上都行，底部两个按钮除外）：
 *   往上拖 = 月历收缩成一行，只留选中的那一天所在的那一周（默认选中的是今天），下面的详情顶上来、照常滚动；
 *   往下拖 = 复原。都是跟手的：手指挪多少月历收多少，松手再按甩的劲儿停到摊开或收起。
 *   手指一动过系统的门槛就先定方向：竖着为主这一次只收 / 展，横着为主这一次只翻月，不会两个一起来。
 *   在列表上往上拖是先收月历、收到底了列表才滚；收着的时候往下拖是列表先滚回顶部、到了顶再把月历展回来。
 *   月历收着的时候列表不下拉刷新（往下滑是展开月历），摊开着的时候照旧可以下拉刷新
 */
@Composable
fun CalendarScreen(
    repo: OneRepository,
    refreshTick: Int,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    /** 传当前选中的日期：先点格子再记，表单的日期直接就是那一天的 */
    onAddBill: (LocalDate) -> Unit,
    onAddTodo: (LocalDate) -> Unit,
    isAdmin: Boolean = false,
    ownPersonId: Long? = null,
    /** 能不能用账目视图（管理员都能）。成员两种视图都有时，底部是会展开的「提一笔」；只有报销视图时直接就是报销 */
    hasBillView: Boolean = isAdmin,
    /** 记账 / 报销两种视图（见 [CalendarMode]） */
    mode: CalendarMode = CalendarMode.BILLS,
    /** 报销视图里点「报销费用」：传当前选中的日期，表单的日期直接就是那一天的 */
    onAddExpense: (LocalDate) -> Unit = {},
    /** 切到另一种视图（能用账目视图的账号才有，见 [CalendarMode]）；null = 不给切 */
    onToggleView: (() -> Unit)? = null,
    /** date = 待办「哪一天的那一次」（重复待办点开的是某一次，不是整串的第一天）；账单传 null */
    onOpenRecord: (recordId: Long, entry: BillEntry, date: String?) -> Unit = { _, _, _ -> },
    onChanged: () -> Unit = {},
) {
    // 今天在 HOME_PAGE 那一页；别的页 = 这个月的同一个日子往前 / 往后数几个月
    val startMonth = remember { DateUtil.today() }
    fun monthOf(page: Int): LocalDate = DateUtil.addMonths(startMonth, page - HOME_PAGE)
    val pager = rememberPagerState(initialPage = HOME_PAGE) { Int.MAX_VALUE }
    // 翻到哪一页了：拖着的时候过了半页就算翻过去，顶上的年月、下面的详情跟着换
    var page by remember { mutableIntStateOf(HOME_PAGE) }
    val month = monthOf(page)
    var selected by remember { mutableStateOf(DateUtil.today()) }
    /** 各个月的记录（服务端给的账单、报销单、待办都在一起）。当前月和它两边各一个月都提前备好，翻过去不用等 */
    var recordsByMonth by remember { mutableStateOf<Map<String, List<RecordView>>>(emptyMap()) }
    // 当前视图下看得到的那几种（切换视图时已经加载过的月份不用重拉）
    val records = (recordsByMonth[DateUtil.monthKey(month)] ?: emptyList()).filter { it.shownIn(mode) }
    var refreshing by remember { mutableStateOf(false) }
    var showOverview by remember { mutableStateOf(false) }
    /**
     * 收起的进度：0 = 整个月摊开，1 = 只剩一行（选中日期所在的那一周），给下面的详情腾地方。
     * 拖的时候直接改它；它只在排版阶段被读，手指挪一下版面跟一下，不重组。松手再动画到 0 或 1
     */
    val collapse = remember { mutableFloatStateOf(0f) }
    /** 算不算收着（返回键、下拉刷新看这个）：过半算 */
    val collapsed by remember { derivedStateOf { collapse.floatValue > 0.5f } }
    /** 这一下拖动是在把月历展回来：手指抬起之前不让列表下拉刷新（展到一半刷新已经恢复可用，不挡会突然跳一下） */
    var pullBlocked by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    /** 接管拖动那一刻的进度（放在 remember 里：拖到一半界面重组，它不能丢） */
    val dragFrom = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    /** 详情条目里展开着的那张合并卡片（一次只展开一张） */
    var expandedKey by remember { mutableStateOf<String?>(null) }
    /** 「详情条目」那一行现在多高（px）：切换视图的悬浮窗要和它对齐 */
    var detailTitleHeight by remember { mutableIntStateOf(0) }
    /** 切换视图的悬浮窗展开着 */
    var viewSwitchOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 翻到新一页：选中日换成那个月的「同一天」（回到今天那一页就是今天），和点箭头翻月一个效果
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { p ->
            page = p
            selected = monthOf(p)
        }
    }

    // 当前月和两边各一个月一起拉；翻月、数据有变动（refreshTick）时都重拉这三个月
    LaunchedEffect(page, refreshTick) {
        val keys = ((page - 1)..(page + 1)).map { DateUtil.monthKey(monthOf(it)) }
        try {
            val fresh = loadMonths(repo, keys) {
                showMessage(
                    when (mode) {
                        CalendarMode.EXPENSES -> "有月份的报销和待办没加载出来，下拉可以重试"
                        CalendarMode.BILLS -> "有月份的账目没加载出来，下拉可以重试"
                    },
                )
            }
            // 只留着前后三个月的，翻得再远也不会越攒越多
            val keep = ((page - 3)..(page + 3)).map { DateUtil.monthKey(monthOf(it)) }.toSet()
            recordsByMonth = (recordsByMonth + fresh).filterKeys { it in keep }
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        }
    }
    // 换了一天，上一张展开的卡片收起来
    LaunchedEffect(selected) { expandedKey = null }

    /** 某一笔账 / 待办在服务端改过了：所有加载过的月份里它的那份都换成新的 */
    fun replaceRecord(updated: RecordView) {
        recordsByMonth = recordsByMonth.mapValues { (_, list) -> list.map { if (it.id == updated.id) updated else it } }
    }

    if (showOverview) {
        // 日历停在当月就看当前这一期（上月 29 日 ~ 本月 28 日）；停在别的月份就看那个月的 28 日收尾的那一期
        val initialPeriod = remember(month) {
            val today = DateUtil.today()
            if (DateUtil.monthKey(month) == DateUtil.monthKey(today)) BillPeriod.containing(today) else BillPeriod.ending(month)
        }
        if (mode == CalendarMode.EXPENSES) {
            ExpenseOverviewScreen(
                initialPeriod = initialPeriod,
                onClose = { showOverview = false },
                repo = repo,
                isAdmin = isAdmin,
                setBusy = setBusy,
                showMessage = showMessage,
                onSessionExpired = onSessionExpired,
                onChanged = onChanged,
                onOpenRecord = { onOpenRecord(it, BillEntry.TRANSFER, null) },
                refreshTick = refreshTick,
            )
        } else {
            BillOverviewScreen(
                initialPeriod = initialPeriod,
                showRepay = isAdmin,
                // 成员在总览里只看自己名下的账
                ownPersonId = ownPersonId,
                onClose = { showOverview = false },
                repo = repo,
                isAdmin = isAdmin,
                setBusy = setBusy,
                showMessage = showMessage,
                onSessionExpired = onSessionExpired,
                onChanged = onChanged,
                // 总览里一张卡是一整笔账，点开看转账日条目
                onOpenRecord = { onOpenRecord(it, BillEntry.TRANSFER, null) },
                onAddBill = { onAddBill(selected) },
                // 别人改了账、自己改了关联人：总览自己的一份账单也要重新取
                refreshTick = refreshTick,
            )
        }
        return
    }

    /**
     * 报销单在「详情条目」里直接切换结算状态（只有管理员、已通过的才给这个按钮）
     */
    fun toggleExpenseSettled(item: RecordView) {
        val target = item.settlement != "SETTLED"
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val updated = repo.setSettled(item, target)
                replaceRecord(updated)
                showMessage(if (target) "已标记结清" else "已改回待结算")
                onChanged()
            }
        }
    }

    /**
     * 转账日条目上直接切换结算状态（只有管理员、已审核的账单才给这个按钮）；还款状态不受影响。
     * 合并的卡片传里面所有的账单：只要有一笔没结算就全部标成已结，全都结算了就全部改回未结算
     */
    fun toggleSettled(items: List<RecordView>) {
        val target = items.any { it.settlement != "SETTLED" }
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                items.forEach { r ->
                    val updated = repo.setSettled(r, target)
                    replaceRecord(updated)
                }
                showMessage(if (target) "已标记结清" else "已改回未结算")
                onChanged()
            }
        }
    }

    /** 还款日条目上直接切换还款状态；结算状态不受影响。合并的卡片同上 */
    fun toggleRepaid(items: List<RecordView>) {
        val target = items.any { it.repayment != "REPAID" }
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                items.forEach { r ->
                    val updated = repo.setRepaid(r, target)
                    replaceRecord(updated)
                }
                showMessage(if (target) "已标记还款" else "已改回未还款")
                onChanged()
            }
        }
    }

    /** 待办的某一次完成 / 取消完成；重复待办的完成记录按日期挂在同一条记录上 */
    fun toggleDone(record: RecordView, date: String, done: Boolean) {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val updated = repo.setTodoDone(record.id, date, done)
                replaceRecord(record.copy(doneDates = updated.doneDates))
                onChanged()
            }
        }
    }

    val expanded = remember(records, month) { expandedFor(month, records) }

    fun coversDay(r: RecordView, prefix: String): Boolean {
        val start = r.occurAt?.take(10) ?: return false
        val end = r.endAt?.take(10)
        return start == prefix || (end != null && prefix > start && prefix <= end)
    }
    fun entriesOn(date: LocalDate): List<DayEntry> {
        val prefix = DateUtil.at(date).take(10)
        val items = mutableListOf<DayItem>()
        expanded.forEach { r ->
            if (r.type == "BILL") {
                val occurPrefix = r.occurAt?.take(10)
                val repayPrefix = r.repayAt?.take(10)
                val repayToday = repayPrefix == prefix
                // 转账与还款同一天的账单也分两张卡：转账卡带结算、还款卡带还款，一张卡只有一个按钮
                if (occurPrefix == prefix) items.add(DayItem(r, repay = false))
                if (repayToday) items.add(DayItem(r, repay = true))
            } else if (r.isExpense) {
                // 报销单只有报销日期一个条目，带结算状态
                if (r.occurAt?.take(10) == prefix) items.add(DayItem(r, repay = false))
            } else if (coversDay(r, prefix)) {
                items.add(DayItem(r, repay = false))
            }
        }
        // 按当天时间先后排列
        fun timeOf(item: DayItem) = (if (item.repay) item.record.repayAt else item.record.occurAt) ?: ""
        val sorted = items.sortedWith(compareBy<DayItem> { timeOf(it) }.thenBy { it.record.id })
        // 同一天、同一个关联人的账单合成一张卡（转账的 和 还款的各合各的）；待办、报销单一张一条，不合并
        return sorted.groupBy { if (it.record.type == "BILL") Pair(it.repay, it.record.personName) else it }
            .values
            .map { group -> DayEntry(group.map { it.record }, group.first().repay) }
    }

    /** 左右滑一下 = 翻一页（整页滑过去） */
    fun goTo(delta: Int) {
        scope.launch { pager.animateScrollToPage(pager.settledPage + delta) }
    }

    fun goToday() {
        selected = DateUtil.today()
        scope.launch {
            // 隔了好几个月就直接跳过去，一页页翻太慢
            if (abs(pager.settledPage - HOME_PAGE) > 1) pager.scrollToPage(HOME_PAGE) else pager.animateScrollToPage(HOME_PAGE)
        }
    }

    val layout = remember(month, records) { monthLayout(month, records) }
    // 摊开 = 星期标题 + 整月的几周，收着 = 只留一行。5 行的月份和 6 行的月份高度不一样：换页的时候平滑地变
    val fullH by animateDpAsState(WEEKDAY_HEIGHT + layout.rowHeight * layout.weeks.size, label = "calFull")
    val collapsedH by animateDpAsState(layout.rowHeight, label = "calCollapsed")

    /**
     * 切换视图的悬浮窗贴着的那一行（「详情条目」）：它的顶离页面顶多远、它多高，都是 px。
     * 顶 = 年月那一行 + 星期标题（跟着收起进度变矮）+ 月历现在的高度。
     * 这两个只在排版阶段读：月历收 / 展的时候这一行跟着上下挪，悬浮窗也跟着走，不用重组
     */
    val detailLineTop: () -> Int = {
        with(density) {
            val c = collapse.floatValue
            val weekday = (WEEKDAY_HEIGHT.toPx() * (1f - c)).roundToInt()
            val single = collapsedH.roundToPx()
            val full = fullH.roundToPx()
            HEADER_ROW_HEIGHT.roundToPx() + weekday + (single + (full - single) * (1f - c)).roundToInt()
        }
    }
    val detailLineHeight: () -> Int = { detailTitleHeight }

    /** 从摊开到收成一行一共要走多远（px）：手指挪这么多，月历正好收完 */
    fun travelPx(): Float = with(density) { (fullH - collapsedH).toPx() }

    /** 松手后动画到摊开（0）或收着（1） */
    fun settleTo(target: Float) {
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(collapse.floatValue, target, animationSpec = tween(240)) { v, _ -> collapse.floatValue = v }
        }
    }

    /**
     * 松手停到哪：顺着甩的劲儿有点速度（150dp/秒以上）就直接收到底 / 展到底——轻轻一划也算；
     * 不然已经收 / 展过三成的算数，不到的弹回去
     */
    fun settle(velocityDp: Float) {
        val p = collapse.floatValue
        settleTo(
            when {
                velocityDp < -150f -> 1f
                velocityDp > 150f -> 0f
                p >= 0.3f -> 1f
                else -> 0f
            },
        )
    }

    /** 竖向拖动能不能接管：摊开着只有往上能收，收着只有往下能展；别的方向不接管（但方向照样锁住） */
    val canStart: (Float) -> Boolean = { dy -> if (dy < 0) collapse.floatValue < 1f else collapse.floatValue > 0f }
    val onStart: () -> Unit = {
        dragFrom.floatValue = collapse.floatValue
        settleJob?.cancel()
        pullBlocked = true
    }
    /** 接管之后手指挪了 dy（px）：月历 1:1 地收 / 展 */
    val onVertical: (Float) -> Unit = { dy -> collapse.floatValue = (dragFrom.floatValue - dy / travelPx()).coerceIn(0f, 1f) }
    val onDragEnd: (Float) -> Unit = { vy -> settle(with(density) { vy.toDp() }.value) }
    val onGestureEnd: () -> Unit = { pullBlocked = false }

    /**
     * 列表上的竖向拖动（列表自己的滚动经过这里）：往上、月历还没收到底，这一下先拿去收月历，列表不动，
     * 收到底了以后才轮到列表滚；收着的时候往下，列表先滚回顶部，到了顶还在往下，剩下的拿去把月历展回来。
     * 月历只收 / 展到一半就松手：自己按这股劲儿停到 0 或 1，劲儿不给列表
     */
    val listConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val p = collapse.floatValue
                val travel = travelPx()
                if (source == NestedScrollSource.UserInput && travel > 0f && available.y < 0 && p < 1f) {
                    settleJob?.cancel()
                    val used = minOf(-available.y, travel * (1f - p))
                    collapse.floatValue = p + used / travel
                    return Offset(0f, -used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val p = collapse.floatValue
                val travel = travelPx()
                if (source == NestedScrollSource.UserInput && travel > 0f && available.y > 0 && p > 0f) {
                    settleJob?.cancel()
                    // 这一下是在展月历：手指抬起之前不让列表当成下拉刷新
                    pullBlocked = true
                    val used = minOf(available.y, travel * p)
                    collapse.floatValue = p - used / travel
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val p = collapse.floatValue
                if (p > 0f && p < 1f) {
                    settle(with(density) { available.y.toDp() }.value)
                    return available
                }
                return Velocity.Zero
            }

            // 往下甩列表、甩到顶还剩劲儿：顺势把月历展回来
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val left = with(density) { available.y.toDp() }.value
                if (collapse.floatValue > 0f && left > 150f) {
                    settleTo(0f)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 收缩着月历时返回键先复原，而不是退出 App
        BackHandler(enabled = collapsed) { settleTo(0f) }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            // 顶上年月这一行 + 星期标题：不跟着手指滑，左右滑一下翻一页
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 手指往左划是看下个月，往右划是看上个月（和顶上两个箭头一个意思）
                    .axisDrag(onVertical, canStart, onStart, onDragEnd, { goTo(if (it) 1 else -1) }, onGestureEnd),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = { goTo(-1) }) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = "上月")
                    }
                    // 年月跟着翻页的方向滑进滑出：往后翻新的从右边进来，往回翻从左边进来
                    AnimatedContent(
                        targetState = month,
                        transitionSpec = {
                            val forward = targetState > initialState
                            (slideInHorizontally { if (forward) it else -it } + fadeIn()) togetherWith
                                (slideOutHorizontally { if (forward) -it else it } + fadeOut())
                        },
                        label = "monthLabel",
                        modifier = Modifier.weight(1f),
                    ) { m ->
                        Text(
                            "${m.year} 年 ${m.monthNumber} 月",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    TextButton(
                        onClick = { showOverview = true },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        // 渐变画在这段文字自己的宽度上：从紫过渡到琥珀
                        Text(
                            if (mode == CalendarMode.EXPENSES) "报销总览" else "账目总览",
                            style = MaterialTheme.typography.labelLarge.copy(
                                brush = Brush.horizontalGradient(OnePalette.colors.overviewEntry),
                            ),
                        )
                    }
                    TextButton(
                        onClick = { goToday() },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) { Text("今天") }
                    IconButton(onClick = { goTo(1) }) {
                        Icon(Icons.Outlined.ChevronRight, contentDescription = "下月")
                    }
                }

                // 收缩时星期标题的高度收到 0，下面的详情平滑地顶上来
                GridCell(fraction = { 1f - collapse.floatValue }, height = WEEKDAY_HEIGHT) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Text(d, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // 月历：一个月一页，横向分页。在这上面竖着拖是「收成一行 / 复原」（跟手），
            // 横着拖由分页自己处理（格子跟着手指走）。方向一开门就定了，所以两边不会抢
            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxWidth()
                    // 高度跟着收起进度走：摊开 = 星期标题 + 几周，收着 = 一行。在这里读进度，拖的时候只重新排版
                    .layout { measurable, constraints ->
                        val full = fullH.roundToPx()
                        val single = collapsedH.roundToPx()
                        val h = (single + (full - single) * (1f - collapse.floatValue)).roundToInt()
                        val placeable = measurable.measure(
                            Constraints(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth, minHeight = h, maxHeight = h),
                        )
                        layout(constraints.maxWidth, h) { placeable.place(0, 0) }
                    }
                    .axisDrag(onVertical, canStart, onStart, onDragEnd, {}, onGestureEnd, passHorizontal = true),
            ) { p ->
                val pageMonth = monthOf(p)
                MonthPage(
                    month = pageMonth,
                    // 相邻的月份也要按视图过滤：不然切了视图，格子里的条还是原来那几种
                    records = (recordsByMonth[DateUtil.monthKey(pageMonth)] ?: emptyList()).filter { it.shownIn(mode) },
                    // 只有当前这一页有选中的日子；两边的是相邻月份，翻过去之前不高亮
                    selected = if (p == page) selected else null,
                    collapse = { collapse.floatValue },
                    onSelect = { selected = it },
                )
            }

            // 「详情条目」的标题 + 列表：竖着拖是收起 / 复原（跟手），横着拖翻一页
            Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val dayList = entriesOn(selected)
                // 这一行多高记下来：切换视图的悬浮窗要和它对齐（见下面的 detailLine）
                Row(
                    Modifier.fillMaxWidth().onGloballyPositioned { detailTitleHeight = it.size.height },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${DateUtil.day(selected)} · 详情条目",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 10.dp, bottom = 6.dp)
                            .axisDrag(onVertical, canStart, onStart, onDragEnd, { goTo(if (it) 1 else -1) }, onGestureEnd),
                    )
                }
                if (dayList.isEmpty()) {
                    // 没有列表的时候这一块撑到底，把底部操作条压到最下面；在上面拖和在标题上拖一样
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .axisDrag(onVertical, canStart, onStart, onDragEnd, { goTo(if (it) 1 else -1) }, onGestureEnd),
                    ) {
                        Column {
                            Text(
                                "这一天没有条目",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                            // 整个月都是空的：说清楚为什么空、下一步去哪（成员只看得到与自己相关的账，新成员进来就是一片空白）
                            if (records.isEmpty()) {
                                Text(
                                    when (mode) {
                                        CalendarMode.EXPENSES ->
                                            if (isAdmin) "本月还没有报销和待办。点下方「报销费用」或「记待办」开始"
                                            else "本月还没有报销和待办。提交报销并通过审核后会显示在这里，也可以先记一条待办"
                                        else ->
                                            if (isAdmin) "本月还没有账目和待办。点下方「记一笔」或「记待办」开始"
                                            else "这个月还没有与你相关的账目。管理员登记与你相关的账单后会显示在这里；你也可以自己提交账单，审核通过后记入日历"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (!isAdmin && mode == CalendarMode.BILLS) {
                                    TextButton(
                                        onClick = { onAddBill(selected) },
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                    ) { Text("提交账单") }
                                }
                            }
                        }
                    }
                } else {
                    // 撑满到操作条为止的剩余高度：操作条才会一直贴在底部（卡片少的时候也是）
                    val pullState = rememberPullToRefreshState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            // 列表上竖着拖交给列表自己滚（经过上面的嵌套滚动：先收 / 展月历，剩下的才滚列表）；
                            // 这里只管横着拖翻页——定了横向以后事件都拦下来，列表不会跟着抖
                            .axisDrag(null, canStart, onStart, onDragEnd, { goTo(if (it) 1 else -1) }, onGestureEnd)
                            .nestedScroll(listConnection)
                            .pullToRefresh(
                                isRefreshing = refreshing,
                                state = pullState,
                                // 月历收着的时候不下拉刷新：这时候往下滑是把月历展开，不是刷新
                                enabled = !collapsed && !pullBlocked,
                                onRefresh = {
                                    scope.launch {
                                        refreshing = true
                                        try {
                                            val keys = ((page - 1)..(page + 1)).map { DateUtil.monthKey(monthOf(it)) }
                                            val fresh = loadMonths(repo, keys) { showMessage("刷新失败，请检查网络") }
                                            recordsByMonth = recordsByMonth + fresh
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: SessionExpiredException) {
                                            onSessionExpired()
                                        } catch (_: Exception) {
                                            showMessage("刷新失败，请检查网络")
                                        } finally {
                                            refreshing = false
                                        }
                                    }
                                },
                            ),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(dayList, key = { it.key }) { item ->
                                val kind = if (item.repay) BillEntry.REPAY else BillEntry.TRANSFER
                                val approved = isAdmin && item.record.status == "APPROVED"
                                if (item.record.type == "TODO") {
                                    val done = item.record.doneDates.contains(item.date)
                                    TodoCard(
                                        item.record,
                                        onClick = { onOpenRecord(item.record.id, kind, item.date) },
                                        done = done,
                                        onToggleDone = { toggleDone(item.record, item.date, !done) },
                                    )
                                } else if (item.merged) {
                                    // 同一个人这一天的账合成了一张：点卡片展开看是哪几笔，状态按钮管里面所有的账
                                    MergedBillCard(
                                        records = item.items,
                                        repayment = item.repay,
                                        expanded = expandedKey == item.key,
                                        onToggleExpand = { expandedKey = if (expandedKey == item.key) null else item.key },
                                        onOpenRecord = { onOpenRecord(it.id, kind, null) },
                                    onToggle = if (approved) {
                                        { if (item.repay) toggleRepaid(item.items) else toggleSettled(item.items) }
                                    } else null,
                                    // 展开后每一笔自己的按钮：只切换这一笔
                                    onToggleOne = if (approved) {
                                        { r -> if (item.repay) toggleRepaid(listOf(r)) else toggleSettled(listOf(r)) }
                                    } else null,
                                )
                                } else {
                                    // 转账卡切换结算，还款卡切换还款；报销单（管理员、已通过）切换结算；成员没有这个按钮
                                    val expense = item.record.isExpense
                                    RecordCard(
                                        item.record,
                                        repayment = item.repay,
                                        showSubmitter = isAdmin,
                                        onClick = { onOpenRecord(item.record.id, kind, null) },
                                        onToggle = if (approved) {
                                            {
                                                if (item.repay) {
                                                    toggleRepaid(listOf(item.record))
                                                } else if (expense) {
                                                    toggleExpenseSettled(item.record)
                                                } else {
                                                    toggleSettled(listOf(item.record))
                                                }
                                            }
                                        } else null,
                                    )
                                }
                            }
                        }
                        PullToRefreshDefaults.Indicator(
                            modifier = Modifier.align(Alignment.TopCenter),
                            isRefreshing = refreshing,
                            state = pullState,
                        )
                    }
                }
            }

            // 底部操作条：固定在底栏上方、不随列表滚动，所以不会压住卡片
            // （之前是悬浮在右下角的两个按钮，会挡住月历下面第二张卡的右下角）
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { onAddTodo(selected) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OnePalette.colors.todoFabContainer,
                        contentColor = OnePalette.colors.todoFabContent,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("记待办")
                }
                if (isAdmin) {
                    // 管理员照旧：报销视图里是「报销费用」，账目视图里是「记一笔」
                    Button(
                        onClick = { if (mode == CalendarMode.EXPENSES) onAddExpense(selected) else onAddBill(selected) },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OnePalette.colors.billFabContainer,
                            contentColor = OnePalette.colors.billFabContent,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        // 报销是带单子的，用票据图标
                        Icon(
                            if (mode == CalendarMode.EXPENSES) Icons.Outlined.ReceiptLong else Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (mode == CalendarMode.EXPENSES) "报销费用" else "记一笔")
                    }
                } else {
                    // 成员：提交的入口不跟着日历的视图走（和审核页一样，账单、报销单不分家），见 MemberSubmitEntry
                    Box(Modifier.weight(1f)) {
                        MemberSubmitEntry(
                            hasBillView = hasBillView,
                            onBill = { onAddBill(selected) },
                            onExpense = { onAddExpense(selected) },
                        )
                    }
                }
            }
        }

        // 切换视图的悬浮窗（见 ViewSwitchFloating）。只有能用账目视图的账号才有，假界面里没有
        if (onToggleView != null) {
            // 展开着的时候点哪儿都先收回去（这一下不给下面的月历和列表）；底下的内容淡淡地压暗一点，面板像是浮在上面
            if (viewSwitchOpen) {
                val dim by animateFloatAsState(0.07f, tween(160), label = "dim")
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = dim))
                        .pointerInput(Unit) { detectTapGestures { viewSwitchOpen = false } },
                )
            }
            ViewSwitchFloating(
                expenseView = mode == CalendarMode.EXPENSES,
                expanded = viewSwitchOpen,
                onOpen = { viewSwitchOpen = true },
                onClose = { viewSwitchOpen = false },
                onSwitch = {
                    viewSwitchOpen = false
                    onToggleView()
                },
                lineTop = detailLineTop,
                lineHeight = detailLineHeight,
            )
        }
    }
}

/**
 * 成员日历底部的提交入口（管理员不走这里，管理员的按钮照旧）。提交什么不跟着日历的视图走，
 * 和审核页一样账单、报销单不分家：
 * - 两种视图都有的成员：「提一笔」，点一下在按钮上方展开两个选项——「账目审核」进账单表单、「报销审核」进报销表单
 * - 只有报销视图的成员：提不了账单，这个按钮直接就是「报销审核」，点进去就是报销表单
 */
@Composable
private fun MemberSubmitEntry(hasBillView: Boolean, onBill: () -> Unit, onExpense: () -> Unit) {
    if (!hasBillView) {
        Button(
            onClick = onExpense,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = OnePalette.colors.billFabContainer,
                contentColor = OnePalette.colors.billFabContent,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Icon(Icons.Outlined.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("报销审核")
        }
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        Button(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = OnePalette.colors.billFabContainer,
                contentColor = OnePalette.colors.billFabContent,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("提一笔")
        }
        // 菜单贴着按钮往上弹：两个选项，点了哪个进哪个表单
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = RoundedCornerShape(18.dp)) {
            DropdownMenuItem(
                text = { Text("账目审核") },
                leadingIcon = { Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null) },
                onClick = { open = false; onBill() },
            )
            DropdownMenuItem(
                text = { Text("报销审核") },
                leadingIcon = { Icon(Icons.Outlined.ReceiptLong, contentDescription = null) },
                onClick = { open = false; onExpense() },
            )
        }
    }
}

/**
 * 日历页上切换视图的悬浮窗（只在这页上有，见 CalendarScreen 的 onToggleView）。
 * 平时是一个能拖着走的圆泡，松手贴到近的那条屏幕边；没拖过的话停在「详情条目」那一行的右边，那一行随月历收起 / 展开上下挪时它跟着走。
 * 点一下，朝屏幕里面冒出一块面板（见 [ViewPanel]）：里面「报销视图 / 账目视图」各一行，点另一种才切过去，
 * 点现在这种、点别处、按返回都只是收回去
 *
 * @param lineTop 「详情条目」那一行的顶离页面顶多远（px），到排版阶段才读
 * @param lineHeight 那一行的高度（px），还没排出来之前是 0
 */
@Composable
private fun ViewSwitchFloating(
    expenseView: Boolean,
    expanded: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onSwitch: () -> Unit,
    lineTop: () -> Int,
    lineHeight: () -> Int,
) {
    // 展开着的时候按返回只是收回去（排在月历收起那个返回处理的后面：后注册的先响应）
    BackHandler(enabled = expanded, onBack = onClose)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchPx = with(density) { VIEW_SWITCH_TOUCH_SIZE.roundToPx() }
    val bubblePx = with(density) { VIEW_SWITCH_BUBBLE_SIZE.roundToPx() }
    val gapPx = with(density) { VIEW_SWITCH_GAP.roundToPx() }
    val edgePx = with(density) { VIEW_SWITCH_EDGE.roundToPx() }
    val panelW = with(density) { VIEW_SWITCH_PANEL_WIDTH.roundToPx() }
    val panelH = with(density) { VIEW_SWITCH_PANEL_HEIGHT.roundToPx() }
    // 这一块（整个日历页）和圆泡上一次放的地方，都是 px
    val area = remember { IntArray(2) }
    val placed = remember { FloatArray(2) }
    // 圆泡左上角：拖过之后记在这儿。还没拖过时是 NaN，这时按默认的地方放（见下面 placement）
    val x = remember { mutableFloatStateOf(Float.NaN) }
    val y = remember { mutableFloatStateOf(Float.NaN) }
    var dragging by remember { mutableStateOf(false) }
    // 面板从圆泡那一头长出来：圆泡在右半边时面板朝左
    var panelLeft by remember { mutableStateOf(true) }

    /** 松手：贴到近的那条边上（横向吸过去，竖向留在松手的高度） */
    fun settle() {
        val (w, h) = area
        val targetX = if (placed[0] + touchPx / 2f < w / 2f) 0f else (w - touchPx).toFloat()
        val targetY = y.floatValue.coerceIn(0f, (h - touchPx).toFloat())
        ViewSwitchAnchor.atRight = targetX > 0f
        ViewSwitchAnchor.yFraction = targetY / h.coerceAtLeast(1)
        val snap = spring<Float>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
        scope.launch { animate(x.floatValue, targetX, animationSpec = snap) { value, _ -> x.floatValue = value } }
        scope.launch { animate(y.floatValue, targetY, animationSpec = snap) { value, _ -> y.floatValue = value } }
    }

    Layout(
        content = {
            AnimatedVisibility(
                visible = expanded,
                // 收着的时候这一块压根不参与测量，所以靠 layoutId 认，不靠顺序（记号要打在这层上：它里面的内容不是这里的直接子节点）
                modifier = Modifier.layoutId(PANEL_ID),
                enter = fadeIn(tween(150)) + scaleIn(
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                    initialScale = 0.8f,
                    transformOrigin = if (panelLeft) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f),
                ),
                exit = fadeOut(tween(110)) + scaleOut(
                    tween(110),
                    targetScale = 0.8f,
                    transformOrigin = if (panelLeft) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f),
                ),
            ) {
                ViewPanel(expenseView, onSwitch, onClose)
            }
            ViewBubble(
                dragging = dragging,
                expanded = expanded,
                onTap = {
                    if (expanded) {
                        onClose()
                    } else {
                        panelLeft = placed[0] + touchPx / 2f >= area[0] / 2f
                        onOpen()
                    }
                },
                onDragStart = {
                    dragging = true
                    // 从它现在显示的地方开始跟手
                    x.floatValue = placed[0]
                    y.floatValue = placed[1]
                    onClose()
                },
                onDrag = { dx, dy ->
                    // 这一块自己是跟着手指挪的：每一段位移直接累加上去，夹在这一页的范围内
                    x.floatValue = (x.floatValue + dx).coerceIn(0f, (area[0] - touchPx).toFloat())
                    y.floatValue = (y.floatValue + dy).coerceIn(0f, (area[1] - touchPx).toFloat())
                },
                onDragEnd = {
                    dragging = false
                    settle()
                },
                modifier = Modifier.layoutId(BUBBLE_ID),
            )
        },
        // 铺满整个日历页，圆泡和面板在上面按位置放。这一层自己没有点按处理，空着的地方不挡下面的东西
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        area[0] = w
        area[1] = h
        // 这一层自己铺满整页，传下来的约束是「多大都要占满」的，不能原样拿去量面板（会撑满一页）；面板的大小是定死的，按它量
        val bubble = measurables.first { it.layoutId == BUBBLE_ID }.measure(Constraints.fixed(touchPx, touchPx))
        val panel = measurables.firstOrNull { it.layoutId == PANEL_ID }?.measure(Constraints.fixed(panelW, panelH))
        layout(w, h) {
            var bx = x.floatValue
            var by = y.floatValue
            if (bx.isNaN() || by.isNaN()) {
                // 没拖过：这个进程里之前停过就回到那儿，不然贴着右边缘、和那一行对齐（那一行还没排出来时先按圆泡的高度算）
                if (ViewSwitchAnchor.yFraction.isFinite()) {
                    bx = if (ViewSwitchAnchor.atRight) (w - touchPx).toFloat() else 0f
                    by = ViewSwitchAnchor.yFraction * h
                } else {
                    val line = lineHeight().takeIf { it > 0 } ?: bubblePx
                    bx = (w - touchPx).toFloat()
                    by = lineTop() + (line - touchPx) / 2f
                }
            }
            bx = bx.coerceIn(0f, (w - touchPx).toFloat())
            by = by.coerceIn(0f, (h - touchPx).toFloat())
            placed[0] = bx
            placed[1] = by
            bubble.place(bx.roundToInt(), by.roundToInt())
            panel?.let {
                // 面板在圆泡旁边、竖向居中，不出这一页
                val bubbleMidX = bx + touchPx / 2f
                val bubbleMidY = by + touchPx / 2f
                val px = if (panelLeft) bubbleMidX - bubblePx / 2f - gapPx - it.width else bubbleMidX + bubblePx / 2f + gapPx
                val py = bubbleMidY - it.height / 2f
                it.place(
                    px.roundToInt().coerceIn(edgePx, (w - it.width - edgePx).coerceAtLeast(edgePx)),
                    py.roundToInt().coerceIn(edgePx, (h - it.height - edgePx).coerceAtLeast(edgePx)),
                )
            }
        }
    }
}

/** ViewSwitchFloating 里两块的记号（见那里的 layoutId） */
private const val BUBBLE_ID = "bubble"
private const val PANEL_ID = "panel"

/**
 * 圆泡：半透明的玻璃——斜向的渐变（青 → 蓝 → 紫），越往下越透，一圈细细的亮边（见 [glass]）。
 * 拖着的时候放大一点，展开着的时候也放大一点。
 * 点按交给 clickable（有无障碍的点击、也有按下去的水波）；拖动自己认：按着挪过系统认的拖动门槛才算拖，
 * 拖动时每一段位移都交给 onDrag，抬手那一下不消费
 */
@Composable
private fun ViewBubble(
    dragging: Boolean,
    expanded: Boolean,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    // 渐变：青 → 蓝 → 紫，斜着过渡，越往下越透。三段都取亮档的饱和色、中间单独给一个蓝：
    // 只拿青和紫两头去混，中间会混成一团灰蓝，隔着半透明的底看着还是一整块青色（用户嫌渐变不明显）。
    // 紫就是这一页待办用的那个紫；顶上「账目总览」那几个字的渐变也是从它出发的
    val purple = OnePalette.colors.todo
    val glassColors = if (dark) {
        listOf(
            Color(0xFF7FE9DC).copy(alpha = 0.68f),
            Color(0xFF64B5F6).copy(alpha = 0.62f),
            purple.copy(alpha = 0.58f),
        )
    } else {
        // 浅色下页面几乎是白的，得实一些颜色才压得住
        listOf(
            Color(0xFF7FE9DC).copy(alpha = 0.8f),
            Color(0xFF64B5F6).copy(alpha = 0.74f),
            purple.copy(alpha = 0.7f),
        )
    }
    // 底子是半透明的，不能用「主题色上面配的那个深色 / 浅色」：照页面自己的文字色走，深色下浅字、浅色下深字，两头都看得清
    val iconTint = scheme.onSurface
    val scale by animateFloatAsState(
        when {
            dragging -> 1.14f
            expanded -> 1.08f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "bubbleScale",
    )
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    Box(
        modifier
            .size(VIEW_SWITCH_TOUCH_SIZE)
            // 贴着屏幕边的时候，靠边的那一半正压在系统的返回手势区上：不让系统抢，不然从那儿开始拖圆泡一动不动、反而返回了
            .excludeSystemGestures()
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dx = 0f
                    var dy = 0f
                    var isDrag = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.positionChange()
                        // 这一块自己是跟着手指挪的，所以用一段段的位移累加
                        dx += delta.x
                        dy += delta.y
                        if (!isDrag && (abs(dx) >= slop || abs(dy) >= slop)) {
                            isDrag = true
                            currentOnDragStart()
                        }
                        if (isDrag && change.pressed) {
                            change.consume()
                            currentOnDrag(delta.x, delta.y)
                        }
                        // 抬手那一下不消费
                        if (!change.pressed) break
                    }
                    if (isDrag) currentOnDragEnd()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(VIEW_SWITCH_BUBBLE_SIZE)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                // 圆泡的投影自己画（见 halo），不用系统的
                .halo(9.dp)
                .glass(CircleShape, glassColors, rim = if (dark) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.5f), shadow = 0.dp)
                .clickable(onClick = currentOnTap)
                .semantics { contentDescription = "切换视图" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.SwapHoriz,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = iconTint,
            )
        }
    }
}

/**
 * 切换视图的圆泡和面板共用的一套质感：斜向的半透明渐变底 + 一圈细细的亮边
 * （颜色都取自页面：主题色和卡片色，见 ViewBubble / ViewPanel）。
 * shadow 是系统的投影：面板的底比较实，用它没事；圆泡太透，系统的投影隔着底能看出多边形的轮廓，
 * 所以圆泡传 0、另用 [halo] 自己画。另外别为它开离屏合成：投影会被裁成节点那一块方块，浅色下四四方方的灰边很明显
 */
private fun Modifier.glass(
    shape: Shape,
    colors: List<Color>,
    rim: Color,
    shadow: Dp,
): Modifier = this
    .shadow(shadow, shape, clip = false)
    .background(Brush.linearGradient(colors), shape)
    .border(1.dp, rim, shape)
    .clip(shape)

/**
 * 圆泡的投影：一圈由深到透明的径向渐变，画在圆泡底下。
 * 不用系统的投影——系统的投影是一小块一小块的多边形拼出来的，隔着半透明的底能看出轮廓（圆泡右下方浮出一块发亮的八边形）；
 * 这一层隔着底只是均匀地暗一点，看不出形状。要和圆泡画在同一个节点上，放大时才跟着一起放大
 */
private fun Modifier.halo(shadow: Dp): Modifier = drawBehind {
    val r = size.minDimension / 2f
    val reach = shadow.toPx() * 1.8f
    val c = center + Offset(0f, shadow.toPx() * 0.4f)
    val radius = r + reach
    drawCircle(
        Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color.Black.copy(alpha = 0.3f),
                0.55f to Color.Black.copy(alpha = 0.18f),
                1f to Color.Black.copy(alpha = 0f),
            ),
            center = c,
            radius = radius,
        ),
        radius = radius,
        center = c,
    )
}

/**
 * 展开的面板：圆角矩形，和圆泡同一套半透明的玻璃底（顶上带一点主题色，往下淡回页面的卡片色），一圈亮边。
 * 里面「报销视图 / 账目视图」各一行，样子照「我」页的行：图标块 + 名字。
 * 现在用的那行底下有一层半透明的主题色（换视图时它从一行滑到另一行）、右边一个勾
 */
@Composable
private fun ViewPanel(expenseView: Boolean, onSwitch: () -> Unit, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(VIEW_PANEL_RADIUS)
    val card = if (dark) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh
    val panelColors = listOf(
        // 深色下压在卡片上要分得开，比菜单再亮一档；浅色下和菜单一样
        lerp(card, scheme.primary, if (dark) 0.12f else 0.07f).copy(alpha = if (dark) 0.96f else 0.97f),
        (if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainer).copy(alpha = if (dark) 0.9f else 0.93f),
    )
    val highlight = Brush.linearGradient(
        listOf(scheme.primary.copy(alpha = if (dark) 0.34f else 0.24f), scheme.primary.copy(alpha = if (dark) 0.12f else 0.08f)),
    )
    Column(
        Modifier
            .size(VIEW_SWITCH_PANEL_WIDTH, VIEW_SWITCH_PANEL_HEIGHT)
            .glass(
                shape,
                panelColors,
                rim = if (dark) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.75f),
                shadow = 14.dp,
            )
            .padding(VIEW_PANEL_PADDING),
    ) {
        Box {
            val highlightTop by animateDpAsState(
                if (expenseView) 0.dp else VIEW_OPTION_HEIGHT,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                label = "highlight",
            )
            // 现在用的那行底下的底色：半透明的主题色，圆角和面板的那一圈对得上
            Box(
                Modifier
                    .offset(y = highlightTop)
                    .fillMaxWidth()
                    .height(VIEW_OPTION_HEIGHT)
                    .background(highlight, RoundedCornerShape(VIEW_OPTION_RADIUS)),
            )
            Column {
                ViewOption("报销视图", Icons.Outlined.ReceiptLong, current = expenseView) {
                    if (expenseView) onClose() else onSwitch()
                }
                ViewOption("账目视图", Icons.Outlined.AccountBalanceWallet, current = !expenseView) {
                    if (expenseView) onSwitch() else onClose()
                }
            }
        }
    }
}

/** 面板里的一种视图：一行，样子照「我」页的行（图标块 + 名字）；现在用的那行右边一个勾弹出来 */
@Composable
private fun ViewOption(label: String, icon: ImageVector, current: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(VIEW_OPTION_HEIGHT)
            .clip(RoundedCornerShape(VIEW_OPTION_RADIUS))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .background(scheme.primaryContainer, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = scheme.primary)
        }
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        AnimatedVisibility(
            visible = current,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(),
        ) {
            Icon(Icons.Outlined.Check, contentDescription = "当前用的", modifier = Modifier.size(20.dp), tint = scheme.primary)
        }
    }
}

/** 「详情条目」里排日子用的一行：同一笔账单在转账日与还款日各一条（同一天也是两张卡） */
private class DayItem(val record: RecordView, val repay: Boolean)

/**
 * 「详情条目」里的一张卡：待办一张一条；同一天、同一个关联人的账单合成一条（金额相加）。
 * repay 区分两种条目：转账日的（带结算状态）/ 还款日的（带还款状态），同一个关联人这两种各合各的
 */
private class DayEntry(val items: List<RecordView>, val repay: Boolean) {
    /** 待办、没合并的账单就是它自己 */
    val record: RecordView get() = items.first()
    val merged: Boolean get() = items.size > 1
    /** 这一条所在的日期（待办 = 那一次的起始日期，完成状态按它记） */
    val date: String = (if (repay) record.repayAt else record.occurAt)?.take(10) ?: ""
    /** 用组里第一笔的 id：数据刷新后还是同一个 key，展开状态不会丢 */
    val key: String get() = "${record.id}-${if (repay) "repay" else date}"
}

/** 周内一条事件横条（已裁剪到本周范围内） */
private class WeekEvent(
    val record: RecordView,
    val startIdx: Int, // 本周内起始天，0..6
    val endIdx: Int, // 本周内结束天（含）
    val trueStart: Boolean, // 真实起点在本周
    val trueEnd: Boolean, // 真实终点在本周
    /** 纯还款条（条上同样是金额，靠还款状态着色）；转账日与还款日同一天时合并成转账那一条，不单独出还款条 */
    val repay: Boolean = false,
    /** 这一条里的账单：同一天、同一个关联人的合成了一条（金额相加）；其余都是只有自己 */
    val records: List<RecordView> = listOf(record),
) {
    /** 条上显示金额的两种（账单、报销单）；待办的条上显示名称、带时钟图标 */
    val isBill: Boolean = record.type != "TODO"
    /** 条上显示的金额：合并的几笔相加 */
    val total: Double get() = records.sumOf { it.amount }
    /** 这一条里的记录是不是都完成了：转账日看结算、还款日看还款（报销单只有结算） */
    val allDone: Boolean get() = records.all { if (repay) it.repayment == "REPAID" else it.settlement == "SETTLED" }
    val isSpan = record.endAt != null
    /** 待办的这一次已经完成：横条变淡 */
    val done = !isBill && record.doneDates.contains(record.occurAt?.take(10))
}

/**
 * 周行排布：每条事件放进它覆盖的日子里第一个空着的行，
 * 所以任何一天的事件都是从第一行起紧挨着往下排，中间不会留空行。
 * 账单在转账日与还款日各占一条（同一天合并为一条）；没完成的（未结算 / 未还款 / 报销单待结算）排在每天最上面，
 * 其次是跨天待办，再是已经完成的，最后是普通待办；
 * 没完成的账单多到把跨天条压到最后一行（maxLanes）时，跨天条改放第一行
 */
private fun layoutWeek(
    week: List<LocalDate?>,
    records: List<RecordView>,
    maxLanes: Int,
): List<Pair<WeekEvent, Int>> {
    // 月初那一周前面是上月的空位：列基准必须是周一，否则整周事件左移一格
    val leadNulls = week.indexOfFirst { it != null }.takeIf { it >= 0 } ?: return emptyList()
    val firstDate = week[leadNulls]!!
    val lastDate = week.filterNotNull().last()
    val base = firstDate.toEpochDays() - leadNulls

    val bills = mutableListOf<WeekEvent>()
    val spans = mutableListOf<WeekEvent>()
    val singles = mutableListOf<WeekEvent>()
    for (r in records) {
        if (r.type == "BILL" || r.isExpense) {
            val occurDate = r.occurAt?.take(10)?.let { LocalDate.parse(it) } ?: continue
            // 报销单只有报销日期一个条目，同一天的也不和别的合并（下面按 id 分组）
            if (r.isExpense) {
                if (occurDate in firstDate..lastDate) {
                    bills.add(WeekEvent(r, (occurDate.toEpochDays() - base).toInt(), (occurDate.toEpochDays() - base).toInt(), true, true))
                }
                continue
            }
            val repayDate = r.repayAt?.take(10)?.let { LocalDate.parse(it) }
            if (occurDate in firstDate..lastDate) {
                val idx = (occurDate.toEpochDays() - base).toInt()
                // 转账日与还款日同一天：合并成一条，不重复占行
                bills.add(WeekEvent(r, idx, idx, true, true))
            }
            if (repayDate != null && repayDate != occurDate && repayDate in firstDate..lastDate) {
                val idx = (repayDate.toEpochDays() - base).toInt()
                bills.add(WeekEvent(r, idx, idx, true, true, repay = true))
            }
            continue
        }
        val occurDate = r.occurAt?.take(10)?.let { LocalDate.parse(it) } ?: continue
        val endDate = r.endAt?.take(10)?.let { LocalDate.parse(it) } ?: occurDate
        if (endDate < firstDate || occurDate > lastDate) continue
        val ev = WeekEvent(
            record = r,
            startIdx = maxOf(0, (occurDate.toEpochDays() - base).toInt()),
            endIdx = minOf(6, (endDate.toEpochDays() - base).toInt()),
            trueStart = occurDate >= firstDate,
            trueEnd = endDate <= lastDate,
        )
        when {
            ev.isSpan -> spans.add(ev)
            else -> singles.add(ev)
        }
    }
    // 同一天、同一个关联人的账单合成一条（金额相加）：转账的和还款的各合各的；报销单各是各的
    val mergedBills = bills
        .groupBy {
            Triple(it.startIdx, it.repay, if (it.record.isExpense) "#${it.record.id}" else it.record.personName)
        }
        .values
        .map { group ->
            val head = group.first()
            if (group.size == 1) head else WeekEvent(head.record, head.startIdx, head.endIdx, true, true, head.repay, group.map { it.record })
        }
        .toMutableList()
    val byStart = compareBy<WeekEvent> { it.startIdx }
        .thenBy { it.endIdx }
        // 同一天：转账条排在还款条之前，各自再按时间先后
        .thenBy { it.repay }
        .thenBy { if (it.repay) it.record.repayAt ?: "" else it.record.occurAt ?: "" }
    mergedBills.sortWith(byStart)
    spans.sortWith(byStart)
    singles.sortWith(byStart)

    fun pack(order: List<WeekEvent>): Map<WeekEvent, Int> {
        val taken = mutableListOf<BooleanArray>() // taken[行][天]
        val laneOf = mutableMapOf<WeekEvent, Int>()
        for (ev in order) {
            var lane = 0
            while (true) {
                val row = taken.getOrNull(lane) ?: BooleanArray(7).also { taken.add(it) }
                if ((ev.startIdx..ev.endIdx).none { row[it] }) {
                    (ev.startIdx..ev.endIdx).forEach { row[it] = true }
                    break
                }
                lane++
            }
            laneOf[ev] = lane
        }
        return laneOf
    }

    // 没完成的排最上面（两种视图都一样：账单看结算 / 还款，报销单看结算）；成员端拿不到状态，账单条全算没完成的，
    // 本来就都在待办上面，顺序不变
    val (open, done) = mergedBills.partition { !it.allDone }
    var placed = pack(open + spans + done + singles)
    if (spans.any { placed.getValue(it) >= maxLanes - 1 }) placed = pack(spans + open + done + singles)
    return placed.entries.map { it.key to it.value }
}

/** 周行渲染：日期数字层 + 事件横条层（跨天待办连成一条直线） */
@Composable
private fun WeekRow(
    week: List<LocalDate?>,
    placed: List<Pair<WeekEvent, Int>>,
    maxLanes: Int,
    rowHeight: Dp,
    /** 选中的那一天；相邻月份没有，为 null */
    selected: LocalDate?,
    onSelect: (LocalDate?) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(rowHeight)) {
        val cellW = maxWidth / 7

        // 底层：格子底色（选中）+ 今天的描边 + 可点选
        Row(Modifier.fillMaxSize()) {
            repeat(7) { idx ->
                val date = week.getOrNull(idx)
                val isSelected = date != null && date == selected
                val isToday = date != null && date == DateUtil.today()
                val shape = RoundedCornerShape(8.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(1.dp)
                        .background(
                            // 选中 = 实底；今天 = 主色描边（不用灰底，灰色读起来像「禁用」）
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            shape,
                        )
                        .then(
                            if (isToday && !isSelected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier,
                        )
                        .clickable { onSelect(date) },
                )
            }
        }

        // 日期数字
        repeat(7) { idx ->
            val date = week.getOrNull(idx)
            if (date != null) {
                val isToday = date == DateUtil.today()
                Text(
                    "${date.dayOfMonth}",
                    fontSize = 11.sp,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .offset(x = cellW * idx)
                        .width(cellW)
                        .padding(top = 3.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 事件横条：逐行紧挨堆叠；跨天段方角衔接连成一条直线，起始端带时钟图标
        placed.forEach { (ev, lane) ->
            if (lane >= maxLanes) return@forEach
            val shape = when {
                ev.trueStart && ev.trueEnd -> RoundedCornerShape(4.dp)
                ev.trueStart -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                ev.trueEnd -> RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                else -> RoundedCornerShape(0.dp)
            }
            val barColor = if (ev.isBill) {
                // 两个状态各管各的：转账日的条看结算状态（没完成是紫色），还款日的条看还款状态（没完成是红色）。
                // 合并的条里面有一笔没完成就算没完成
                val state = if (ev.repay) ev.record.repayment else ev.record.settlement
                val base = when {
                    // 成员端拿不到状态：保持中性色
                    state == null -> colorBillTransfer()
                    ev.allDone -> colorBillSettled()
                    ev.repay -> colorBillUnpaid()
                    else -> colorBillUnsettled()
                }
                base.copy(alpha = OnePalette.colors.eventBarAlpha)
            } else {
                val alpha = OnePalette.colors.eventBarAlpha
                colorTodoBar().copy(alpha = if (ev.done) alpha * 0.4f else alpha)
            }
            Box(
                Modifier
                    .offset(
                        x = cellW * ev.startIdx + 1.dp,
                        y = BAR_TOP + (BAR_HEIGHT + BAR_GAP) * lane,
                    )
                    .width(cellW * (ev.endIdx - ev.startIdx + 1) - 2.dp)
                    .height(BAR_HEIGHT)
                    .background(barColor, shape)
                    .clickable { onSelect(week.getOrNull(ev.startIdx)) },
            ) {
                if (ev.trueStart) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (!ev.isBill) {
                            Icon(
                                Icons.Outlined.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(10.dp),
                                tint = Color.White,
                            )
                        }
                        Text(
                            // 账目条目只显示金额，文字只留给待办
                            text = when {
                                !ev.isBill -> ev.record.title ?: "待办"
                                // 合并的条显示合计
                                else -> "¥${formatMoney(ev.total)}"
                            },
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 超出可显示行数的事件：在所属格子右上角显示数量
        placed.filter { it.second >= maxLanes }
            .groupBy { it.first.startIdx }
            .forEach { (idx, hidden) ->
                Box(
                    modifier = Modifier.offset(x = cellW * idx, y = 1.dp).width(cellW).padding(end = 4.dp),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Text(
                        "+${hidden.size}",
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                            .padding(horizontal = 4.dp),
                    )
                }
            }
    }
}
