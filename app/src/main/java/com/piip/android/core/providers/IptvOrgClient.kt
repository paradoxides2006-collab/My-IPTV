package com.piip.android.core.providers

import android.content.Context
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.net.asArrOrNull
import com.piip.android.core.net.asObjOrNull
import com.piip.android.core.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Locale

data class IptvOrgEntry(
    val name: String,
    val code: String,
    val kind: String
) {
    fun playlistUrl(): String = "https://iptv-org.github.io/iptv/$kind/${code.lowercase(Locale.US)}.m3u"
}

class IptvOrgClient(private val context: Context) {
    companion object {
        private const val API = "https://iptv-org.github.io/api"
        private const val UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3"
        private const val CACHE_TTL_MS = 24L * 3600L * 1000L
    }

    private fun cacheFile(name: String): File {
        val dir = File(context.cacheDir, "iptvorg")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, name)
    }

    private suspend fun fetchJsonText(endpoint: String): String = withContext(Dispatchers.IO) {
        val file = cacheFile(endpoint)
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_TTL_MS) {
            return@withContext file.readText()
        }
        try {
            val req = Request.Builder()
                .url("$API/$endpoint")
                .header("User-Agent", UA)
                .build()
            HttpHelper.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val text = resp.body?.string().orEmpty()
                runCatching { file.writeText(text) }
                text
            }
        } catch (t: Throwable) {
            if (file.exists()) return@withContext file.readText()
            throw t
        }
    }

    suspend fun catalogue(kind: String): List<IptvOrgEntry> {
        val endpoint = when (kind) {
            "countries" -> "countries.json"
            "categories" -> "categories.json"
            "languages" -> "languages.json"
            "regions" -> "regions.json"
            else -> "countries.json"
        }
        val arr = HttpHelper.parseJson(fetchJsonText(endpoint)).asArrOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.asObjOrNull() ?: return@mapNotNull null
            val code = obj.str("id").ifEmpty { obj.str("code") }.lowercase(Locale.US)
            if (code.isEmpty()) return@mapNotNull null
            val name = obj.str("name", code.uppercase(Locale.US))
            IptvOrgEntry(name = name, code = code, kind = kind)
        }.sortedBy { it.name.lowercase(Locale.US) }
    }
}
