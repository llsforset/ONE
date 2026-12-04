package com.lensen.one.ui

import com.lensen.one.MainActivity

actual fun exitApp() {
    MainActivity.finishCurrent()
}
