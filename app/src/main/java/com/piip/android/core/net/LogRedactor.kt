package com.piip.android.core.net

/**
 * Strips account secrets (MAC, Xtream user/pass, Bearer tokens, Gemini API keys)
 * from any error banner, diagnostic text, or log message.
 * Ported directly from PIIP's translate/redact.py.
 */
object LogRedactor {
    private const val MASK = "***"

    private val PARAMS_RE = Regex(
        "(?i)\\b(mac|play_token|token|password|passwd|pass|pwd|username|user|" +
            "api_key|apikey|key|auth|signature|sn|device_id2?)(=|%3D)([^&\\s;\"'|#]+)"
    )
    private val BEARER_RE = Regex("(?i)\\b(Bearer)(\\s+|%20)[A-Za-z0-9._~+/=-]+")
    private val MAC_RE = Regex(
        "(?i)\\b([0-9a-f]{2}(?::|%3A)[0-9a-f]{2}(?::|%3A)[0-9a-f]{2})((?::|%3A)[0-9a-f]{2}){3}\\b"
    )
    private val XTREAM_PATH_RE = Regex(
        "(?i)(/(?:live|movie|series|timeshift)/)([^/\\s]+)/([^/\\s]+)/"
    )
    private val GOOGLE_KEY_RE = Regex("AIza[0-9A-Za-z_-]{20,}")

    fun redact(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        var line = value
        line = PARAMS_RE.replace(line) { "${it.groupValues[1]}${it.groupValues[2]}$MASK" }
        line = BEARER_RE.replace(line) { "${it.groupValues[1]}${it.groupValues[2]}$MASK" }
        line = MAC_RE.replace(line) { "${it.groupValues[1]}:**:**:**" }
        line = XTREAM_PATH_RE.replace(line) { "${it.groupValues[1]}$MASK/$MASK/" }
        line = GOOGLE_KEY_RE.replace(line, "AIza$MASK")
        return line
    }
}
