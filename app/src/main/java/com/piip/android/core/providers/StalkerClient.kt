package com.piip.android.core.providers

import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.MediaKind
import com.piip.android.core.model.Programme
import com.piip.android.core.model.parseDuration
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.net.asArrOrNull
import com.piip.android.core.net.asObjOrNull
import com.piip.android.core.net.intVal
import com.piip.android.core.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StalkerException(message: String) : Exception(message)

class StalkerClient(
    portal: String,
    rawMac: String,
    private val userAgent: String = DEFAULT_UA,
    private val timezone: String = "Europe/London"
) {
    val root: String = portalRoot(portal)
    val mac: String = normaliseMac(rawMac)
    var token: String = ""
        private set
    private var endpoint: String? = null
    private var profile: JsonObject? = null

    companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        const val X_UA = "Model: MAG250; Link: WiFi"

        private val ENDPOINTS = listOf("/portal.php", "/server/load.php", "/stalker_portal/server/load.php")
        private val MAC_RE = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
        private val URL_IN_CMD = Regex("(https?://\\S+)")
        private val INLINE_HEADER = Regex("[|#](?:Authorization|User-Agent|Cookie|Referer)=.*$", RegexOption.IGNORE_CASE)
        private val CMD_PREFIXES = listOf("ffmpeg", "ffrt", "vlc", "auto", "mpegts")
        private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "0.0.0.0", "::1")
        private val STREAM_KEYS = listOf("stream", "file", "id")
        private val NO_DATE = setOf("", "0", "null", "none", "0000-00-00", "0000-00-00 00:00:00")
        private val EXPIRY_KEYS = listOf(
            "expire_billing_date", "end_date", "tariff_expired_date", "expire_date", "exp_date"
        )

        fun normaliseMac(mac: String): String {
            val raw = mac.replace(Regex("[^0-9A-Fa-f]"), "")
            if (raw.length != 12) return mac.trim().uppercase(Locale.US)
            return raw.chunked(2).joinToString(":").uppercase(Locale.US)
        }

        fun validMac(mac: String): Boolean = MAC_RE.matches(normaliseMac(mac))

        fun portalRoot(url: String): String {
            var u = url.trim().trimEnd('/')
            if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
                u = "http://$u"
            }
            if (u.endsWith("/c", ignoreCase = true)) {
                u = u.dropLast(2)
            }
            return u.trimEnd('/')
        }

        fun stripPrefix(cmd: String): String {
            val text = cmd.trim()
            for (prefix in CMD_PREFIXES) {
                if (text.startsWith("$prefix ", ignoreCase = true)) {
                    return text.substring(prefix.length).trim()
                }
            }
            return text
        }

        fun cleanCmd(cmd: String): String {
            if (cmd.isBlank()) return ""
            val value = URL_IN_CMD.find(cmd)?.groupValues?.get(1) ?: stripPrefix(cmd)
            return INLINE_HEADER.replace(value, "")
        }

        fun resolveUrl(url: String, portal: String): String {
            val value = cleanCmd(url)
            if (value.isEmpty()) return ""
            val pRoot = portalRoot(portal)
            val parsed = runCatching { URI(value) }.getOrNull() ?: return value
            val host = parsed.host?.lowercase(Locale.US)
            return when {
                host != null && host in LOCAL_HOSTS -> {
                    val base = runCatching { URI(pRoot) }.getOrNull() ?: return value
                    val scheme = base.scheme ?: "http"
                    val auth = base.rawAuthority ?: return value
                    val path = parsed.rawPath?.ifEmpty { "/" } ?: "/"
                    val q = parsed.rawQuery?.let { "?$it" }.orEmpty()
                    "$scheme://$auth$path$q"
                }
                parsed.scheme.isNullOrBlank() -> "$pRoot/${value.trimStart('/')}"
                else -> value
            }
        }

        fun directUrl(cmd: String): String {
            val url = stripPrefix(cmd)
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return ""
            val host = runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
            return if (host.isNotEmpty() && host !in LOCAL_HOSTS) url else ""
        }

        private fun queryValue(url: String, key: String): String? {
            val cut = url.indexOf('?')
            if (cut == -1) return null
            val marker = "$key="
            for (part in url.substring(cut + 1).split('&')) {
                if (part.startsWith(marker)) return part.substring(marker.length)
            }
            return null
        }

        fun linkIsWorse(answer: String, original: String): Boolean {
            if (answer.isEmpty() || original.isEmpty()) return false
            for (key in STREAM_KEYS) {
                val had = queryValue(original, key)
                val got = queryValue(answer, key)
                if (!had.isNullOrEmpty() && got == "") return true
            }
            return false
        }

        private fun replaceQueryValue(url: String, key: String, value: String): String {
            val cut = url.indexOf('?')
            if (cut == -1) return url
            val head = url.substring(0, cut + 1)
            val parts = url.substring(cut + 1).split('&').map { part ->
                if (part.startsWith("$key=")) "$key=$value" else part
            }
            return head + parts.joinToString("&")
        }

        fun repairLink(answer: String, original: String): String {
            var fixed = answer
            for (key in STREAM_KEYS) {
                val had = queryValue(original, key)
                if (!had.isNullOrEmpty() && queryValue(fixed, key) == "") {
                    fixed = replaceQueryValue(fixed, key, had)
                }
            }
            return fixed
        }

        private fun archiveDays(row: JsonObject): Int {
            val flag = row.str("tv_archive").ifEmpty { row.str("archive", "0") }
            if (flag.isEmpty() || flag == "0" || flag.equals("false", true)) return 0
            val hours = row.str("tv_archive_duration", "0").toDoubleOrNull()?.toInt() ?: 0
            return if (hours > 0) ((hours + 23) / 24).coerceAtLeast(1) else 1
        }

        fun formatExpiry(raw: String): String {
            val text = raw.trim()
            if (text.lowercase(Locale.US) in NO_DATE) return ""
            text.toLongOrNull()?.let { ts ->
                return runCatching {
                    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ts * 1000L))
                }.getOrDefault("")
            }
            return text.removeSuffix(" 00:00:00")
        }
    }

    fun requestHeaders(): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        map["User-Agent"] = userAgent
        map["X-User-Agent"] = X_UA
        map["Referer"] = "$root/c/"
        map["Accept"] = "*/*"
        map["Cookie"] = "mac=${HttpHelper.urlEncode(mac)}; stb_lang=en; timezone=${HttpHelper.urlEncode(timezone)}"
        if (token.isNotEmpty()) {
            map["Authorization"] = "Bearer $token"
        }
        return map
    }

    private suspend fun get(ep: String, params: Map<String, String>): JsonObject =
        withContext(Dispatchers.IO) {
            val full = LinkedHashMap(params)
            full["JsHttpRequest"] = "1-xml"
            val url = "$root$ep?${HttpHelper.buildQuery(full)}"
            val builder = Request.Builder().url(url)
            requestHeaders().forEach { (k, v) -> builder.header(k, v) }
            HttpHelper.client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw StalkerException("HTTP ${resp.code}")
                val text = resp.body?.string().orEmpty().trim()
                if (text.isEmpty()) throw StalkerException("پاسخ خالی از پورتال Stalker")
                HttpHelper.parseJson(text).asObjOrNull()
                    ?: throw StalkerException("پاسخ پورتال JSON معتبر نیست")
            }
        }

    private suspend fun call(params: Map<String, String>): JsonObject {
        endpoint?.let { return get(it, params) }
        var lastError: Throwable? = null
        for (ep in ENDPOINTS) {
            try {
                val data = get(ep, params)
                if (data.containsKey("js")) {
                    endpoint = ep
                    return data
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw StalkerException("آدرس API پورتال پیدا نشد (${lastError?.message ?: "?"})")
    }

    suspend fun connect(): String {
        if (!validMac(mac)) throw StalkerException("آدرس MAC نامعتبر است: $mac")
        val data = call(mapOf("type" to "stb", "action" to "handshake", "token" to "", "prehash" to ""))
        val tok = data["js"].asObjOrNull()?.str("token").orEmpty()
        if (tok.isEmpty()) throw StalkerException("پورتال توکن صادر نکرد (ممکن است MAC مجاز نباشد).")
        token = tok
        profile = runCatching { getProfile() }.getOrNull()
        return token
    }

    private suspend fun getProfile(): JsonObject? {
        val data = call(
            mapOf(
                "type" to "stb",
                "action" to "get_profile",
                "hd" to "1",
                "ver" to "ImageDescription: 0.2.18-r14-pub-250; ImageDate: Wed Aug 29 10:33:42 EEST 2018; PORTAL version: 5.3.0; API Version: JS API version: 343; STB API version: 146; Player Engine version: 0x58c",
                "device_id" to "",
                "device_id2" to "",
                "signature" to "",
                "auth_second_step" to "0",
                "hw_version" to "1.7-BD-00",
                "not_valid_token" to "0",
                "num_banks" to "2",
                "stb_type" to "MAG250",
                "client_type" to "STB",
                "image_version" to "218",
                "video_out" to "hdmi"
            )
        )
        return data["js"].asObjOrNull()
    }

    suspend fun expiry(): String {
        profile?.let { prof ->
            for (k in EXPIRY_KEYS) {
                val v = formatExpiry(prof.str(k))
                if (v.isNotEmpty()) return v
            }
        }
        return runCatching {
            val data = call(mapOf("type" to "account_info", "action" to "get_main_info"))
            formatExpiry(data["js"].asObjOrNull()?.str("end_date").orEmpty())
        }.getOrDefault("")
    }

    suspend fun genres(): Map<String, String> {
        val arr = call(mapOf("type" to "itv", "action" to "get_genres"))["js"].asArrOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (el in arr) {
            val obj = el.asObjOrNull() ?: continue
            val id = obj.str("id")
            if (id.isNotEmpty()) out[id] = obj.str("title").ifEmpty { obj.str("name") }
        }
        return out
    }

    private fun channelItem(row: JsonObject, names: Map<String, String>): MediaItem? {
        val cid = row.str("id")
        if (cid.isEmpty()) return null
        val genreId = row.str("tv_genre_id")
        return MediaItem(
            name = row.str("name", "Unnamed"),
            url = "",
            logo = row.str("logo"),
            group = names[genreId]?.ifBlank { null } ?: "Ungrouped",
            kind = MediaKind.LIVE,
            itemId = cid,
            tvgId = row.str("xmltv_id"),
            cmd = row.str("cmd"),
            archive = archiveDays(row),
            portalUrl = "$root/c/",
            mac = mac,
            authToken = token
        )
    }

    suspend fun channels(): List<MediaItem> {
        val names = runCatching { genres() }.getOrDefault(emptyMap())
        var failure: Throwable? = null
        val direct = try {
            val js = call(mapOf("type" to "itv", "action" to "get_all_channels"))["js"]
            val rows = js.asObjOrNull()?.get("data").asArrOrNull() ?: js.asArrOrNull()
            rows?.mapNotNull { it.asObjOrNull()?.let { r -> channelItem(r, names) } }.orEmpty()
        } catch (t: Throwable) {
            failure = t
            emptyList()
        }
        if (direct.isNotEmpty()) return direct

        val seen = HashSet<String>()
        val out = mutableListOf<MediaItem>()
        for (page in 1..60) {
            val js = runCatching {
                call(
                    mapOf(
                        "type" to "itv",
                        "action" to "get_ordered_list",
                        "genre" to "*",
                        "fav" to "0",
                        "sortby" to "number",
                        "hd" to "0",
                        "p" to page.toString()
                    )
                )["js"]
            }.getOrNull() ?: break
            val rows = js.asObjOrNull()?.get("data").asArrOrNull() ?: js.asArrOrNull() ?: break
            val batch = rows.mapNotNull { it.asObjOrNull()?.let { r -> channelItem(r, names) } }
            val fresh = batch.filter { seen.add(it.itemId) }
            if (fresh.isEmpty()) break
            out.addAll(fresh)
            val total = js.asObjOrNull()?.intVal("total_items") ?: 0
            val perPage = js.asObjOrNull()?.intVal("max_page_items") ?: 0
            if (total > 0 && perPage > 0 && page * perPage >= total) break
        }
        if (out.isEmpty() && failure != null) throw failure
        return out
    }

    suspend fun allVod(maxPages: Int = 25, search: String = ""): List<MediaItem> {
        val catMap = runCatching {
            val arr = call(mapOf("type" to "vod", "action" to "get_categories"))["js"].asArrOrNull()
            arr?.mapNotNull { el ->
                val o = el.asObjOrNull() ?: return@mapNotNull null
                o.str("id") to o.str("title").ifEmpty { o.str("name") }
            }?.toMap().orEmpty()
        }.getOrDefault(emptyMap())

        val seen = HashSet<String>()
        val out = mutableListOf<MediaItem>()
        for (page in 1..maxPages) {
            val params = LinkedHashMap<String, String>()
            params["type"] = "vod"
            params["action"] = "get_ordered_list"
            params["category"] = "*"
            params["sortby"] = "added"
            params["p"] = page.toString()
            if (search.isNotBlank()) params["search"] = search
            val js = call(params)["js"]
            val rows = js.asObjOrNull()?.get("data").asArrOrNull() ?: js.asArrOrNull() ?: break
            val batch = rows.mapNotNull { el ->
                val row = el.asObjOrNull() ?: return@mapNotNull null
                val vid = row.str("id")
                if (vid.isEmpty()) return@mapNotNull null
                val catId = row.str("category_id")
                MediaItem(
                    name = row.str("name", "Unnamed"),
                    url = "",
                    logo = row.str("screenshot_uri"),
                    group = catMap[catId]?.ifBlank { null } ?: catId.ifBlank { "Movies" },
                    kind = MediaKind.MOVIE,
                    itemId = vid,
                    year = row.str("year"),
                    rating = row.str("rating_imdb"),
                    backdrop = row.str("background").ifEmpty { row.str("backdrop") },
                    duration = parseDuration(row.str("time")),
                    plot = row.str("description"),
                    cmd = row.str("cmd"),
                    portalUrl = "$root/c/",
                    mac = mac,
                    authToken = token
                )
            }
            val fresh = batch.filter { seen.add(it.itemId) }
            if (fresh.isEmpty()) break
            out.addAll(fresh)
            val total = js.asObjOrNull()?.intVal("total_items") ?: 0
            if (total > 0 && out.size >= total) break
        }
        return out
    }

    suspend fun allSeries(maxPages: Int = 20, search: String = ""): List<MediaItem> {
        val catMap = runCatching {
            val arr = call(mapOf("type" to "series", "action" to "get_categories"))["js"].asArrOrNull()
            arr?.mapNotNull { el ->
                val o = el.asObjOrNull() ?: return@mapNotNull null
                o.str("id") to o.str("title").ifEmpty { o.str("name") }
            }?.toMap().orEmpty()
        }.getOrDefault(emptyMap())

        val seen = HashSet<String>()
        val out = mutableListOf<MediaItem>()
        for (page in 1..maxPages) {
            val params = LinkedHashMap<String, String>()
            params["type"] = "series"
            params["action"] = "get_ordered_list"
            params["category"] = "*"
            params["sortby"] = "added"
            params["p"] = page.toString()
            if (search.isNotBlank()) params["search"] = search
            val js = runCatching { call(params)["js"] }.getOrNull() ?: break
            val rows = js.asObjOrNull()?.get("data").asArrOrNull() ?: js.asArrOrNull() ?: break
            val batch = rows.mapNotNull { el ->
                val row = el.asObjOrNull() ?: return@mapNotNull null
                val sid = row.str("id").ifEmpty { row.str("movie_id") }
                if (sid.isEmpty()) return@mapNotNull null
                val catId = row.str("category_id")
                MediaItem(
                    name = row.str("name").ifEmpty { row.str("title", "Unnamed") },
                    url = "",
                    logo = row.str("screenshot_uri").ifEmpty { row.str("logo") },
                    group = catMap[catId]?.ifBlank { null } ?: catId.ifBlank { "Series" },
                    kind = MediaKind.SERIES,
                    itemId = sid,
                    seriesId = sid,
                    year = row.str("year"),
                    rating = row.str("rating_imdb").ifEmpty { row.str("rating") },
                    backdrop = row.str("background").ifEmpty { row.str("backdrop") },
                    plot = row.str("description"),
                    cmd = row.str("cmd"),
                    portalUrl = "$root/c/",
                    mac = mac,
                    authToken = token
                )
            }
            val fresh = batch.filter { seen.add(it.itemId) }
            if (fresh.isEmpty()) break
            out.addAll(fresh)
        }
        return out
    }

    private data class EpisodeRow(
        val obj: JsonObject,
        val season: Int,
        val cmd: String,
        val name: String
    )

    private fun extractEpisodeRows(root: JsonElement): List<EpisodeRow> {
        val out = mutableListOf<EpisodeRow>()
        fun walk(node: JsonElement, season: Int, parentCmd: String, parentName: String) {
            node.asArrOrNull()?.let { arr ->
                arr.forEach { walk(it, season, parentCmd, parentName) }
                return
            }
            val obj = node.asObjOrNull() ?: return
            val localSeason = obj.intVal("season").takeIf { it > 0 }
                ?: obj.intVal("season_num").takeIf { it > 0 }
                ?: season
            val cmd = obj.str("cmd").ifEmpty { parentCmd }
            val name = obj.str("name").ifEmpty { obj.str("title") }.ifEmpty { parentName }
            val children = obj["episodes"] ?: obj["series"] ?: obj["seasons"]
            if (children != null && (children.asArrOrNull()?.isNotEmpty() == true || children.asObjOrNull()?.isNotEmpty() == true)) {
                walk(children, localSeason, cmd, name)
                return
            }
            if (cmd.isNotEmpty() || obj.str("id").isNotEmpty()) {
                out.add(EpisodeRow(obj, localSeason, cmd, name))
            }
        }
        walk(root, 0, "", "")
        return out
    }

    suspend fun seriesEpisodes(seriesId: String): Map<Int, List<MediaItem>> {
        val attempts = listOf(
            mapOf("type" to "series", "action" to "get_ordered_list", "movie_id" to seriesId, "p" to "1"),
            mapOf("type" to "series", "action" to "get_episodes", "movie_id" to seriesId, "p" to "1"),
            mapOf("type" to "vod", "action" to "get_ordered_list", "movie_id" to seriesId, "p" to "1")
        )
        var rows: List<EpisodeRow> = emptyList()
        for (params in attempts) {
            val js = runCatching { call(params)["js"] }.getOrNull() ?: continue
            val rootEl = js.asObjOrNull()?.get("data") ?: js
            val parsed = extractEpisodeRows(rootEl)
            if (parsed.isNotEmpty()) {
                rows = parsed
                break
            }
        }
        val items = rows.mapIndexed { idx, r ->
            val epNo = r.obj.intVal("episode_num").takeIf { it > 0 }
                ?: r.obj.intVal("episode").takeIf { it > 0 }
                ?: (idx + 1)
            MediaItem(
                name = r.name.ifEmpty { "Episode $epNo" },
                url = "",
                kind = MediaKind.EPISODE,
                itemId = r.obj.str("id", "$seriesId-${idx + 1}"),
                seriesId = seriesId,
                season = r.season.coerceAtLeast(1),
                episode = epNo,
                logo = r.obj.str("screenshot_uri").ifEmpty { r.obj.str("logo") },
                duration = parseDuration(r.obj.str("time")),
                plot = r.obj.str("description"),
                cmd = r.cmd,
                portalUrl = "$root/c/",
                mac = mac,
                authToken = token
            )
        }
        return items.groupBy { it.season }.toSortedMap()
    }

    suspend fun shortEpg(channelId: String, size: Int = 12): List<Programme> {
        val data = call(mapOf("type" to "itv", "action" to "get_short_epg", "ch_id" to channelId, "size" to size.toString()))
        return EpgParser.fromStalker(data, channelId)
    }

    suspend fun createLink(cmd: String, isVod: Boolean = false): String {
        if (cmd.isBlank()) throw StalkerException("توکن cmd برای پخش موجود نیست.")
        val data = call(
            mapOf(
                "type" to if (isVod) "vod" else "itv",
                "action" to "create_link",
                "cmd" to cmd,
                "series" to if (isVod) "1" else "0",
                "forced_storage" to "0",
                "disable_ad" to "0",
                "download" to "0"
            )
        )
        val rawUrl = data["js"].asObjOrNull()?.str("cmd").orEmpty()
        val url = resolveUrl(rawUrl, root)
        val original = directUrl(cmd)
        if (linkIsWorse(url, original)) return repairLink(url, original)
        if (url.isNotEmpty()) return url
        if (original.isNotEmpty()) return original
        throw StalkerException("پورتال لینک قابل پخش برنگرداند.")
    }

    suspend fun resolve(item: MediaItem): MediaItem {
        if (token.isEmpty()) connect()
        val cmd = item.cmd.ifEmpty { item.plot }
        val resolvedUrl = try {
            createLink(cmd, isVod = item.kind != MediaKind.LIVE)
        } catch (t: Throwable) {
            directUrl(cmd).ifEmpty { throw t }
        }
        return item.copy(
            url = resolvedUrl,
            authToken = token,
            portalUrl = "$root/c/",
            mac = mac
        )
    }
}
