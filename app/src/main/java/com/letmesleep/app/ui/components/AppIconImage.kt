package com.letmesleep.app.ui.components

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object AppIconMemoryCache {
    private val cache = LruCache<String, ImageBitmap>(64)

    fun get(packageName: String): ImageBitmap? = cache.get(packageName)

    fun put(packageName: String, bitmap: ImageBitmap) {
        cache.put(packageName, bitmap)
    }
}

@Composable
fun AppIconImage(
    packageName: String,
    fallbackLetter: String,
    fallbackColor: Color,
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val iconBitmap by produceState<ImageBitmap?>(
        initialValue = if (packageName.isBlank()) null else AppIconMemoryCache.get(packageName),
        key1 = packageName
    ) {
        if (packageName.isNotBlank() && value == null) {
            value = withContext(Dispatchers.IO) {
                AppIconMemoryCache.get(packageName) ?: runCatching {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    val bmp: Bitmap = drawable.toBitmap(width = 96, height = 96)
                    bmp.asImageBitmap().also { AppIconMemoryCache.put(packageName, it) }
                }.getOrNull()
            }
        }
    }

    val shape = remember { RoundedCornerShape(percent = 22) }
    val borderColor = remember { Color.White.copy(alpha = 0.12f) }
    val fallbackBg = remember(fallbackColor) { fallbackColor.copy(alpha = 0.2f) }
    if (iconBitmap != null) {
        Image(
            bitmap = iconBitmap!!,
            contentDescription = packageName,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(shape)
                .border(0.5.dp, borderColor, shape)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(fallbackBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = fallbackLetter,
                style = MaterialTheme.typography.labelLarge,
                color = fallbackColor
            )
        }
    }
}
