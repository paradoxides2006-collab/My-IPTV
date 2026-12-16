package com.piip.android.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.SubtitleCandidate
import com.piip.android.core.model.humanDuration
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.player.LiveAudioTapProcessor
import com.piip.android.ui.AppUiState
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipGold
import com.piip.android.ui.theme.PiipIcon
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipRed
import com.piip.android.ui.theme.tvFocusBorder
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    state: AppUiState,
    onClose: () -> Unit,
    onZap: (Int) -> Unit,
    onSaveResume: (MediaItem, Long, Long) -> Unit,
    onSearchSubtitles: () -> Unit,
    onApplySubtitle: (SubtitleCandidate) -> Unit
) {
    val item = state.playingItem ?: return
    val context = LocalContext.current

    var showControls by remember { mutableStateOf(true) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showDubHintDialog by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    val audioTap = remember { LiveAudioTapProcessor() }

    val exoPlayer = remember(item.url, state.playingHeaders) {
        val dataSourceFactory = OkHttpDataSource.Factory(HttpHelper.client).apply {
            if (state.playingHeaders.isNotEmpty()) {
                setDefaultRequestProperties(state.playingHeaders)
            }
        }
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(audioTap))
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
    }

    LaunchedEffect(exoPlayer, item.url, state.sideloadedSubFile) {
        playerError = null
        val builder = ExoMediaItem.Builder().setUri(Uri.parse(item.url))
        state.sideloadedSubFile?.let { subFile ->
            val subConfig = ExoMediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setLanguage("fa")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        val resumePos = state.resumeMap[item.resumeKey()]?.positionMs ?: 0L
        val currentPos = exoPlayer.currentPosition.takeIf { it > 0L } ?: resumePos
        exoPlayer.setMediaItem(builder.build())
        exoPlayer.prepare()
        if (item.seekable && currentPos > 3000L) {
            exoPlayer.seekTo(currentPos)
        }
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playerError = "خطای پخش: ${error.errorCodeName} (${error.message ?: ""})"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            if (item.seekable && exoPlayer.duration > 0L) {
                onSaveResume(item, exoPlayer.currentPosition, exoPlayer.duration)
            }
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, showControls) {
        var idleTicks = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            if (showControls && isPlaying) {
                idleTicks++
                if (idleTicks >= 6) showControls = false
            } else {
                idleTicks = 0
            }
            delay(1000L)
        }
    }

    BackHandler {
        if (showControls) showControls = false else onClose()
    }

    val nowSec = System.currentTimeMillis() / 1000L
    val currentProg = remember(state.playingEpg, nowSec) {
        state.playingEpg.firstOrNull { it.runningAt(nowSec) }
    }
    val nextProg = remember(state.playingEpg, nowSec) {
        state.playingEpg.firstOrNull { it.start > nowSec }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionCenter, Key.Enter -> {
                        showControls = !showControls
                        true
                    }
                    Key.MediaPlayPause, Key.Spacebar -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        showControls = true
                        true
                    }
                    Key.ChannelUp -> {
                        onZap(1)
                        true
                    }
                    Key.ChannelDown -> {
                        onZap(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        if (item.seekable) {
                            exoPlayer.seekTo((exoPlayer.currentPosition + 60_000L).coerceAtMost(durationMs))
                            showControls = true
                            true
                        } else false
                    }
                    Key.DirectionLeft -> {
                        if (item.seekable) {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 60_000L).coerceAtLeast(0L))
                            showControls = true
                            true
                        } else false
                    }
                    else -> false
                }
            }
            .clickable { showControls = !showControls }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = PiipAccent,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (playerError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(playerError!!, color = PiipRed)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        playerError = null
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }) { Text("تلاش مجدد") }
                    TextButton(onClick = onClose) { Text("بازگشت") }
                }
            }
        }

        if (showControls) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.tvFocusBorder()) {
                    PiipIcon(
                        fileName = "back.png",
                        fallbackVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "خروج",
                        size = 24.dp,
                        fallbackTint = Color.White
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.label(), color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.group, color = PiipMuted, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(
                    onClick = {
                        resizeMode = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    },
                    modifier = Modifier.tvFocusBorder()
                ) {
                    Icon(Icons.Default.AspectRatio, contentDescription = "نسبت تصویر", tint = Color.White)
                }
                IconButton(
                    onClick = {
                        showSubtitleDialog = true
                        onSearchSubtitles()
                    },
                    modifier = Modifier.tvFocusBorder()
                ) {
                    Icon(Icons.Default.Subtitles, contentDescription = "زیرنویس", tint = Color.White)
                }
                IconButton(
                    onClick = { showDubHintDialog = true },
                    modifier = Modifier.tvFocusBorder()
                ) {
                    PiipIcon(
                        fileName = "translate.png",
                        fallbackVector = Icons.Default.Translate,
                        contentDescription = "دوبله زنده فارسی",
                        size = 26.dp,
                        fallbackTint = PiipGold
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                    .padding(16.dp)
            ) {
                if (currentProg != null) {
                    Text("در حال پخش: ${currentProg.title} (${currentProg.span()})", color = PiipAccent, fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(
                        progress = { currentProg.progressAt(nowSec) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(4.dp),
                        color = PiipAccent
                    )
                    if (nextProg != null) {
                        Text("برنامه بعدی: ${nextProg.title} (${nextProg.clock()})", color = PiipMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (item.seekable && durationMs > 0L) {
                    Slider(
                        value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac -> exoPlayer.seekTo((frac * durationMs).toLong()) }
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(humanDuration((positionMs / 1000L).toInt()), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Text(humanDuration((durationMs / 1000L).toInt()), color = PiipMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.playingList.size > 1) {
                        IconButton(onClick = { onZap(-1) }, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "قبلی", tint = Color.White)
                        }
                    }
                    if (item.seekable) {
                        IconButton(onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 60_000L).coerceAtLeast(0L)) }, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.Replay, contentDescription = "۶۰ ثانیه عقب", tint = Color.White)
                        }
                    }
                    IconButton(
                        onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                        modifier = Modifier.tvFocusBorder()
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "پخش/توقف",
                            tint = PiipAccent
                        )
                    }
                    if (item.seekable) {
                        IconButton(onClick = { exoPlayer.seekTo((exoPlayer.currentPosition + 60_000L).coerceAtMost(durationMs)) }, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.Forward30, contentDescription = "۶۰ ثانیه جلو", tint = Color.White)
                        }
                    }
                    if (state.playingList.size > 1) {
                        IconButton(onClick = { onZap(1) }, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.SkipNext, contentDescription = "بعدی", tint = Color.White)
                        }
                    }
                }
            }
        }
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text("زیرنویس آنلاین (OpenSubtitles / SubDL)") },
            text = {
                Column(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                    if (state.subtitleStatus.isNotBlank()) {
                        Text(state.subtitleStatus, style = MaterialTheme.typography.bodySmall, color = PiipGold)
                        Spacer(Modifier.height(8.dp))
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.subtitleCandidates) { cand ->
                            Text(
                                text = cand.label(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        onApplySubtitle(cand)
                                        showSubtitleDialog = false
                                    }
                                    .padding(10.dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) { Text("بستن") }
            }
        )
    }

    if (showDubHintDialog) {
        AlertDialog(
            onDismissRequest = { showDubHintDialog = false },
            title = { Text("دوبله زنده فارسی با Gemini") },
            text = {
                Text(
                    "بستر استخراج زنده صدای PCM (LiveAudioTapProcessor) در پخش‌کننده Media3 نصب و آماده است. " +
                        "در فاز بعدی (فاز ۳) پس از انتقال ماژول‌های پوشه translate (gemini.py، ws.py، engine.py و mixer.py)، " +
                        "این دکمه دوبله هم‌زمان فارسی را فعال می‌کند."
                )
            },
            confirmButton = {
                TextButton(onClick = { showDubHintDialog = false }) { Text("متوجه شدم") }
            }
        )
    }
}
