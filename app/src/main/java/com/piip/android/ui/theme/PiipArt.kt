package com.piip.android.ui.theme

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

object PiipAssets {
    private const val DIR = "piip_icons"
    @Volatile
    private var cachedFiles: Set<String>? = null

    fun availableFiles(context: Context): Set<String> {
        cachedFiles?.let { return it }
        val found = runCatching {
            context.assets.list(DIR)?.toSet().orEmpty()
        }.getOrDefault(emptySet())
        cachedFiles = found
        return found
    }

    fun has(context: Context, fileName: String): Boolean =
        fileName.isNotBlank() && fileName in availableFiles(context)

    fun uri(fileName: String): String = "file:///android_asset/$DIR/$fileName"
}

@Composable
fun PiipBackdrop(
    fileName: String,
    modifier: Modifier = Modifier,
    fallbackFileName: String? = "bg_main.png",
    topScrimAlpha: Float = 0.74f,
    bottomScrimAlpha: Float = 0.94f
) {
    val context = LocalContext.current
    val chosen = remember(fileName, fallbackFileName) {
        when {
            PiipAssets.has(context, fileName) -> fileName
            fallbackFileName != null && PiipAssets.has(context, fallbackFileName) -> fallbackFileName
            else -> null
        }
    }

    Box(modifier = modifier.fillMaxSize().background(PiipBg)) {
        if (chosen != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(PiipAssets.uri(chosen))
                    .crossfade(250)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                PiipBg.copy(alpha = topScrimAlpha),
                                PiipBg.copy(alpha = (topScrimAlpha + bottomScrimAlpha) / 2f),
                                PiipBg.copy(alpha = bottomScrimAlpha)
                            )
                        )
                    )
            )
        }
    }
}

@Composable
fun PiipIcon(
    fileName: String,
    fallbackVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fallbackTint: Color = LocalContentColor.current
) {
    val context = LocalContext.current
    val exists = remember(fileName) { PiipAssets.has(context, fileName) }
    if (exists) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(PiipAssets.uri(fileName))
                .crossfade(false)
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    } else {
        Icon(
            imageVector = fallbackVector,
            contentDescription = contentDescription,
            tint = fallbackTint,
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun PiipSelectableIcon(
    normalFile: String,
    selectedFile: String,
    selected: Boolean,
    fallbackVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    fallbackTint: Color = LocalContentColor.current
) {
    val context = LocalContext.current
    val target = remember(normalFile, selectedFile, selected) {
        when {
            selected && PiipAssets.has(context, selectedFile) -> selectedFile
            PiipAssets.has(context, normalFile) -> normalFile
            else -> ""
        }
    }
    if (target.isNotEmpty()) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(PiipAssets.uri(target))
                .crossfade(false)
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    } else {
        Icon(
            imageVector = fallbackVector,
            contentDescription = contentDescription,
            tint = fallbackTint,
            modifier = modifier.size(size)
        )
    }
}
