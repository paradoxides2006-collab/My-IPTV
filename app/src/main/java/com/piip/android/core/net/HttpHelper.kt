package com.piip.android.core.net

import android.text.Html
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object HttpHelper {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun buildQuery(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    private val entityRegex = Regex("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")

    fun unescapeHtml(text: String): String {
        if (!text.contains('&') || !entityRegex.containsMatchIn(text)) return text
        return runCatching {
            Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString()
        }.getOrDefault(text)
    }

    fun parseJson(text: String): JsonElement = json.parseToJsonElement(text)
}

fun JsonElement?.asObjOrNull(): JsonObject? = this as? JsonObject
fun JsonElement?.asArrOrNull(): JsonArray? = this as? JsonArray

fun JsonObject.str(key: String, default: String = "", unescape: Boolean = false): String {
    val el = this[key] ?: return default
    if (el is JsonNull || el is JsonArray || el is JsonObject) return default
    val raw = (el as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) return default
    return if (unescape) HttpHelper.unescapeHtml(raw) else raw
}

fun JsonObject.imageValue(key: String): String {
    val el = this[key] ?: return ""
    return when (el) {
        is JsonArray -> (el.firstOrNull() as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        is JsonPrimitive -> el.contentOrNull?.trim().orEmpty().takeUnless { it.equals("null", true) }.orEmpty()
        else -> ""
    }
}

fun JsonObject.intVal(key: String, default: Int = 0): Int {
    val s = str(key)
    if (s.isEmpty()) return default
    return s.toIntOrNull() ?: s.toDoubleOrNull()?.toInt() ?: default
}

fun JsonObject.longVal(key: String, default: Long = 0L): Long {
    val s = str(key)
    if (s.isEmpty()) return default
    return s.toLongOrNull() ?: s.toDoubleOrNull()?.toLong() ?: default
}
