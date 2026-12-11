package com.lensen.one.data

import androidx.compose.runtime.Composable

@Composable
actual fun rememberImagePicker(
    onPicked: (bytes: ByteArray, mime: String, fileName: String) -> Unit,
): () -> Unit = { }

@Composable
actual fun rememberMultiImagePicker(
    maxItems: Int,
    onPicked: (List<PickedImage>) -> Unit,
): () -> Unit = { }
