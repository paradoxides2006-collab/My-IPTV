package com.piip.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.piip.android.core.data.AppStorage
import com.piip.android.core.model.AppSettings
import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.MediaKind
import com.piip.android.core.model.Programme
import com.piip.android.core.model.ResumeState
import com.piip.android.core.model.ServerProfile
import com.piip.android.core.model.ServerType
import com.piip.android.core.model.SubtitleCandidate
import com.piip.android.core.net.LogRedactor
import com.piip.android.core.providers.EpgIndex
import com.piip.android.core.providers.EpgParser
import com.piip.android.core.providers.IptvOrgClient
import com.piip.android.core.providers.IptvOrgEntry
import com.piip.android.core.providers.M3uClient
import com.piip.android.core.providers.StalkerClient
import com.piip.android.core.providers.SubtitleFinder
import com.piip.android.core.providers.XtreamClient
import com.piip.android.core.translate.GeminiLiveTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

enum class AppRoute {
    HOME, BROWSER, IPTVORG, SETTINGS, PLAYER
}

enum class BrowseTab(val titleFa: String) {
    LIVE("پخش زنده"),
    MOVIES("فیلم‌ها"),
    SERIES("سریال‌ها"),
    FAVORITES("علاقه‌مندی‌ها")
}

data class AppUiState(
    val route: AppRoute = AppRoute.HOME,
    val browserReturnRoute: AppRoute = AppRoute.HOME,
    val servers: List<ServerProfile> = emptyList(),
    val activeServer: ServerProfile? = null,
    val serverExpiry: String = "",
    val activeTab: BrowseTab = BrowseTab.LIVE,
    val liveItems: List<MediaItem> = emptyList(),
    val movieItems: List<MediaItem> = emptyList(),
    val seriesItems: List<MediaItem> = emptyList(),
    val m3uSeriesEpisodes: Map<String, List<MediaItem>> = emptyMap(),
    val selectedSeries: MediaItem? = null,
    val seriesSeasons: Map<Int, List<MediaItem>> = emptyMap(),
    val selectedGroup: String = "همه",
    val searchQuery: String = "",
    val favorites: Set<String> = emptySet(),
    val resumeMap: Map<String, ResumeState> = emptyMap(),
    val settings: AppSettings = AppSettings(),
    val isLoading: Boolean = false,
    val loadingMessage: String = "",
    val errorMessage: String? = null,
    val probeResult: String? = null,
    val geminiTestStatus: String? = null,
    val isTestingGemini: Boolean = false,
    val iptvOrgKind: String = "countries",
    val iptvOrgEntries: List<IptvOrgEntry> = emptyList(),
    val playingItem: MediaItem? = null,
    val playingList: List<MediaItem> = emptyList(),
    val playingHeaders: Map<String, String> = emptyMap(),
    val playingEpg: List<Programme> = emptyList(),
    val sideloadedSubFile: File? = null,
    val subtitleCandidates: List<SubtitleCandidate> = emptyList(),
    val subtitleStatus: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = AppStorage(application)
    private val iptvOrgClient = IptvOrgClient(application)
    private val epgIndex = EpgIndex()

    private var activeXtream: XtreamClient? = null
    private var activeStalker: StalkerClient? = null

    private val _state = MutableStateFlow(
        AppUiState(
            servers = storage.loadServers(),
            favorites = storage.loadFavorites(),
            resumeMap = storage.loadResumeMap(),
            settings = storage.loadSettings()
        )
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun clearProbe() {
        _state.update { it.copy(probeResult = null) }
    }

    fun navigate(route: AppRoute) {
        _state.update { it.copy(route = route, errorMessage = null, geminiTestStatus = null) }
    }

    fun navigateBackFromBrowser() {
        val current = _state.value
        when {
            current.selectedSeries != null -> closeSeries()
            current.searchQuery.isNotBlank() -> setSearchQuery("")
            current.selectedGroup != "همه" -> setSelectedGroup("همه")
            else -> navigate(current.browserReturnRoute)
        }
    }

    fun saveServer(profile: ServerProfile) {
        val current = _state.value.servers.toMutableList()
        val idx = current.indexOfFirst { it.id == profile.id }
        if (idx >= 0) current[idx] = profile else current.add(profile)
        storage.saveServers(current)
        _state.update { it.copy(servers = current) }
    }

    fun deleteServer(id: String) {
        val updated = _state.value.servers.filterNot { it.id == id }
        storage.saveServers(updated)
        _state.update { it.copy(servers = updated) }
    }

    fun updateSettings(settings: AppSettings) {
        storage.saveSettings(settings)
        _state.update { it.copy(settings = settings) }
    }

    fun updateLiveVolumes(channelVol: Float, translationVol: Float) {
        val updated = _state.value.settings.copy(
            channelVolume = channelVol.coerceIn(0f, 1f),
            translationVolume = translationVol.coerceIn(0f, 1f)
        )
        storage.saveSettings(updated)
        _state.update { it.copy(settings = updated) }
    }

    fun testGeminiConnection(apiKey: String, model: String, language: String) {
        viewModelScope.launch {
            _state.update { it.copy(isTestingGemini = true, geminiTestStatus = "در حال تست اتصال به Gemini Live...") }
            val res = GeminiLiveTranslator.testConnection(apiKey, model, language)
            val prefix = if (res.ok) "موفق: " else "خطا: "
            _state.update { it.copy(isTestingGemini = false, geminiTestStatus = "$prefix${LogRedactor.redact(res.message)}") }
        }
    }

    fun toggleFavorite(item: MediaItem) {
        val key = item.uniqueKey()
        val updated = _state.value.favorites.toMutableSet()
        if (!updated.add(key)) updated.remove(key)
        storage.saveFavorites(updated)
        _state.update { it.copy(favorites = updated) }
    }

    fun saveResumePosition(item: MediaItem, positionMs: Long, durationMs: Long) {
        val key = item.resumeKey()
        if (key.isEmpty() || durationMs <= 0L) return
        val updated = _state.value.resumeMap.toMutableMap()
        if (positionMs > durationMs * 95 / 100) {
            updated.remove(key)
        } else if (positionMs > 5000L) {
            updated[key] = ResumeState(positionMs, durationMs)
        }
        storage.saveResumeMap(updated)
        _state.update { it.copy(resumeMap = updated) }
    }

    fun probeServer(profile: ServerProfile) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, loadingMessage = "در حال تست اتصال...", probeResult = null) }
            val ua = profile.userAgent.ifBlank { _state.value.settings.defaultUserAgent }
            val result = try {
                when (profile.type) {
                    ServerType.XTREAM -> {
                        val client = XtreamClient(profile.url, profile.username, profile.password, ua)
                        val st = client.login()
                        val exp = st.expiry.ifBlank { "نامحدود" }
                        "موفق — وضعیت: ${st.status.ifBlank { "Active" }} | انقضا: $exp | اتصال: ${st.activeConnections}/${st.maxConnections}"
                    }
                    ServerType.STALKER -> {
                        val client = StalkerClient(profile.url, profile.mac, ua, profile.timezone)
                        client.connect()
                        val exp = client.expiry().ifBlank { "نامشخص" }
                        "موفق — پورتال Stalker متصل شد | انقضا: $exp"
                    }
                    ServerType.M3U -> {
                        M3uClient.probe(profile.url, ua)
                    }
                }
            } catch (t: Throwable) {
                "خطا: ${LogRedactor.redact(t.message ?: t.javaClass.simpleName)}"
            }
            _state.update { it.copy(isLoading = false, loadingMessage = "", probeResult = "${profile.name}: $result") }
        }
    }

    fun openServer(profile: ServerProfile, returnRoute: AppRoute = AppRoute.HOME) {
        viewModelScope.launch {
            activeXtream = null
            activeStalker = null
            _state.update {
                it.copy(
                    isLoading = true,
                    loadingMessage = "در حال اتصال به ${profile.name}...",
                    errorMessage = null,
                    browserReturnRoute = returnRoute,
                    activeServer = profile,
                    serverExpiry = "",
                    liveItems = emptyList(),
                    movieItems = emptyList(),
                    seriesItems = emptyList(),
                    m3uSeriesEpisodes = emptyMap(),
                    selectedSeries = null,
                    seriesSeasons = emptyMap(),
                    selectedGroup = "همه",
                    searchQuery = "",
                    activeTab = BrowseTab.LIVE
                )
            }
            val ua = profile.userAgent.ifBlank { _state.value.settings.defaultUserAgent }
            try {
                when (profile.type) {
                    ServerType.XTREAM -> {
                        val client = XtreamClient(profile.url, profile.username, profile.password, ua)
                        val st = client.login()
                        activeXtream = client
                        _state.update { it.copy(loadingMessage = "در حال دریافت کانال‌های زنده...", serverExpiry = st.expiry) }
                        val live = client.allLive()
                        _state.update {
                            it.copy(
                                isLoading = false,
                                loadingMessage = "",
                                liveItems = live,
                                route = AppRoute.BROWSER
                            )
                        }
                    }
                    ServerType.STALKER -> {
                        val client = StalkerClient(profile.url, profile.mac, ua, profile.timezone)
                        client.connect()
                        activeStalker = client
                        val exp = client.expiry()
                        _state.update { it.copy(loadingMessage = "در حال دریافت کانال‌های پورتال...", serverExpiry = exp) }
                        val live = client.channels()
                        _state.update {
                            it.copy(
                                isLoading = false,
                                loadingMessage = "",
                                liveItems = live,
                                route = AppRoute.BROWSER
                            )
                        }
                    }
                    ServerType.M3U -> {
                        val xtreamCreds = M3uClient.xtreamCredentials(profile.url)
                        val parsed = M3uClient.fetch(profile.url, ua)
                        val live = parsed.items.filter { it.kind == MediaKind.LIVE }
                        val movies = parsed.items.filter { it.kind == MediaKind.MOVIE }
                        val epMap = M3uClient.seriesFromEpisodes(parsed.items)
                        val series = epMap.map { (title, eps) ->
                            MediaItem(
                                name = title,
                                logo = eps.firstOrNull()?.logo.orEmpty(),
                                group = eps.firstOrNull()?.group ?: "Series",
                                kind = MediaKind.SERIES,
                                itemId = title,
                                seriesId = title
                            )
                        }
                        if (xtreamCreds != null) {
                            activeXtream = XtreamClient(xtreamCreds.host, xtreamCreds.user, xtreamCreds.pass, ua)
                        }
                        val epgSource = profile.xmltvUrl.ifBlank { parsed.xmltvUrl }
                        if (epgSource.isNotBlank()) {
                            loadXmltvInBackground(epgSource, live.mapNotNull { it.tvgId.takeIf(String::isNotBlank) }.toSet(), ua)
                        }
                        _state.update {
                            it.copy(
                                isLoading = false,
                                loadingMessage = "",
                                liveItems = live,
                                movieItems = movies,
                                seriesItems = series,
                                m3uSeriesEpisodes = epMap,
                                route = AppRoute.BROWSER
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        loadingMessage = "",
                        errorMessage = LogRedactor.redact(t.message ?: "خطا در اتصال به سرور")
                    )
                }
            }
        }
    }

    private fun loadXmltvInBackground(url: String, wanted: Set<String>, ua: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val map = EpgParser.fetchXmltv(url, wanted.ifEmpty { null }, ua)
                epgIndex.putAll(map)
            }
        }
    }

    fun selectTab(tab: BrowseTab) {
        _state.update { it.copy(activeTab = tab, selectedGroup = "همه", selectedSeries = null, seriesSeasons = emptyMap()) }
        val server = _state.value.activeServer ?: return
        if (tab == BrowseTab.MOVIES && _state.value.movieItems.isEmpty() && server.type != ServerType.M3U) {
            loadMoviesLazy()
        } else if (tab == BrowseTab.SERIES && _state.value.seriesItems.isEmpty() && server.type != ServerType.M3U) {
            loadSeriesLazy()
        }
    }

    private fun loadMoviesLazy() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, loadingMessage = "در حال دریافت فهرست فیلم‌ها...") }
            try {
                val items = activeXtream?.allMovies()
                    ?: activeStalker?.allVod()
                    ?: emptyList()
                _state.update { it.copy(isLoading = false, loadingMessage = "", movieItems = items) }
            } catch (t: Throwable) {
                _state.update { it.copy(isLoading = false, loadingMessage = "", errorMessage = LogRedactor.redact(t.message)) }
            }
        }
    }

    private fun loadSeriesLazy() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, loadingMessage = "در حال دریافت فهرست سریال‌ها...") }
            try {
                val items = activeXtream?.allSeries()
                    ?: activeStalker?.allSeries()
                    ?: emptyList()
                _state.update { it.copy(isLoading = false, loadingMessage = "", seriesItems = items) }
            } catch (t: Throwable) {
                _state.update { it.copy(isLoading = false, loadingMessage = "", errorMessage = LogRedactor.redact(t.message)) }
            }
        }
    }

    fun setSelectedGroup(group: String) {
        _state.update { it.copy(selectedGroup = group) }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun openSeries(series: MediaItem) {
        viewModelScope.launch {
            _state.update { it.copy(selectedSeries = series, seriesSeasons = emptyMap(), isLoading = true, loadingMessage = "در حال دریافت قسمت‌ها...") }
            try {
                val seasons: Map<Int, List<MediaItem>> = when {
                    _state.value.m3uSeriesEpisodes.containsKey(series.name) -> {
                        _state.value.m3uSeriesEpisodes[series.name].orEmpty()
                            .groupBy { it.season.coerceAtLeast(1) }
                            .toSortedMap()
                    }
                    activeXtream != null -> activeXtream!!.seriesEpisodes(series.seriesId.ifEmpty { series.itemId })
                    activeStalker != null -> activeStalker!!.seriesEpisodes(series.seriesId.ifEmpty { series.itemId })
                    else -> emptyMap()
                }
                _state.update { it.copy(isLoading = false, loadingMessage = "", seriesSeasons = seasons) }
            } catch (t: Throwable) {
                _state.update { it.copy(isLoading = false, loadingMessage = "", errorMessage = LogRedactor.redact(t.message)) }
            }
        }
    }

    fun closeSeries() {
        _state.update { it.copy(selectedSeries = null, seriesSeasons = emptyMap()) }
    }

    fun openIptvOrg(kind: String = "countries") {
        viewModelScope.launch {
            _state.update { it.copy(route = AppRoute.IPTVORG, iptvOrgKind = kind, isLoading = true, loadingMessage = "در حال بارگذاری فهرست عمومی IPTV-org...") }
            try {
                val entries = iptvOrgClient.catalogue(kind)
                _state.update { it.copy(isLoading = false, loadingMessage = "", iptvOrgEntries = entries) }
            } catch (t: Throwable) {
                _state.update { it.copy(isLoading = false, loadingMessage = "", errorMessage = LogRedactor.redact(t.message)) }
            }
        }
    }

    fun openIptvOrgPlaylist(entry: IptvOrgEntry) {
        val tempProfile = ServerProfile(
            id = "iptvorg_${entry.kind}_${entry.code}",
            name = "IPTV-org: ${entry.name}",
            type = ServerType.M3U,
            url = entry.playlistUrl()
        )
        openServer(tempProfile, returnRoute = AppRoute.IPTVORG)
    }

    fun playItem(item: MediaItem, listContext: List<MediaItem>) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = true,
                    loadingMessage = "در حال آماده‌سازی پخش ${item.name}...",
                    errorMessage = null,
                    sideloadedSubFile = null,
                    subtitleCandidates = emptyList(),
                    subtitleStatus = ""
                )
            }
            try {
                val resolvedItem = if (activeStalker != null && (item.url.isBlank() || item.cmd.isNotBlank())) {
                    activeStalker!!.resolve(item)
                } else {
                    item
                }
                if (resolvedItem.url.isBlank()) {
                    throw Exception("آدرس استریم برای این آیتم خالی است.")
                }

                val headers = buildHeadersFor(resolvedItem)
                _state.update {
                    it.copy(
                        isLoading = false,
                        loadingMessage = "",
                        playingItem = resolvedItem,
                        playingList = listContext,
                        playingHeaders = headers,
                        playingEpg = emptyList(),
                        route = AppRoute.PLAYER
                    )
                }
                loadEpgForPlaying(resolvedItem)
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        loadingMessage = "",
                        errorMessage = "خطای شروع پخش: ${LogRedactor.redact(t.message)}"
                    )
                }
            }
        }
    }

    private fun buildHeadersFor(item: MediaItem): Map<String, String> {
        activeStalker?.let { return it.requestHeaders() }
        val ua = _state.value.activeServer?.userAgent?.ifBlank { null }
            ?: _state.value.settings.defaultUserAgent
        val map = LinkedHashMap<String, String>()
        map["User-Agent"] = ua
        if (item.portalUrl.isNotBlank()) map["Referer"] = item.portalUrl
        if (item.authToken.isNotBlank()) map["Authorization"] = "Bearer ${item.authToken}"
        return map
    }

    private fun loadEpgForPlaying(item: MediaItem) {
        if (!item.isLive) return
        viewModelScope.launch {
            val progs = runCatching {
                when {
                    activeXtream != null && item.itemId.isNotBlank() -> activeXtream!!.shortEpg(item.itemId)
                    activeStalker != null && item.itemId.isNotBlank() -> activeStalker!!.shortEpg(item.itemId)
                    item.tvgId.isNotBlank() -> epgIndex.get(item.tvgId)
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            if (_state.value.playingItem?.uniqueKey() == item.uniqueKey()) {
                _state.update { it.copy(playingEpg = progs) }
            }
        }
    }

    fun zapChannel(delta: Int) {
        val current = _state.value.playingItem ?: return
        val list = _state.value.playingList
        if (list.size <= 1) return
        val idx = list.indexOfFirst { it.uniqueKey() == current.uniqueKey() }
        if (idx < 0) return
        val nextIdx = (idx + delta + list.size) % list.size
        playItem(list[nextIdx], list)
    }

    fun closePlayer() {
        _state.update {
            it.copy(
                route = if (it.activeServer != null) AppRoute.BROWSER else AppRoute.HOME,
                playingItem = null,
                sideloadedSubFile = null
            )
        }
    }

    fun searchSubtitlesForPlaying() {
        val item = _state.value.playingItem ?: return
        val s = _state.value.settings
        val finder = SubtitleFinder(s.openSubtitlesApiKey, s.subDlApiKey, s.subtitleLanguage)
        if (!finder.configured) {
            _state.update { it.copy(subtitleStatus = "ابتدا در تنظیمات کلید OpenSubtitles یا SubDL را وارد کنید.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(subtitleStatus = "در حال جست‌وجوی زیرنویس...", subtitleCandidates = emptyList()) }
            val (results, errors) = finder.search(item.name)
            val status = when {
                results.isNotEmpty() -> "${results.size} زیرنویس پیدا شد."
                errors.isNotEmpty() -> LogRedactor.redact(errors.joinToString(" | "))
                else -> "زیرنویسی پیدا نشد."
            }
            _state.update { it.copy(subtitleCandidates = results, subtitleStatus = status) }
        }
    }

    fun downloadAndApplySubtitle(candidate: SubtitleCandidate) {
        val s = _state.value.settings
        val finder = SubtitleFinder(s.openSubtitlesApiKey, s.subDlApiKey, s.subtitleLanguage)
        viewModelScope.launch {
            _state.update { it.copy(subtitleStatus = "در حال دانلود زیرنویس...") }
            try {
                val raw = finder.download(candidate)
                val srtBytes = extractSrtIfZip(raw)
                val outFile = withContext(Dispatchers.IO) {
                    val f = File(getApplication<Application>().cacheDir, "active_sub_${System.currentTimeMillis()}.srt")
                    f.writeBytes(srtBytes)
                    f
                }
                _state.update { it.copy(sideloadedSubFile = outFile, subtitleStatus = "زیرنویس اعمال شد: ${candidate.name}") }
            } catch (t: Throwable) {
                _state.update { it.copy(subtitleStatus = "خطا در دانلود زیرنویس: ${LogRedactor.redact(t.message)}") }
            }
        }
    }

    private fun extractSrtIfZip(raw: ByteArray): ByteArray {
        val isZip = raw.size >= 4 && raw[0] == 0x50.toByte() && raw[1] == 0x4B.toByte()
        if (!isZip) return raw
        ZipInputStream(ByteArrayInputStream(raw)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && (entry.name.endsWith(".srt", true) || entry.name.endsWith(".vtt", true))) {
                    return zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        return raw
    }
}
