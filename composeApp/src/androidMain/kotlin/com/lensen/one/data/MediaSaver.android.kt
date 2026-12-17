package com.lensen.one.data

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat

/** 安卓：存进系统相册的 Pictures/ONE（安卓 10 起不用申请存储权限；更早的系统要在清单里声明写存储的权限） */
actual object MediaSaver {
    actual fun saveImage(bytes: ByteArray, fileName: String): String? = try {
        val resolver = TokenStore.applicationContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, imageMimeOf(bytes))
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ONE")
                // 先标成「写入中」，写完再放开：相册里不会闪出半张图
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).resolve("ONE")
                dir.mkdirs()
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, dir.resolve(fileName).absolutePath)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return "保存失败，请稍后再试"
        try {
            val stream = resolver.openOutputStream(uri) ?: run {
                resolver.delete(uri, null, null)
                return "保存失败，请稍后再试"
            }
            stream.use { it.write(bytes) }
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        null
    } catch (_: SecurityException) {
        "没有存储权限，保存失败"
    } catch (_: Exception) {
        "保存失败，请稍后再试"
    }
}

actual fun hasSaveImagePermission(): Boolean =
    Build.VERSION.SDK_INT >= 29 ||
        ContextCompat.checkSelfPermission(
            TokenStore.applicationContext,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED

@Composable
actual fun rememberSaveImagePermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onResult(granted)
    }
    return {
        if (Build.VERSION.SDK_INT >= 29) onResult(true)
        else launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}
