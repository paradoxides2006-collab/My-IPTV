package com.piip.android.core.providers

import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.MediaKind
import com.piip.android.core.net.HttpHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

data class M3uResult(
    val items: List<MediaItem>,
    val xmltvUrl: String = ""
)

object M3uClient {
    const val DEFAULT_UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3"

    private val PLAYER_AGENTS = listOf(
        "VLC/3.0.20 LibVLC/3.0.20",
        "Lavf/58.76.100",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    )
    private val RETRY_STATUS = setOf(401, 403, 406, 429)

    private val SECRET_RE = Regex("(password|pass|pwd|token|api_key)=([^&\\s]*)", RegexOption.IGNORE_CASE)
    private val ATTR_RE = Regex("([\\w-]+)=\"([^\"]*)\"")
    private val MOVIE_URL_RE = Regex("/(movie|movies|vod)/", RegexOption.IGNORE_CASE)
    private val SERIES_URL_RE = Regex("/series/", RegexOption.IGNORE_CASE)
    private val SXXEYY_RE = Regex("\\bS(\\d{1,2})[\\s._-]*E(\\d{1,3})\\b", RegexOption.IGNORE_CASE)
    private val SCHEME_RE = Regex("^(https?|rtmpe?|rtsp|udp|rtp|file)://", RegexOption.IGNORE_CASE)

    fun maskUrl(url: String): String =
        SECRET_RE.replace(url) { "${it.groupValues[1]}=***" }

    fun extinfName(line: String): String {
        val lastQuote = line.lastIndexOf('"')
        if (lastQuote != -1) {
            val cut = line.indexOf(',', lastQuote)
            if (cut != -1) return line.substring(cut + 1).trim()
        }
        val cut = line.indexOf(',')
        return if (cut != -1) line.substring(cut + 1).trim() else ""
    }

    fun classify(url: String, group: String = "", name: String = ""): MediaKind {
        if (SERIES_URL_RE.containsMatchIn(url) || SXXEYY_RE.containsMatchIn(name)) {
            return MediaKind.EPISODE
        }
        if (MOVIE_URL_RE.containsMatchIn(url)) return MediaKind.MOVIE
        val blob = group.lowercase(Locale.US)
        if (listOf("vod", "movie", "film", "cinema").any { it in blob }) return MediaKind.MOVIE
        if (listOf("series", "serie", "show").any { it in blob }) return MediaKind.EPISODE
        return MediaKind.LIVE
    }

