package com.lensen.one.data

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Web 端没接摄像头（V1 只在安卓上发布）：给一页说明，点一下关闭 */
@Composable
actual fun CameraCapture(onPhoto: (CompressedImage) -> Unit, onClose: () -> Unit, onUnavailable: (reason: String) -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("网页版还不能拍照", color = Color.White, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            Text(
                "关闭",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clickable(onClick = onClose).padding(12.dp),
            )
        }
    }
}
