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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.GraphicEq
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.piip.android.core.net.LogRedactor
import com.piip.android.core.player.LiveAudioTapProcessor
import com.piip.android.core.translate.GeminiLiveTranslator
import com.piip.android.core.translate.TranslationAudioMixer
import com.piip.android.ui.AppUiState
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipBackButton
import com.piip.android.ui.theme.PiipGold
import com.piip.android.ui.theme.PiipGreen
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipRed
import com.piip.android.ui.theme.PiipSelectableIcon
import com.piip.android.ui.theme.PiipSurface
import com.piip.android.ui.theme.PiipText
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
    onApplySubtitle: (SubtitleCandidate) -> Unit,
    onUpdateLiveVolumes: (Float, Float) -> Unit
) {
    val item = state.playingItem ?: return
    val context = LocalContext.current
    val settings = state.settings

    var showControls by remember { mutableStateOf(true) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showDubPanel by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    var dubEnabled by remember { mutableStateOf(settings.translationEnabled && settings.geminiApiKey.isNotBlank()) }
    var dubStatus by remember { mutableStateOf("خاموش") }
    var chVolume by remember { mutableFloatStateOf(settings.channelVolume) }
    var trVolume by remember { mutableFloatStateOf(settings.translationVolume) }
    var dubSpeechActive by remember { mutableStateOf(false) }
    var dubBacklogSec by remember { mutableFloatStateOf(0f) }
    var dubTempo by remember { mutableFloatStateOf(1.0f) }

    val audioMixer = remember {
        TranslationAudioMixer(maxBacklogSeconds = settings.maxBacklogSec).apply {
            gainOriginal = settings.channelVolume
            gainTranslated = settings.translationVolume
        }
    }
    val audioTap = remember { LiveAudioTapProcessor(audioMixer) }

    LaunchedEffect(chVolume, trVolume, settings.maxBacklogSec) {
        audioMixer.gainOriginal = chVolume
        audioMixer.gainTranslated = trVolume
        audioMixer.maxBacklogSec = settings.maxBacklogSec
    }

    DisposableEffect(
        dubEnabled,
        item.url,
        settings.geminiApiKey,
        settings.geminiModel,
        settings.translationLanguage,
        settings.silenceGateEnabled
    ) {
        if (!dubEnabled) {
            audioTap.dubbingEnabled = false
            audioTap.onPcm16kChunk = null
            audioMixer.clear()
            dubStatus = "خاموش"
            onDispose { }
        } else if (settings.geminiApiKey.isBlank()) {
            audioTap.dubbingEnabled = false
            dubEnabled = false
            dubStatus = "کلید Gemini در تنظیمات خالی است"
            onDispose { }
        } else {
            audioMixer.clear()
            val translator = GeminiLiveTranslator(
                apiKey = settings.geminiApiKey,
                model = settings.geminiModel,
                language = settings.translationLanguage,
                silenceGateEnabled = settings.silenceGateEnabled,
                backlogSecondsProvider = { audioMixer.backlogSeconds },
                onAudio24k = { pcm24 -> audioMixer.feedGeminiPcm24k(pcm24) },
                onStateChange = { st -> dubStatus = st }
            )
            audioTap.onPcm16kChunk = { pcm16, ts -> translator.enqueuePcm16k(pcm16, ts) }
            audioTap.dubbingEnabled = true
            translator.start()
            onDispose {
                audioTap.dubbingEnabled = false
                audioTap.onPcm16kChunk = null
                translator.stop()
                audioMixer.clear()
            }
        }
    }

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
                playerError = "خطای پخش: ${error.errorCodeName} (${LogRedactor.redact(error.message)})"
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

    LaunchedEffect(exoPlayer, showControls, showDubPanel) {
        var idleTicks = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            dubSpeechActive = audioMixer.isSpeechActive
            dubBacklogSec = audioMixer.backlogSeconds
            dubTempo = audioMixer.currentTempo
            if (showControls && isPlaying && !showDubPanel) {
                idleTicks++
                if (idleTicks >= 6) showControls = false
            } else {
                idleTicks = 0
            }
            delay(1000L)
        }
    }

    BackHandler {
        when {
            showDubPanel -> showDubPanel = false
            showSubtitleDialog -> showSubtitleDialog = false
            else -> onClose()
        }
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

        if (dubEnabled && !showControls) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(if (dubSpeechActive) PiipGreen else PiipGold, CircleShape)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (dubSpeechActive) "دوبله فارسی" else dubStatus.take(26),
                    color = PiipText,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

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
                    .background(Color.Black.copy(alpha = 0.88f), RoundedCornerShape(14.dp))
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
                    TextButton(onClick = onClose) { Text("بازگشت", color = PiipText) }
                }
            }
        }

        if (showControls) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.9f), Color.Transparent)))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PiipBackButton(onClick = onClose, label = "بازگشت")
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.label(), color = PiipText, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subLine = if (dubEnabled) "${item.group} • دوبله: $dubStatus" else item.group
                    Text(subLine, color = if (dubEnabled) PiipGold else PiipMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    Icon(Icons.Default.AspectRatio, contentDescription = "نسبت تصویر", tint = PiipText)
                }
                IconButton(
                    onClick = {
                        showSubtitleDialog = true
                        onSearchSubtitles()
                    },
                    modifier = Modifier.tvFocusBorder()
                ) {
                    Icon(Icons.Default.Subtitles, contentDescription = "زیرنویس", tint = PiipText)
                }
                IconButton(
                    onClick = { showDubPanel = true },
                    modifier = Modifier.tvFocusBorder()
                ) {
                    PiipSelectableIcon(
                        normalFile = "translate.png",
                        selectedFile = "translate_s.png",
                        selected = dubEnabled,
                        fallbackVector = Icons.Default.Translate,
                        contentDescription = "دوبله زنده فارسی",
                        size = 28.dp,
                        fallbackTint = if (dubEnabled) PiipGreen else PiipGold
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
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
                        Text(humanDuration((positionMs / 1000L).toInt()), color = PiipText, style = MaterialTheme.typography.labelSmall)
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
                            Icon(Icons.Default.SkipPrevious, contentDescription = "قبلی", tint = PiipText)
                        }
                    }
                    if (item.seekable) {
                        IconButton(onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 60_000L).coerceAtLeast(0L)) }, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.Replay, contentDescription = "۶۰ ثانیه عقب", tint = PiipText)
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
                            Icon(Icons.Default.Forward30, contentDescription = "۶۰ ثانیه جلو", tint = PiipText)
                        }
                    }
                    if (state.playingList.size > 1) {
                        IconButton(onClick = { onZap(1) }, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.SkipNext, contentDescription = "بعدی", tint = PiipText)
                        }
                    }
                }
            }
        }
    }

    if (showDubPanel) {
        AlertDialog(
            onDismissRequest = {
                onUpdateLiveVolumes(chVolume, trVolume)
                showDubPanel = false
            },
            containerColor = PiipSurface,
            titleContentColor = PiipText,
            textContentColor = PiipText,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = PiipGold)
                    Spacer(Modifier.width(8.dp))
                    Text("دوبله زنده فارسی (Gemini)", color = PiipText, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (settings.geminiApiKey.isBlank()) {
                        Text(
                            "کلید Gemini API هنوز وارد نشده است. ابتدا از صفحه اصلی وارد «تنظیمات» شوید و کلید خود را ذخیره کنید.",
                            color = PiipRed,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("فعال‌سازی دوبله هم‌زمان", color = PiipText, fontWeight = FontWeight.Bold)
                                Text("وضعیت: $dubStatus", style = MaterialTheme.typography.bodySmall, color = PiipGold)
                            }
                            Switch(
                                checked = dubEnabled,
                                onCheckedChange = { dubEnabled = it }
                            )
                        }

                        if (dubEnabled) {
                            Text(
                                "بافر WSOLA: ${"%.1f".format(dubBacklogSec)}ث | سرعت: ${"%.2f".format(dubTempo)}x | فیلتر سکوت: ${if (settings.silenceGateEnabled) "روشن" else "خاموش"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = PiipMuted
                            )
                        }

                        Text("ولوم صدای اصلی کانال: ${(chVolume * 100).toInt()}%", color = PiipText, style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = chVolume,
                            onValueChange = { chVolume = it },
                            valueRange = 0f..1f
                        )

                        Text("ولوم صدای دوبله: ${(trVolume * 100).toInt()}%", color = PiipText, style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = trVolume,
                            onValueChange = { trVolume = it },
                            valueRange = 0f..1f
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateLiveVolumes(chVolume, trVolume)
                        showDubPanel = false
                    }
                ) { Text("بستن", fontWeight = FontWeight.Bold) }
            }
        )
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            containerColor = PiipSurface,
            titleContentColor = PiipText,
            textContentColor = PiipText,
            title = { Text("زیرنویس آنلاین (OpenSubtitles / SubDL)", color = PiipText, fontWeight = FontWeight.Bold) },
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
                                color = PiipText,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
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
                TextButton(onClick = { showSubtitleDialog = false }) { Text("بستن", color = PiipAccent) }
            }
        )
    }
}
