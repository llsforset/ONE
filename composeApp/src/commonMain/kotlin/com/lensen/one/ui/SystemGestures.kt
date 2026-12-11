package com.lensen.one.ui

import androidx.compose.ui.Modifier

/**
 * 这一块上面的滑动，系统别当成自己的手势抢走（安卓全面屏导航的「从屏幕边缘往里滑 = 返回」）。
 * 贴着屏幕边的悬浮窗要从边上拖走时用得上：不加这一条，从圆泡靠边的那一半开始拖会被系统当成返回，
 * App 这边只收到「按了一下、马上取消」，圆泡一下都不动。
 * 只有安卓有这一说，其余端原样返回
 */
expect fun Modifier.excludeSystemGestures(): Modifier
