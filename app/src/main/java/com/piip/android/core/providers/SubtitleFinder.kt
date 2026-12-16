package com.piip.android.core.providers

import com.piip.android.core.model.SubtitleCandidate
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.net.asArrOrNull
import com.piip.android.core.net.asObjOrNull
import com.piip.android.core.net.intVal
import com.piip.android.core.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

class SubtitleFinder(
    private val openSubtitlesKey: String = "",
    private val subDlKey: String = "",
    private val defaultLanguage: String = "Persian"
) {
    val configured: Boolean
        get() = openSubtitlesKey.isNotBlank() || subDlKey.isNotBlank()

    companion object {
        private const val OS_API = "https://api.opensubtitles.com/api/v1"
        private const val SUBDL_API = "https://api.subdl.com/api/v1/subtitles"
        private const val SUBDL_DL = "https://dl.subdl.com"
        private const val UA = "PIIP v3.0"

        private val LANG_OS = mapOf("Persian" to "fa", "Arabic" to "ar", "English" to "en", "Turkish" to "tr")
        private val LANG_SUBDL = mapOf("Persian" to "FA", "Arabic" to "AR", "English" to "EN", "Turkish" to "TR")

        private val YEAR_RE = Regex("\\b(19|20)\\d{2}\\b")
        private val SXXEYY_RE = Regex("\\bS(\\d{1,2})[\\s._-]*E(\\d{1,3})\\b", RegexOption.IGNORE_CASE)
        private val NOISE_RE = Regex(
            "\\b(1080p|720p|2160p|4k|uhd|hdr|web-?dl|webrip|bluray|brrip|hdtv|x264|x265|h264|h265|hevc|aac|ac3|dts|dual|multi|subbed|dubbed)\\b",
            RegexOption.IGNORE_CASE
        )

        fun cleanTitle(name: String): String {
            var text = name.replace(Regex("\\.(mkv|mp4|avi|ts|m4v)$", RegexOption.IGNORE_CASE), "")
            text = SXXEYY_RE.replace(text, " ")
            text = NOISE_RE.replace(text, " ")
            text = text.replace(Regex("[._]+"), " ")
            text = text.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)"), " ")
            text = YEAR_RE.replace(text, " ")
            return text.replace(Regex("\\s+"), " ").trim(' ', '-')
        }

        fun seasonEpisode(name: String): Pair<Int, Int> {
            val m = SXXEYY_RE.find(name) ?: return 0 to 0
            return (m.groupValues[1].toIntOrNull() ?: 0) to (m.groupValues[2].toIntOrNull() ?: 0)
        }
    }

    suspend fun search(name: String, language: String = defaultLanguage): Pair<List<SubtitleCandidate>, List<String>> =
        withContext(Dispatchers.IO) {
            val query = cleanTitle(name)
            val (season, episode) = seasonEpisode(name)
            val results = mutableListOf<SubtitleCandidate>()
            val errors = mutableListOf<String>()

            if (openSubtitlesKey.isNotBlank()) {
                runCatching { searchOpenSubtitles(query, language, season, episode) }
                    .onSuccess { results.addAll(it) }
                    .onFailure { errors.add("OpenSubtitles: ${it.message}") }
            }
            if (subDlKey.isNotBlank()) {
                runCatching { searchSubDl(query, language, season, episode) }
                    .onSuccess { results.addAll(it) }
                    .onFailure { errors.add("SubDL: ${it.message}") }
            }

            val wanted = (LANG_OS[language] ?: "fa").lowercase(Locale.US)
            results.sortWith(
                compareBy<SubtitleCandidate> { if (it.language.lowercase(Locale.US).startsWith(wanted)) 0 else 1 }
                    .thenByDescending { it.downloads }
            )
            results to errors
        }

    private fun searchOpenSubtitles(query: String, language: String, season: Int, episode: Int): List<SubtitleCandidate> {
        val params = LinkedHashMap<String, String>()
        params["query"] = query
        params["languages"] = LANG_OS[language] ?: "fa"
        if (season > 0 && episode > 0) {
            params["season_number"] = season.toString()
            params["episode_number"] = episode.toString()
        }
        val req = Request.Builder()
            .url("$OS_API/subtitles?${HttpHelper.buildQuery(params)}")
            .header("Api-Key", openSubtitlesKey.trim())
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .build()
        HttpHelper.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val data = HttpHelper.parseJson(resp.body?.string().orEmpty()).asObjOrNull()
            val rows = data?.get("data").asArrOrNull() ?: return emptyList()
            return rows.mapNotNull { el ->
                val attrs = el.asObjOrNull()?.get("attributes").asObjOrNull() ?: return@mapNotNull null
                val firstFile = attrs["files"].asArrOrNull()?.firstOrNull().asObjOrNull() ?: return@mapNotNull null
                val fileId = firstFile.str("file_id")
                if (fileId.isEmpty()) return@mapNotNull null
                SubtitleCandidate(
                    source = "OpenSubtitles",
                    name = firstFile.str("file_name").ifEmpty { attrs.str("release", query) },
                    language = attrs.str("language"),
                    downloads = attrs.intVal("download_count"),
                    ref = fileId,
                    release = attrs.str("release")
                )
            }
        }
    }

    private fun searchSubDl(query: String, language: String, season: Int, episode: Int): List<SubtitleCandidate> {
        val params = LinkedHashMap<String, String>()
        params["api_key"] = subDlKey.trim()
        params["film_name"] = query
        params["languages"] = LANG_SUBDL[language] ?: "FA"
        params["subs_per_page"] = "30"
        if (season > 0 && episode > 0) {
            params["season_number"] = season.toString()
            params["episode_number"] = episode.toString()
        }
        val req = Request.Builder()
            .url("$SUBDL_API?${HttpHelper.buildQuery(params)}")
            .header("User-Agent", UA)
            .build()
        HttpHelper.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val data = HttpHelper.parseJson(resp.body?.string().orEmpty()).asObjOrNull()
            val rows = data?.get("subtitles").asArrOrNull() ?: return emptyList()
            return rows.mapNotNull { el ->
                val row = el.asObjOrNull() ?: return@mapNotNull null
                val url = row.str("url")
                if (url.isEmpty()) return@mapNotNull null
                SubtitleCandidate(
                    source = "SubDL",
                    name = row.str("release_name").ifEmpty { row.str("name", query) },
                    language = row.str("language").ifEmpty { row.str("lang") },
                    downloads = 0,
                    ref = url,
                    release = row.str("release_name")
                )
            }
        }
    }

    suspend fun download(candidate: SubtitleCandidate): ByteArray = withContext(Dispatchers.IO) {
        when (candidate.source) {
            "OpenSubtitles" -> {
                val bodyJson = "{\"file_id\":${candidate.ref}}"
                val req = Request.Builder()
                    .url("$OS_API/download")
                    .header("Api-Key", openSubtitlesKey.trim())
                    .header("User-Agent", UA)
                    .header("Accept", "application/json")
                    .post(bodyJson.toRequestBody("application/json".toMediaType()))
                    .build()
                val link = HttpHelper.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("OpenSubtitles HTTP ${resp.code}")
                    val obj = HttpHelper.parseJson(resp.body?.string().orEmpty()).asObjOrNull()
                    obj?.str("link").orEmpty().ifEmpty { error("لینک دانلود زیرنویس دریافت نشد.") }
                }
                HttpHelper.client.newCall(Request.Builder().url(link).header("User-Agent", UA).build())
                    .execute().use { it.body?.bytes() ?: ByteArray(0) }
            }
            "SubDL" -> {
                val url = if (candidate.ref.startsWith("http")) candidate.ref
                else "$SUBDL_DL/${candidate.ref.trimStart('/')}"
                HttpHelper.client.newCall(Request.Builder().url(url).header("User-Agent", UA).build())
                    .execute().use { it.body?.bytes() ?: ByteArray(0) }
            }
            else -> error("سرویس زیرنویس ناشناخته: ${candidate.source}")
        }
    }
}
