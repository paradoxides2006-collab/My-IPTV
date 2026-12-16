package com.piip.android.core.translate

import android.os.SystemClock
import android.util.Base64
import com.piip.android.core.net.HttpHelper
import com.piip.android.core.net.LogRedactor
import com.piip.android.core.net.asArrOrNull
import com.piip.android.core.net.asObjOrNull
import com.piip.android.core.net.str
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class GeminiTestResult(
    val ok: Boolean,
    val message: String,
    val isEdgeBlock: Boolean = false
)

class GeminiLiveTranslator(
    private val apiKey: String,
    private val model: String = TRANSLATE_MODEL,
    private val language: String = "Persian",
    private val silenceGateEnabled: Boolean = true,
    private val backlogSecondsProvider: () -> Float = { 0f },
    private val onAudio24k: (ByteArray) -> Unit,
    private val onStateChange: (String) -> Unit
) {
    companion object {
        const val ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        const val TRANSLATE_MODEL = "gemini-3.5-live-translate-preview"

        val MODELS = listOf(
            TRANSLATE_MODEL,
            "gemini-3.1-flash-live-preview",
            "gemini-2.5-flash-native-audio-preview-12-2025"
        )

        val LANGUAGES = listOf(
            "Persian" to "فارسی (fa)",
            "Arabic" to "عربی (ar)",
            "English" to "انگلیسی (en)",
            "Turkish" to "ترکی (tr)",
            "Kurdish" to "کردی (ku)",
            "Azerbaijani" to "آذربایجانی (az)"
        )

        private val LANGUAGE_CODES = mapOf(
            "Persian" to "fa",
            "Farsi" to "fa",
            "Arabic" to "ar",
            "English" to "en",
            "Turkish" to "tr",
            "Kurdish" to "ku",
            "Azerbaijani" to "az"
        )

        const val IN_RATE = 16000
        const val IN_BPS = IN_RATE * 2
        const val CHUNK_BYTES = 3200                 // 100 ms mono s16le @ 16 kHz

        // Tuned directly from e2dub_audio_helper.py
        private const val MAX_QUEUE_FRAMES = 50      // 5 s bounded queue
        private const val RESUME_KEEP_FRAMES = 20    // 2 s kept across fast rotation
        private const val INPUT_PREROLL_FRAMES = 3   // 300 ms before speech onset
        private const val INPUT_HANGOVER_MS = 800L   // 800 ms after speech ends
        private const val STALE_INPUT_AGE_MS = 1200L // never translate historical audio
        private const val GO_AWAY_MARGIN_S = 8.0
        private const val FEED_PRESSURE_S = 2.8f     // pause input briefly if dub queue grows too far
        private const val DRAIN_MAX_MS = 12_000L
        private const val MODEL_QUIET_MS = 2500L

        private val GO_AWAY_NUM_RE = Regex("([0-9]+(?:\\.[0-9]+)?)")
        private val EDGE_BLOCK_MARKERS = listOf(
            "does not have permission to get url",
            "client does not have permission",
            "<html",
            "<!doctype html"
        )

        private const val PROMPT_TEMPLATE =
            "You are a live simultaneous interpreter for a television broadcast. " +
                "Translate everything you hear into natural spoken Persian (Farsi). " +
                "Speak ONLY the Persian translation. " +
                "Never answer questions, never add commentary, never describe what you hear, " +
                "never mention that you are translating. " +
                "If a segment is music, silence or noise, stay silent. " +
                "Keep the translation short and keep pace with the speaker: if you fall " +
                "behind, condense rather than skip. Preserve names and numbers exactly."

        fun languageCode(language: String): String {
            LANGUAGE_CODES[language]?.let { return it }
            val text = language.trim()
            return if (text.length in 2..5) text.lowercase(Locale.US) else "fa"
        }

        fun isTranslateModel(model: String): Boolean =
            model.contains("live-translate", ignoreCase = true)

        fun goAwayDelayMs(timeLeftRaw: String?): Long {
            val num = GO_AWAY_NUM_RE.find(timeLeftRaw.orEmpty())?.groupValues?.get(1)?.toDoubleOrNull()
                ?: return 0L
            return ((num - GO_AWAY_MARGIN_S).coerceAtLeast(0.0) * 1000.0).toLong()
        }

        private fun isEdgeBlockResponse(code: Int?, bodySnippet: String?): Boolean {
            val lowered = bodySnippet.orEmpty().lowercase(Locale.US)
            if (EDGE_BLOCK_MARKERS.any { it in lowered }) return true
            return code == 403 && !lowered.contains("\"error\"") && lowered.isNotBlank()
        }

        fun buildSetupJson(model: String, language: String, resumptionHandle: String? = null): String {
            val cleanModel = model.trim().ifEmpty { TRANSLATE_MODEL }
            val langCode = languageCode(language)
            val root = if (isTranslateModel(cleanModel)) {
                buildJsonObject {
                    putJsonObject("setup") {
                        put("model", "models/$cleanModel")
                        putJsonObject("generationConfig") {
                            put("responseModalities", buildJsonArray { add(JsonPrimitive("AUDIO")) })
                            putJsonObject("translationConfig") {
                                put("targetLanguageCode", langCode)
                                put("echoTargetLanguage", false)
                            }
                        }
                        putJsonObject("sessionResumption") {
                            if (resumptionHandle.isNullOrBlank()) {
                                put("handle", JsonNull)
                            } else {
                                put("handle", resumptionHandle)
                            }
                        }
                    }
                }
            } else {
                val prompt = PROMPT_TEMPLATE.replace("Persian (Farsi)", language.ifBlank { "Persian" })
                buildJsonObject {
                    putJsonObject("setup") {
                        put("model", "models/$cleanModel")
                        putJsonObject("generationConfig") {
                            put("responseModalities", buildJsonArray { add(JsonPrimitive("AUDIO")) })
                        }
                        putJsonObject("systemInstruction") {
                            put("parts", buildJsonArray {
                                add(buildJsonObject { put("text", prompt) })
                            })
                        }
                    }
                }
            }
            return root.toString()
        }

        private val wsClient by lazy {
            HttpHelper.client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }

        /**
         * Preflight check matching diag.py + e2dub_audio_helper's edge-block diagnosis.
         */
        suspend fun testConnection(apiKey: String, model: String, language: String = "Persian"): GeminiTestResult {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return GeminiTestResult(false, "کلید Gemini API وارد نشده است.")
            }
            val cleanModel = model.trim().ifEmpty { TRANSLATE_MODEL }
            val result = CompletableDeferred<GeminiTestResult>()
            val started = SystemClock.elapsedRealtime()
            val req = Request.Builder().url("$ENDPOINT?key=$cleanKey").build()

            val socket = wsClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildSetupJson(cleanModel, language, null))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleCheckMsg(webSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleCheckMsg(webSocket, bytes.utf8())
                }

                private fun handleCheckMsg(webSocket: WebSocket, payload: String) {
                    val obj = runCatching { HttpHelper.parseJson(payload).asObjOrNull() }.getOrNull() ?: return
                    if (obj.containsKey("setupComplete")) {
                        val ms = SystemClock.elapsedRealtime() - started
                        result.complete(GeminiTestResult(true, "متصل شد ($cleanModel) در ${ms}ms"))
                        webSocket.close(1000, "preflight ok")
                    } else if (obj.containsKey("error")) {
                        val safeErr = LogRedactor.redact(obj["error"].toString()).take(200)
                        result.complete(GeminiTestResult(false, "خطای سرور: $safeErr"))
                        webSocket.close(1000, "error")
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val code = response?.code
                    val bodySnippet = runCatching { response?.body?.string()?.take(500) }.getOrNull()
                    if (isEdgeBlockResponse(code, bodySnippet)) {
                        result.complete(
                            GeminiTestResult(
                                ok = false,
                                message = "HTTP 403 (مسدودیت آی‌پی): درخواست قبل از رسیدن به Gemini توسط لبه گوگل رد شد. مشکل از کلید API نیست — سرور VPN/فیلترشکن را تغییر دهید.",
                                isEdgeBlock = true
                            )
                        )
                    } else {
                        val codeTxt = code?.let { "HTTP $it - " }.orEmpty()
                        val msg = LogRedactor.redact(t.message ?: t.javaClass.simpleName)
                        result.complete(GeminiTestResult(false, "عدم اتصال: $codeTxt$msg"))
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!result.isCompleted) {
                        val safeReason = LogRedactor.redact(reason).ifBlank { "کلید یا مدل نامعتبر است" }
                        result.complete(GeminiTestResult(false, "نشست بسته شد (کد $code): $safeReason"))
                    }
                }
            })

            val awaited = withTimeoutOrNull(15_000L) { result.await() }
            if (awaited == null) {
                socket.cancel()
                return GeminiTestResult(false, "پاسخ setupComplete ظرف ۱۵ ثانیه دریافت نشد (فیلترشکن یا اینترنت را بررسی کنید).")
            }
            return awaited
        }
    }

    private data class QueuedAudio(
        val pcm: ByteArray,
        val capturedAtMs: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private val ready = AtomicBoolean(false)

    private val queueLock = Any()
    private val pcmQueue = ArrayDeque<QueuedAudio>()
    private val preroll = ArrayDeque<QueuedAudio>()

    @Volatile
    private var lastSignalAtMs = 0L

    @Volatile
    private var lastReturnedSpeechAtMs = 0L

    @Volatile
    private var feedingPaused = false

    @Volatile
    private var feedingPausedAtMs = 0L

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var sessionHandle: String? = null

    @Volatile
    private var currentModelIndex = MODELS.indexOf(model).takeIf { it >= 0 } ?: 0

    @Volatile
    private var currentModelName: String = model.trim().ifEmpty { TRANSLATE_MODEL }

    @Volatile
    var silenceSkippedFrames: Long = 0L
        private set

    @Volatile
    var staleDroppedFrames: Long = 0L
        private set

    private var lifecycleJob: Job? = null
    private var senderJob: Job? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        if (apiKey.isBlank()) {
            onStateChange("کلید Gemini API تنظیم نشده")
            running.set(false)
            return
        }
        lifecycleJob = scope.launch { runSessionLoop() }
        senderJob = scope.launch { runSenderLoop() }
    }

    fun stop() {
        running.set(false)
        ready.set(false)
        activeSocket?.close(1000, "stopped")
        activeSocket = null
        synchronized(queueLock) {
            pcmQueue.clear()
            preroll.clear()
        }
        lifecycleJob?.cancel()
        senderJob?.cancel()
        scope.cancel()
        onStateChange("خاموش")
    }

    /**
     * Enqueues a 100 ms 16 kHz mono PCM frame with e2dub_audio_helper's silence gate
     * (300 ms preroll + 800 ms hangover) and bounded live-first drop policy.
     */
    fun enqueuePcm16k(chunk: ByteArray, capturedAtMs: Long = SystemClock.elapsedRealtime()) {
        if (!running.get() || chunk.isEmpty()) return

        // Never accumulate startup history while a fresh session is still negotiating
        if (!ready.get() && sessionHandle.isNullOrBlank()) {
            return
        }

        // Check backlog pressure drain (matches e2dub_audio_helper)
        val backlog = backlogSecondsProvider()
        if (!feedingPaused) {
            if (backlog > FEED_PRESSURE_S) {
                feedingPaused = true
                feedingPausedAtMs = capturedAtMs
            }
        } else {
            val quietForMs = capturedAtMs - lastReturnedSpeechAtMs
            if (backlog < 0.8f || quietForMs >= MODEL_QUIET_MS || capturedAtMs - feedingPausedAtMs >= DRAIN_MAX_MS) {
                feedingPaused = false
            } else {
                return
            }
        }

        val item = QueuedAudio(chunk, capturedAtMs)
        synchronized(queueLock) {
            if (silenceGateEnabled) {
                val speaking = PcmMath.hasMeaningfulSignal(chunk)
                if (speaking) {
                    lastSignalAtMs = capturedAtMs
                    while (preroll.isNotEmpty()) {
                        pushQueueLocked(preroll.removeFirst())
                    }
                    pushQueueLocked(item)
                } else if (capturedAtMs - lastSignalAtMs <= INPUT_HANGOVER_MS) {
                    pushQueueLocked(item)
                } else {
                    preroll.addLast(item)
                    while (preroll.size > INPUT_PREROLL_FRAMES) {
                        preroll.removeFirst()
                    }
                    silenceSkippedFrames++
                }
            } else {
                pushQueueLocked(item)
            }
        }
    }

    private fun pushQueueLocked(item: QueuedAudio) {
        pcmQueue.addLast(item)
        while (pcmQueue.size > MAX_QUEUE_FRAMES) {
            pcmQueue.removeFirst()
            staleDroppedFrames++
        }
    }

    private fun trimQueueForStart(isResume: Boolean) {
        synchronized(queueLock) {
            if (!isResume) {
                pcmQueue.clear()
                preroll.clear()
            } else {
                while (pcmQueue.size > RESUME_KEEP_FRAMES) {
                    pcmQueue.removeFirst()
                }
            }
        }
    }

    private suspend fun runSessionLoop() {
        var backoffMs = 800L
        var useResume = false
        while (running.get() && scope.isActive) {
            val closedSignal = CompletableDeferred<String>()
            var setupCompletedInSession = false
            var rotateJob: Job? = null

            onStateChange("در حال اتصال ($currentModelName)...")
            val req = Request.Builder().url("$ENDPOINT?key=${apiKey.trim()}").build()
            val handleToUse = if (useResume) sessionHandle else null
            val isResumingNow = !handleToUse.isNullOrBlank()

            val socket = wsClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildSetupJson(currentModelName, language, handleToUse))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleIncoming(webSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleIncoming(webSocket, bytes.utf8())
                }

                private fun handleIncoming(webSocket: WebSocket, payload: String) {
                    val obj = runCatching { HttpHelper.parseJson(payload).asObjOrNull() }.getOrNull() ?: return

                    if (obj.containsKey("setupComplete")) {
                        setupCompletedInSession = true
                        trimQueueForStart(isResumingNow)
                        ready.set(true)
                        backoffMs = 800L
                        onStateChange("فعال ($currentModelName)")
                        return
                    }

                    obj["sessionResumptionUpdate"].asObjOrNull()?.let { upd ->
                        val newHandle = upd.str("newHandle")
                        if (newHandle.isNotEmpty()) {
                            sessionHandle = newHandle
                        }
                    }

                    if (obj.containsKey("goAway") && rotateJob == null) {
                        val timeLeft = obj["goAway"].asObjOrNull()?.str("timeLeft")
                        val waitMs = goAwayDelayMs(timeLeft)
                        // Continue serving the active session until safe margin before server shutdown
                        rotateJob = scope.launch {
                            if (waitMs > 0L) delay(waitMs)
                            useResume = !sessionHandle.isNullOrBlank()
                            ready.set(false)
                            closedSignal.complete("goAway")
                            webSocket.close(1000, "scheduled rotation")
                        }
                        return
                    }

                    if (obj.containsKey("error")) {
                        val errTxt = LogRedactor.redact(obj["error"].toString()).take(180)
                        ready.set(false)
                        closedSignal.complete("error: $errTxt")
                        webSocket.close(1000, "server error")
                        return
                    }

                    val parts = obj["serverContent"].asObjOrNull()
                        ?.get("modelTurn").asObjOrNull()
                        ?.get("parts").asArrOrNull()
                        ?: return

                    for (partEl in parts) {
                        val inline = partEl.asObjOrNull()?.get("inlineData").asObjOrNull() ?: continue
                        val b64 = inline.str("data")
                        if (b64.isEmpty()) continue
                        val pcm = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                        if (pcm != null && pcm.isNotEmpty()) {
                            if (PcmMath.speechPeak(pcm) >= PcmMath.INPUT_SIGNAL_PEAK_THRESHOLD * 4) {
                                lastReturnedSpeechAtMs = SystemClock.elapsedRealtime()
                            }
                            onAudio24k(pcm)
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    ready.set(false)
                    val code = response?.code
                    val bodySnippet = runCatching { response?.body?.string()?.take(400) }.getOrNull()
                    if (isEdgeBlockResponse(code, bodySnippet)) {
                        closedSignal.complete("edge_block")
                    } else {
                        val codeTxt = code?.let { "HTTP $it " }.orEmpty()
                        val safe = LogRedactor.redact(t.message ?: t.javaClass.simpleName)
                        closedSignal.complete("failure: $codeTxt$safe")
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    ready.set(false)
                    closedSignal.complete("closed($code): ${LogRedactor.redact(reason)}")
                }
            })

            activeSocket = socket
            val reason = closedSignal.await()
            rotateJob?.cancel()
            ready.set(false)
            if (activeSocket === socket) activeSocket = null

            if (!running.get()) break

            if (reason == "goAway") {
                delay(250L)
                continue
            }

            if (reason == "edge_block") {
                onStateChange("خطای ۴۰۳ (آی‌پی VPN مسدود است — سرور VPN را عوض کنید)")
                delay(6000L)
                continue
            }

            // Automatic model fallback if the preferred preview model is unavailable for this key
            if (!setupCompletedInSession && (reason.contains("1008") || reason.contains("not found", true) || reason.contains("404"))) {
                sessionHandle = null
                useResume = false
                if (currentModelIndex + 1 < MODELS.size) {
                    currentModelIndex++
                    currentModelName = MODELS[currentModelIndex]
                    onStateChange("تغییر خودکار به $currentModelName...")
                    delay(400L)
                    continue
                }
            }

            if (useResume && !setupCompletedInSession) {
                sessionHandle = null
                useResume = false
            }

            val fastReconnect = setupCompletedInSession && !reason.contains("1008") && !reason.contains("1011")
            if (fastReconnect) {
                useResume = !sessionHandle.isNullOrBlank()
                onStateChange("بازاتصال سریع...")
                delay(250L)
                backoffMs = 800L
            } else {
                useResume = false
                onStateChange("اتصال مجدد... (${reason.take(44)})")
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(8000L)
            }
        }
    }

    private suspend fun runSenderLoop() {
        while (running.get() && scope.isActive) {
            val ws = activeSocket
            if (!ready.get() || ws == null) {
                delay(80L)
                continue
            }
            val item = synchronized(queueLock) {
                if (pcmQueue.isNotEmpty()) pcmQueue.removeFirst() else null
            }
            if (item == null) {
                delay(25L)
                continue
            }

            // Drop stale historical speech so Gemini always translates live dialogue
            val ageMs = SystemClock.elapsedRealtime() - item.capturedAtMs
            if (ageMs > STALE_INPUT_AGE_MS) {
                staleDroppedFrames++
                continue
            }

            val b64 = Base64.encodeToString(item.pcm, Base64.NO_WRAP)
            val payload = """{"realtimeInput":{"audio":{"data":"$b64","mimeType":"audio/pcm;rate=$IN_RATE"}}}"""
            val sent = runCatching { ws.send(payload) }.getOrDefault(false)
            if (!sent) {
                ready.set(false)
                ws.close(1000, "send failed")
                delay(200L)
            } else {
                delay(85L)
            }
        }
    }
}
