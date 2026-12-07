package com.lensen.one.data

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity

/** Compose 里拿到的 Context 可能包了好几层，一层层剥到 Activity 为止；剥不到返回 null */
internal fun Context.findActivity(): ComponentActivity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
