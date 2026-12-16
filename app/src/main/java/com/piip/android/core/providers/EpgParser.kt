package com.piip.android.core.providers

import android.util.Base64
import android.util.Xml
import com.piip.android.core.model.Programme
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.net.asArrOrNull
import com.piip.android.core.net.asObjOrNull
import com.piip.android.core.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

object EpgParser {
    private const val UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3"
    private val XMLTV_TIME = Regex("^(\\d{14})(?:\\s*([+-]\\d{4}))?")
    private val SQL_TIME = Regex("^(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})")
    private val XMLTV_URL_REGEX = Regex("(?:url-tvg|x-tvg-url)=\"([^\"]+)\"")

    fun parseXmltvTime(text: String?): Long {
        val raw = text?.trim().orEmpty()
        val match = XMLTV_TIME.find(raw) ?: return 0L
        val stamp = match.groupValues[1]
        val offset = match.groupValues[2]
        return runCatching {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            var epoch = (fmt.parse(stamp)?.time ?: return 0L) / 1000L
            if (offset.length == 5) {
                val sign = if (offset[0] == '-') -1 else 1
                val hours = offset.substring(1, 3).toInt()
                val mins = offset.substring(3, 5).toInt()
                epoch -= sign * (hours * 3600L + mins * 60L)
            }
            epoch
        }.getOrDefault(0L)
    }

    fun parseSqlTime(text: String?, assumeUtc: Boolean = true): Long {
        val raw = text?.trim().orEmpty()
        if (!SQL_TIME.containsMatchIn(raw)) return 0L
        return runCatching {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = if (assumeUtc) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()
            }
            (fmt.parse(raw.replace('T', ' '))?.time ?: return 0L) / 1000L
        }.getOrDefault(0L)
    }

    private fun decodeXtreamB64(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        return runCatching {
            val decodedBytes = Base64.decode(text, Base64.DEFAULT)
            val decoded = String(decodedBytes, Charsets.UTF_8)
            val controlCount = decoded.count { it < ' ' && it != '\r' && it != '\n' && it != '\t' }
            if (decoded.isNotEmpty() && controlCount == 0) decoded else text
        }.getOrDefault(text)
    }

    private fun parseEpoch(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty() || text == "0") return 0L
        text.toLongOrNull()?.let { return it }
        text.toDoubleOrNull()?.let { return it.toLong() }
        return parseSqlTime(text)
    }

    fun xmltvUrl(playlistText: String): String {
        val head = playlistText.take(2000)
        val match = XMLTV_URL_REGEX.find(head) ?: return ""
        return match.groupValues[1].split(',').firstOrNull()?.trim().orEmpty()
    }

    fun fromXtream(payload: JsonElement, channelId: String = ""): List<Programme> {
        val rows = payload.asObjOrNull()?.let { obj ->
            obj["epg_listings"].asArrOrNull() ?: obj["data"].asArrOrNull()
        } ?: payload.asArrOrNull() ?: return emptyList()

        return rows.mapNotNull { el ->
            val row = el.asObjOrNull() ?: return@mapNotNull null
            val startRaw = row.str("start_timestamp").ifEmpty { row.str("start") }
            val stopRaw = row.str("stop_timestamp")
                .ifEmpty { row.str("end") }
                .ifEmpty { row.str("stop") }
            Programme(
                channel = row.str("channel_id", channelId),
                start = parseEpoch(startRaw),
                stop = parseEpoch(stopRaw),
                title = decodeXtreamB64(row.str("title")),
                desc = decodeXtreamB64(row.str("description").ifEmpty { row.str("descr") })
            )
        }.sortedBy { it.start }
    }

    fun fromStalker(payload: JsonElement, channelId: String = ""): List<Programme> {
        val js = payload.asObjOrNull()?.get("js") ?: payload
        val rows = js.asObjOrNull()?.get("data").asArrOrNull() ?: js.asArrOrNull() ?: return emptyList()
        return rows.mapNotNull { el ->
            val row = el.asObjOrNull() ?: return@mapNotNull null
            val startRaw = row.str("start_timestamp").ifEmpty { row.str("time") }
            val stopRaw = row.str("stop_timestamp").ifEmpty { row.str("time_to") }
            Programme(
                channel = row.str("ch_id", channelId),
                start = parseEpoch(startRaw),
                stop = parseEpoch(stopRaw),
                title = row.str("name"),
                desc = row.str("descr")
            )
        }.sortedBy { it.start }
    }

    fun parseXmltv(rawBytes: ByteArray, wanted: Set<String>? = null): Map<String, List<Programme>> {
        val isGzip = rawBytes.size >= 2 && rawBytes[0] == 0x1f.toByte() && rawBytes[1] == 0x8b.toByte()
        val stream: InputStream = if (isGzip) {
            GZIPInputStream(ByteArrayInputStream(rawBytes))
        } else {
            ByteArrayInputStream(rawBytes)
        }

        val out = LinkedHashMap<String, MutableList<Programme>>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(stream, "UTF-8")

        var inProgramme = false
        var currentCh = ""
        var currentStart = 0L
        var currentStop = 0L
        var currentTitle = ""
        var currentDesc = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "programme" -> {
                            currentCh = parser.getAttributeValue(null, "channel").orEmpty()
                            val wantedHit = currentCh.isNotEmpty() && (wanted == null || currentCh in wanted)
                            if (wantedHit) {
                                inProgramme = true
                                currentStart = parseXmltvTime(parser.getAttributeValue(null, "start"))
                                currentStop = parseXmltvTime(parser.getAttributeValue(null, "stop"))
                                currentTitle = ""
                                currentDesc = ""
                            }
                        }
                        "title" -> if (inProgramme) {
                            currentTitle = parser.nextText().orEmpty()
                        }
                        "desc" -> if (inProgramme) {
                            currentDesc = parser.nextText().orEmpty()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "programme" && inProgramme) {
                        out.getOrPut(currentCh) { mutableListOf() }.add(
                            Programme(currentCh, currentStart, currentStop, currentTitle, currentDesc)
                        )
                        inProgramme = false
                    }
                }
            }
            event = parser.next()
        }
        stream.close()
        out.values.forEach { list -> list.sortBy { it.start } }
        return out
    }

    suspend fun fetchXmltv(
        url: String,
        wanted: Set<String>? = null,
        userAgent: String = UA
    ): Map<String, List<Programme>> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "gzip")
            .build()
        HttpHelper.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("XMLTV HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: return@use emptyMap()
            parseXmltv(bytes, wanted)
        }
    }
}

class EpgIndex(initial: Map<String, List<Programme>> = emptyMap()) {
    private val data = LinkedHashMap<String, List<Programme>>(initial)

    fun put(channelId: String, programmes: List<Programme>) {
        data[channelId] = programmes.sortedBy { it.start }
    }

    fun putAll(entries: Map<String, List<Programme>>) {
        entries.forEach { (k, v) -> put(k, v) }
    }

    fun get(channelId: String): List<Programme> = data[channelId].orEmpty()

    fun nowNext(channelId: String, nowSec: Long = System.currentTimeMillis() / 1000L): Pair<Programme?, Programme?> {
        val progs = get(channelId)
        var current: Programme? = null
        var next: Programme? = null
        for (p in progs) {
            if (p.runningAt(nowSec)) {
                current = p
            } else if (p.start > nowSec) {
                next = p
                break
            }
        }
        if (current == null && next == null && progs.isNotEmpty()) {
            next = progs.firstOrNull { it.start > nowSec }
        }
        return current to next
    }
}
