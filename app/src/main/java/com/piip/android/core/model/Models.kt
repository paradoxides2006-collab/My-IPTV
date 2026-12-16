package com.piip.android.core.model

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Serializable
enum class MediaKind {
    LIVE, MOVIE, EPISODE, SERIES
}

@Serializable
enum class ServerType {
    XTREAM, STALKER, M3U
}

@Serializable
data class ServerProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: ServerType,
    val url: String,
    val username: String = "",
    val password: String = "",
    val mac: String = "",
    val timezone: String = "Europe/London",
    val userAgent: String = "",
    val xmltvUrl: String = ""
)

@Serializable
data class MediaItem(
    val name: String,
    val url: String = "",
    val logo: String = "",
    val group: String = "Ungrouped",
    val kind: MediaKind = MediaKind.LIVE,
    val tvgId: String = "",
    val tvgName: String = "",
    val itemId: String = "",
    val ext: String = "",
    val duration: Int = 0,
    val plot: String = "",
    val rating: String = "",
    val year: String = "",
    val backdrop: String = "",
    val seriesId: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    val authToken: String = "",
    val portalUrl: String = "",
    val mac: String = "",
    val archive: Int = 0,
    val cmd: String = "",
    val added: Long = 0L
) {
    val isLive: Boolean get() = kind == MediaKind.LIVE
    val seekable: Boolean get() = kind == MediaKind.MOVIE || kind == MediaKind.EPISODE

    fun resumeKey(): String = when (kind) {
        MediaKind.EPISODE -> "ep:${itemId.ifBlank { url }}"
        MediaKind.MOVIE -> "mv:${itemId.ifBlank { url }}"
        else -> ""
    }

    fun uniqueKey(): String = "${kind.name}:${itemId.ifBlank { url.ifBlank { cmd.ifBlank { name } } }}"

    fun label(): String = when {
        kind == MediaKind.EPISODE && season > 0 && episode > 0 ->
            String.format(Locale.US, "S%02dE%02d  %s", season, episode, name)
        year.isNotBlank() -> "$name ($year)"
        else -> name
    }
}

@Serializable
data class Programme(
    val channel: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val desc: String = ""
) {
    val duration: Long get() = (stop - start).coerceAtLeast(0L)

    fun runningAt(epochSec: Long): Boolean = epochSec in start until stop

    fun progressAt(epochSec: Long): Float {
        if (duration <= 0L) return 0f
        return ((epochSec - start).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    fun clock(): String {
        if (start <= 0L) return ""
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(start * 1000L))
    }

    fun span(): String {
        if (start <= 0L || stop <= 0L) return ""
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return "${fmt.format(Date(start * 1000L))} - ${fmt.format(Date(stop * 1000L))}"
    }
}

data class SubtitleCandidate(
    val source: String,
    val name: String,
    val language: String,
    val downloads: Int = 0,
    val ref: String,
    val release: String = ""
) {
    fun label(): String {
        val dl = if (downloads > 0) " ($downloads)" else ""
        return "$name$dl [$source]"
    }
}

@Serializable
data class ResumeState(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class AppSettings(
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-live-translate-preview",
    val translationLanguage: String = "Persian",
    val silenceGateEnabled: Boolean = true,
    val openSubtitlesApiKey: String = "",
    val subDlApiKey: String = "",
    val subtitleLanguage: String = "Persian",
    val defaultUserAgent: String = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3",
    val translationEnabled: Boolean = false,
    val translationDelaySec: Int = 4,
    val maxBacklogSec: Float = 6.0f,
    val channelVolume: Float = 0.30f,
    val translationVolume: Float = 1.0f
)

fun humanDuration(seconds: Int): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun parseDuration(value: String?): Int {
    val text = value?.trim().orEmpty()
    if (text.isEmpty() || text == "0" || text.equals("null", ignoreCase = true)) return 0
    text.toIntOrNull()?.let { return it }
    text.toDoubleOrNull()?.let { return it.toInt() }
    val parts = text.split(":")
    var total = 0
    for (p in parts) {
        val num = p.trim().toIntOrNull() ?: return 0
        total = total * 60 + num
    }
    return total
}