    fun parse(text: String, classifyKind: Boolean = true): M3uResult {
        val items = mutableListOf<MediaItem>()
        val epgUrl = EpgParser.xmltvUrl(text)
        var pending: MediaItem? = null

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = ATTR_RE.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
                    val name = extinfName(line).ifEmpty { attrs["tvg-name"].orEmpty().ifEmpty { "Unnamed" } }
                    pending = MediaItem(
                        name = name,
                        url = "",
                        logo = attrs["tvg-logo"].orEmpty(),
                        group = attrs["group-title"].orEmpty().ifEmpty { "Ungrouped" },
                        tvgId = attrs["tvg-id"].orEmpty(),
                        tvgName = attrs["tvg-name"].orEmpty()
                    )
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) && pending != null -> {
                    pending = pending.copy(group = line.substring("#EXTGRP:".length).trim().ifEmpty { "Ungrouped" })
                }
                line.startsWith("#") -> continue
                pending != null -> {
                    val kind = if (classifyKind) classify(line, pending.group, pending.name) else MediaKind.LIVE
                    var season = 0
                    var episode = 0
                    if (kind == MediaKind.EPISODE) {
                        SXXEYY_RE.find(pending.name)?.let { m ->
                            season = m.groupValues[1].toIntOrNull() ?: 0
                            episode = m.groupValues[2].toIntOrNull() ?: 0
                        }
                    }
                    items.add(pending.copy(url = line, kind = kind, season = season, episode = episode))
                    pending = null
                }
                SCHEME_RE.containsMatchIn(line) -> {
                    items.add(MediaItem(name = line, url = line, kind = MediaKind.LIVE))
                }
            }
        }
        return M3uResult(items, epgUrl)
    }

    data class XtreamCreds(val host: String, val user: String, val pass: String, val output: String)

    fun xtreamCredentials(url: String): XtreamCreds? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val authority = uri.rawAuthority ?: return null
        val path = uri.rawPath.orEmpty()
        if (!path.lowercase(Locale.US).endsWith("/get.php")) return null
        val params = uri.rawQuery.orEmpty().split('&').mapNotNull { kv ->
            val idx = kv.indexOf('=')
            if (idx <= 0) null else URLDecoder.decode(kv.substring(0, idx), "UTF-8") to
                URLDecoder.decode(kv.substring(idx + 1), "UTF-8")
        }.toMap()
        val user = params["username"].orEmpty()
        val pass = params["password"].orEmpty()
        if (user.isEmpty() || pass.isEmpty()) return null
        val base = path.dropLast("/get.php".length)
        val outRaw = params["output"].orEmpty().lowercase(Locale.US)
        val output = when (outRaw) {
            "hls", "m3u8" -> "m3u8"
            else -> "ts"
        }
        return XtreamCreds("$scheme://$authority$base", user, pass, output)
    }

    private suspend fun download(url: String, userAgent: String): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
                .build()
            HttpHelper.client.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
        }

    suspend fun fetch(url: String, userAgent: String = DEFAULT_UA): M3uResult {
        val tried = LinkedHashSet<String>().apply {
            add(userAgent.ifBlank { DEFAULT_UA })
            addAll(PLAYER_AGENTS)
        }
        var lastCode = 0
        for (agent in tried) {
            val (code, body) = download(url, agent)
            if (code in 200..299) {
                return parse(body)
            }
            lastCode = code
            if (code !in RETRY_STATUS) {
                throw Exception("خطای HTTP $code در دریافت لیست M3U")
            }
        }
        throw Exception("سرور دسترسی را رد کرد (HTTP $lastCode)")
    }

    suspend fun probe(url: String, userAgent: String = DEFAULT_UA): String {
        val tried = LinkedHashSet<String>().apply {
            add(userAgent.ifBlank { DEFAULT_UA })
            addAll(PLAYER_AGENTS)
        }
        var last = "بدون پاسخ"
        for (agent in tried) {
            try {
                val (code, body) = download(url, agent)
                if (code !in 200..299) {
                    last = "HTTP $code"
                    if (code !in RETRY_STATUS) break
                    continue
                }
                val parsed = parse(body)
                if (parsed.items.isEmpty()) {
                    return "دانلود شد (${body.length} بایت) اما کانالی پیدا نشد."
                }
                val note = if (agent != userAgent) " (با UA جایگزین)" else ""
                return "موفق - ${parsed.items.size} آیتم$note"
            } catch (t: Throwable) {
                last = t.message ?: t.javaClass.simpleName
            }
        }
        return "خطا: $last"
    }

    fun seriesFromEpisodes(items: List<MediaItem>): Map<String, List<MediaItem>> {
        val grouped = LinkedHashMap<String, MutableList<MediaItem>>()
        for (item in items) {
            if (item.kind != MediaKind.EPISODE) continue
            val m = SXXEYY_RE.find(item.name)
            val title = (if (m != null) item.name.substring(0, m.range.first) else item.name)
                .trim(' ', '-', '_', '.')
                .ifEmpty { item.group.ifEmpty { "Unknown Series" } }
            grouped.getOrPut(title) { mutableListOf() }.add(item)
        }
        grouped.values.forEach { list ->
            list.sortWith(compareBy<MediaItem> { it.season }.thenBy { it.episode }.thenBy { it.name })
        }
        return grouped
    }
}
