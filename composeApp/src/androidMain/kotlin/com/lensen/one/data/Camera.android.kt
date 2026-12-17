package com.lensen.one.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.lensen.one.ui.popDarkSystemBars
import com.lensen.one.ui.pushDarkSystemBars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 应用内的拍照页（CameraX）：全屏取景，按一下快门照片交给 onPhoto（调用方先给人预览，确认了才发）。
 * 第一次用要先给相机权限；不给、或者这台设备没有摄像头，回调 onUnavailable 关掉这一页。
 */
@Composable
actual fun CameraCapture(onPhoto: (ByteArray) -> Unit, onClose: () -> Unit, onUnavailable: (reason: String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // CameraX 要绑在一个有生命周期的页面上：取景跟着这个 Activity 起停
    val activity = remember(context) { context.findActivity() }
    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) granted = true else onUnavailable("没有相机权限，不能拍照")
    }
    // 这一页是全黑的：系统栏的图标临时换成浅色，关掉时恢复成 App 自己的深浅色
    DisposableEffect(Unit) {
        pushDarkSystemBars()
        onDispose { popDarkSystemBars() }
    }
    LaunchedEffect(Unit) {
        if (activity == null) {
            onUnavailable("这台设备用不了相机")
        } else if (!granted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // 等权限弹窗的时候先垫一块黑的，不露出后面的聊天页
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!granted || activity == null) return@Box

        val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
        val previewView = remember {
            PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        }
        val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
        var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
        var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
        var canFlip by remember { mutableStateOf(false) }
        var ready by remember { mutableStateOf(false) }
        /** 正在拍：快门按了没反应，免得连着拍出两张 */
        var busy by remember { mutableStateOf(false) }
        var flash by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }

        DisposableEffect(Unit) {
            val future = ProcessCameraProvider.getInstance(context)
            var disposed = false
            future.addListener({
                if (disposed || future.isCancelled) return@addListener
                try {
                    provider = future.get()
                } catch (_: java.util.concurrent.CancellationException) {
                    // 页面提前关闭导致取消，不算错误
                } catch (e: Exception) {
                    if (!disposed) {
                        AppLog.d("camera", "init failed: ${e::class.simpleName}: ${e.message}")
                        onUnavailable("相机打不开，请重试")
                    }
                }
            }, mainExecutor)
            onDispose {
                disposed = true
                future.cancel(false)
                provider?.unbindAll()
            }
        }

        // 锁屏时立即解绑相机，避免重回前台后在锁屏背后恢复预览；解锁或换前后摄像头再重绑
        val screenLocked by com.lensen.one.ui.LockEvents.locked.collectAsState()
        LaunchedEffect(provider, lensFacing, screenLocked) {
            val cameras = provider ?: return@LaunchedEffect
            ready = false
            if (screenLocked) {
                cameras.unbindAll()
                return@LaunchedEffect
            }
            try {
                val hasBack = cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val hasFront = cameras.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                if (!hasBack && !hasFront) {
                    onUnavailable("这台设备没有可用的相机")
                    return@LaunchedEffect
                }
                canFlip = hasBack && hasFront
                if (!hasBack && lensFacing == CameraSelector.LENS_FACING_BACK) {
                    lensFacing = CameraSelector.LENS_FACING_FRONT
                    return@LaunchedEffect
                }
                if (!hasFront && lensFacing == CameraSelector.LENS_FACING_FRONT) {
                    lensFacing = CameraSelector.LENS_FACING_BACK
                    return@LaunchedEffect
                }
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                cameras.unbindAll()
                cameras.bindToLifecycle(
                    activity,
                    CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                    preview,
                    imageCapture,
                )
                ready = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("camera", "bind failed: ${e::class.simpleName}: ${e.message}")
                onUnavailable("相机打不开，请重试")
            }
        }

        fun shoot() {
            if (busy || !ready) return
            busy = true
            flash = true
            error = null
            imageCapture.takePicture(mainExecutor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    // 相机给的照片是横着的：转多少度记在 rotationDegrees 里，压图的时候转正
                    val rotation = image.imageInfo.rotationDegrees
                    val bytes = try {
                        jpegBytes(image)
                    } finally {
                        image.close()
                    }
                    scope.launch {
                        val compressed = withContext(Dispatchers.Default) { compressShot(bytes, rotation) }
                        busy = false
                        if (compressed == null) {
                            error = "这张照片处理不了，再拍一张试试"
                        } else {
                            onPhoto(compressed.bytes)
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    AppLog.d("camera", "capture failed: ${exception.imageCaptureError}: ${exception.message}")
                    busy = false
                    error = "拍照失败，再试一次"
                }
            })
        }

        // 按快门闪一下白，像真的拍了张照
        val flashAlpha by animateFloatAsState(
            targetValue = if (flash) 1f else 0f,
            animationSpec = if (flash) snap() else tween(durationMillis = 240),
            label = "flash",
        )
        LaunchedEffect(flash) {
            if (flash) {
                delay(60)
                flash = false
            }
        }
        // 拍失败之类的话在快门上面停两秒多就收掉
        LaunchedEffect(error) {
            if (error != null) {
                delay(2500)
                error = null
            }
        }

        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (!ready) {
            Text("正在打开相机…", color = Color.White.copy(alpha = 0.8f), modifier = Modifier.align(Alignment.Center))
        }
        if (flashAlpha > 0f) {
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAlpha)))
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding()) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭相机", tint = Color.White)
        }
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            error?.let { Text(it, color = Color.White, modifier = Modifier.padding(bottom = 12.dp)) }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(76.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (busy) Color(0x80FFFFFF) else Color.White)
                        .clickable(enabled = !busy) { shoot() },
                )
                if (canFlip) {
                    IconButton(
                        onClick = {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 32.dp),
                    ) {
                        Icon(Icons.Outlined.Cameraswitch, contentDescription = "切换摄像头", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** 相机交回来的是 JPEG：数据在第一个 plane 里，剩多少读多少 */
private fun jpegBytes(image: ImageProxy): ByteArray {
    val buffer = image.planes[0].buffer
    return ByteArray(buffer.remaining()).also { buffer.get(it) }
}
