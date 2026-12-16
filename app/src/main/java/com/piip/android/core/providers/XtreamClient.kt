package com.piip.android.core.providers

import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.MediaKind
import com.piip.android.core.model.Programme
import com.piip.android.core.model.parseDuration
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.net.asArrOrNull
import com.piip.android.core.net.asObjOrNull
import com.piip.android.core.net.imageValue
import com.piip.android.core.net.longVal
import com.piip.android.core.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class XtreamException(message: String) : Exception(message)

data class XtreamStatus(
    val status: String,
    val expiry: String,
    val maxConnections: String,
    val activeConnections: String
)

class XtreamClient(
    rawHost: String,
    val username: String,
    val password: String,
    private val userAgent: String = DEFAULT_UA
) {
    val host: String = rawHost.trim().trimEnd('/').let {
        if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "http://$it"
    }

    var userInfo: JsonObject? = null
        private set

    companion object {
        const val DEFAULT_UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3"

        private val HTTP_MESSAGES = mapOf(
            401 to "HTTP 401: نام کاربری یا رمز عبور اشتباه است.",
            403 to "HTTP 403: دسترسی مسدود شده یا اشتراک منقضی شده است.",
            404 to "HTTP 404: آدرس سرور اشتباه است.",
            503 to "HTTP 503: سرور ارائه‌دهنده موقتاً در دسترس نیست."
        )

        fun formatExpiry(raw: String): String {
            val ts = raw.trim().toLongOrNull() ?: raw.trim().toDoubleOrNull()?.toLong() ?: return ""
            if (ts <= 0L) return ""
            return runCatching {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ts * 1000L))
            }.getOrDefault("")
        }

        private fun archiveDays(row: JsonObject): Int {
            val flag = row.str("tv_archive", "0")
            if (flag == "0" || flag.equals("false", true)) return 0
            val dur = row.str("tv_archive_duration", "1").toDoubleOrNull()?.toInt() ?: 1
            return dur.coerceAtLeast(1)
        }
    }

    private suspend fun api(params: Map<String, String> = emptyMap()): JsonElement =
        withContext(Dispatchers.IO) {
            val merged = LinkedHashMap<String, String>()
            merged["username"] = username
            merged["password"] = password
            merged.putAll(params)
            val url = "$host/player_api.php?${HttpHelper.buildQuery(merged)}"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .build()
            HttpHelper.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw XtreamException(HTTP_MESSAGES[resp.code] ?: "HTTP Error ${resp.code}")
                }
                val body = resp.body?.string().orEmpty().trim()
                if (body.isEmpty()) throw XtreamException("پاسخ خالی از سرور دریافت شد.")
                runCatching { HttpHelper.parseJson(body) }
                    .getOrElse { throw XtreamException("پاسخ سرور در قالب JSON معتبر نیست.") }
            }
        }

    suspend fun login(): XtreamStatus {
        val data = api().asObjOrNull() ?: throw XtreamException("پاسخ نامعتبر از سرور Xtream")
        val info = data["user_info"].asObjOrNull()
            ?: throw XtreamException("احراز هویت ناموفق بود.")
        if (info.str("auth", "0") != "1") {
            throw XtreamException(info.str("message", "نام کاربری یا رمز عبور نامعتبر است."))
        }
        userInfo = info
        return XtreamStatus(
            status = info.str("status"),
            expiry = formatExpiry(info.str("exp_date")),
            maxConnections = info.str("max_connections"),
            activeConnections = info.str("active_cons")
        )
    }

    private fun playUrl(kind: String, id: String, ext: String): String {
        val safeUser = HttpHelper.urlEncode(username)
        val safePass = HttpHelper.urlEncode(password)
        return "$host/$kind/$safeUser/$safePass/$id.${ext.ifBlank { "mp4" }}"
    }

    fun streamUrl(streamId: String, ext: String = "ts"): String = playUrl("live", streamId, ext)
    fun movieUrl(streamId: String, ext: String = "mp4"): String = playUrl("movie", streamId, ext)
    fun episodeUrl(episodeId: String, ext: String = "mp4"): String = playUrl("series", episodeId, ext)

    fun catchupUrl(streamId: String, startSec: Long, durationSec: Int, ext: String = "ts"): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).format(Date(startSec * 1000L))
        val minutes = ((durationSec + 59) / 60).coerceAtLeast(1)
        return "$host/timeshift/${HttpHelper.urlEncode(username)}/${HttpHelper.urlEncode(password)}/$minutes/$stamp/$streamId.${ext.ifBlank { "ts" }}"
    }

    private suspend fun categories(action: String): Map<String, String> {
        val arr = api(mapOf("action" to action)).asArrOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (el in arr) {
            val obj = el.asObjOrNull() ?: continue
            val id = obj.str("category_id")
            if (id.isNotEmpty()) out[id] = obj.str("category_name", unescape = true)
        }
        return out
    }

    suspend fun allLive(ext: String = "ts"): List<MediaItem> {
        val names = runCatching { categories("get_live_categories") }.getOrDefault(emptyMap())
        val arr = api(mapOf("action" to "get_live_streams")).asArrOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val s = el.asObjOrNull() ?: return@mapNotNull null
            val sid = s.str("stream_id")
            if (sid.isEmpty()) return@mapNotNull null
            val catId = s.str("category_id")
            val name = s.str("name", "Unnamed", unescape = true)
            MediaItem(
                name = name,
                url = streamUrl(sid, ext),
                logo = s.str("stream_icon"),
                group = names[catId]?.ifBlank { null } ?: catId.ifBlank { "Ungrouped" },
                kind = MediaKind.LIVE,
                tvgId = s.str("epg_channel_id"),
                tvgName = name,
                itemId = sid,
                ext = ext,
                archive = archiveDays(s)
            )
        }
    }

    suspend fun allMovies(): List<MediaItem> {
        val names = runCatching { categories("get_vod_categories") }.getOrDefault(emptyMap())
        val arr = api(mapOf("action" to "get_vod_streams")).asArrOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val s = el.asObjOrNull() ?: return@mapNotNull null
            val sid = s.str("stream_id")
            if (sid.isEmpty()) return@mapNotNull null
            val ext = s.str("container_extension", "mp4")
            val catId = s.str("category_id")
            MediaItem(
                name = s.str("name", "Unnamed", unescape = true),
                url = movieUrl(sid, ext),
                logo = s.str("stream_icon").ifEmpty { s.str("cover") },
                group = names[catId]?.ifBlank { null } ?: catId.ifBlank { "Ungrouped" },
                kind = MediaKind.MOVIE,
                itemId = sid,
                ext = ext,
                rating = s.str("rating"),
                year = s.str("year"),
                backdrop = s.imageValue("backdrop_path"),
                duration = parseDuration(s.str("duration")),
                added = s.longVal("added")
            )
        }.sortedByDescending { it.added }
    }

    suspend fun allSeries(): List<MediaItem> {
        val names = runCatching { categories("get_series_categories") }.getOrDefault(emptyMap())
        val arr = api(mapOf("action" to "get_series")).asArrOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val s = el.asObjOrNull() ?: return@mapNotNull null
            val sid = s.str("series_id")
            if (sid.isEmpty()) return@mapNotNull null
            val catId = s.str("category_id")
            val releaseYear = s.str("releaseDate").take(4).ifEmpty { s.str("year") }
            MediaItem(
                name = s.str("name", "Unnamed", unescape = true),
                url = "",
                logo = s.str("cover"),
                group = names[catId]?.ifBlank { null } ?: catId.ifBlank { "Ungrouped" },
                kind = MediaKind.SERIES,
                itemId = sid,
                seriesId = sid,
                plot = s.str("plot", unescape = true),
                rating = s.str("rating"),
                backdrop = s.imageValue("backdrop_path"),
                year = releaseYear,
                added = s.longVal("last_modified").takeIf { it > 0L } ?: s.longVal("added")
            )
        }.sortedByDescending { it.added }
    }

    suspend fun seriesEpisodes(seriesId: String): Map<Int, List<MediaItem>> {
        val data = api(mapOf("action" to "get_series_info", "series_id" to seriesId)).asObjOrNull()
            ?: return emptyMap()
        val info = data["info"].asObjOrNull()
        val seriesName = info?.str("name", unescape = true).orEmpty()
        val seriesCover = info?.str("cover").orEmpty()
        val seriesBackdrop = info?.imageValue("backdrop_path").orEmpty()
        val rawEpisodes = data["episodes"] ?: return emptyMap()

        val grouped: Map<String, List<JsonElement>> = when {
            rawEpisodes.asObjOrNull() != null -> {
                rawEpisodes.asObjOrNull()!!.mapValues { (_, v) -> v.asArrOrNull()?.toList().orEmpty() }
            }
            rawEpisodes.asArrOrNull() != null -> mapOf("1" to rawEpisodes.asArrOrNull()!!.toList())
            else -> emptyMap()
        }

        val seasons = LinkedHashMap<Int, List<MediaItem>>()
        for ((seasonKey, epList) in grouped) {
            val seasonNo = seasonKey.toIntOrNull() ?: 0
            val bucket = epList.mapNotNull { el ->
                val ep = el.asObjOrNull() ?: return@mapNotNull null
                val eid = ep.str("id")
                if (eid.isEmpty()) return@mapNotNull null
                val ext = ep.str("container_extension", "mp4")
                val meta = ep["info"].asObjOrNull()
                val epNo = ep.str("episode_num").toIntOrNull() ?: 0
                MediaItem(
                    name = ep.str("title", "Episode $epNo", unescape = true),
                    url = episodeUrl(eid, ext),
                    logo = meta?.str("movie_image").orEmpty().ifEmpty { seriesCover },
                    group = seriesName,
                    kind = MediaKind.EPISODE,
                    itemId = eid,
                    ext = ext,
                    seriesId = seriesId,
                    season = seasonNo,
                    episode = epNo,
                    plot = meta?.str("plot", unescape = true).orEmpty(),
                    rating = meta?.str("rating").orEmpty(),
                    backdrop = meta?.imageValue("backdrop_path").orEmpty().ifEmpty { seriesBackdrop },
                    duration = parseDuration(
                        meta?.str("duration_secs").orEmpty().ifEmpty { meta?.str("duration").orEmpty() }
                    )
                )
            }.sortedBy { it.episode }
            if (bucket.isNotEmpty()) seasons[seasonNo] = bucket
        }
        return seasons.toSortedMap()
    }

    suspend fun shortEpg(streamId: String, limit: Int = 12): List<Programme> {
        val data = api(mapOf("action" to "get_short_epg", "stream_id" to streamId, "limit" to limit.toString()))
        return EpgParser.fromXtream(data, streamId)
    }

    suspend fun fullEpg(streamId: String): List<Programme> {
        val data = api(mapOf("action" to "get_simple_data_table", "stream_id" to streamId))
        return EpgParser.fromXtream(data, streamId)
    }
}
