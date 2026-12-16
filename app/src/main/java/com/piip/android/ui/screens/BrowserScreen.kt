package com.piip.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.MediaKind
import com.piip.android.core.model.ServerType
import com.piip.android.core.model.humanDuration
import com.piip.android.core.providers.IptvOrgEntry
import com.piip.android.ui.AppUiState
import com.piip.android.ui.BrowseTab
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipAssets
import com.piip.android.ui.theme.PiipBackButton
import com.piip.android.ui.theme.PiipBackdrop
import com.piip.android.ui.theme.PiipBg
import com.piip.android.ui.theme.PiipBorder
import com.piip.android.ui.theme.PiipGold
import com.piip.android.ui.theme.PiipIcon
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipSelectableIcon
import com.piip.android.ui.theme.PiipSurface
import com.piip.android.ui.theme.PiipSurfaceAlt
import com.piip.android.ui.theme.PiipText
import com.piip.android.ui.theme.piipFilterChipColors
import com.piip.android.ui.theme.piipTextFieldColors
import com.piip.android.ui.theme.tvFocusBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    state: AppUiState,
    isTv: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSelectTab: (BrowseTab) -> Unit,
    onSelectGroup: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleFavorite: (MediaItem) -> Unit,
    onPlayItem: (MediaItem, List<MediaItem>) -> Unit,
    onOpenSeries: (MediaItem) -> Unit
) {
    // Handle Android hardware / TV remote Back button gracefully instead of exiting the app
    BackHandler { onBack() }

    val sourceItems = remember(state.activeTab, state.liveItems, state.movieItems, state.seriesItems, state.favorites) {
        when (state.activeTab) {
            BrowseTab.LIVE -> state.liveItems
            BrowseTab.MOVIES -> state.movieItems
            BrowseTab.SERIES -> state.seriesItems
            BrowseTab.FAVORITES -> (state.liveItems + state.movieItems + state.seriesItems)
                .filter { it.uniqueKey() in state.favorites }
        }
    }

    val groups = remember(sourceItems) {
        listOf("همه") + sourceItems.map { it.group.ifBlank { "Ungrouped" } }.distinct()
    }

    val filtered = remember(sourceItems, state.selectedGroup, state.searchQuery) {
        val q = state.searchQuery.trim()
        sourceItems.filter { item ->
            val groupMatch = state.selectedGroup == "همه" || item.group.ifBlank { "Ungrouped" } == state.selectedGroup
            val queryMatch = q.isEmpty() || item.name.contains(q, ignoreCase = true) || item.group.contains(q, ignoreCase = true)
            groupMatch && queryMatch
        }
    }

    val bgFile = when (state.activeServer?.type) {
        ServerType.XTREAM -> "bg_xtream.png"
        ServerType.STALKER -> "bg_stalker.png"
        ServerType.M3U -> "bg_m3u.png"
        null -> "bg_list.png"
    }

    val tabAssets: (BrowseTab) -> Triple<String, String, androidx.compose.ui.graphics.vector.ImageVector> = { tab ->
        when (tab) {
            BrowseTab.LIVE -> Triple("live.png", "live_s.png", Icons.Default.LiveTv)
            BrowseTab.MOVIES -> Triple("movies.png", "movies_s.png", Icons.Default.Movie)
            BrowseTab.SERIES -> Triple("series.png", "series_s.png", Icons.Default.Tv)
            BrowseTab.FAVORITES -> Triple("bouquets.png", "bouquets_s.png", Icons.Default.Star)
        }
    }

    val backLabel = when {
        state.selectedSeries != null -> "سریال‌ها"
        state.selectedGroup != "همه" -> "همه"
        else -> "بازگشت"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PiipBackdrop(
            fileName = bgFile,
            fallbackFileName = "bg_list.png",
            topScrimAlpha = 0.76f,
            bottomScrimAlpha = 0.94f
        )

        Scaffold(
            containerColor = Color.Transparent,
            contentColor = PiipText,
            topBar = {
                TopAppBar(
                    title = {
                        Column(modifier = Modifier.padding(horizontal = 6.dp)) {
                            Text(
                                state.selectedSeries?.name ?: state.activeServer?.name ?: "مرورگر IPTV",
                                color = PiipText,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildString {
                                append(state.activeTab.titleFa)
                                append(" (${filtered.size})")
                                if (state.serverExpiry.isNotBlank()) append(" • انقضا: ${state.serverExpiry}")
                            }
                            Text(sub, style = MaterialTheme.typography.labelSmall, color = PiipMuted)
                        }
                    },
                    navigationIcon = {
                        PiipBackButton(
                            onClick = onBack,
                            label = backLabel,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    },
                    actions = {
                        IconButton(onClick = onHome, modifier = Modifier.tvFocusBorder()) {
                            Icon(Icons.Default.Home, contentDescription = "صفحه اصلی", tint = PiipText)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PiipSurface.copy(alpha = 0.94f),
                        titleContentColor = PiipText,
                        navigationIconContentColor = PiipText,
                        actionIconContentColor = PiipText
                    )
                )
            },
            bottomBar = {
                if (!isTv && state.selectedSeries == null) {
                    NavigationBar(
                        containerColor = PiipSurface.copy(alpha = 0.96f),
                        contentColor = PiipText
                    ) {
                        BrowseTab.entries.forEach { tab ->
                            val (norm, sel, vec) = tabAssets(tab)
                            NavigationBarItem(
                                selected = state.activeTab == tab,
                                onClick = { onSelectTab(tab) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = PiipAccent,
                                    selectedTextColor = PiipAccent,
                                    indicatorColor = Color(0xFF0C4A6E),
                                    unselectedIconColor = PiipMuted,
                                    unselectedTextColor = PiipMuted
                                ),
                                icon = {
                                    PiipSelectableIcon(
                                        normalFile = norm,
                                        selectedFile = sel,
                                        selected = state.activeTab == tab,
                                        fallbackVector = vec,
                                        contentDescription = tab.titleFa,
                                        size = 26.dp,
                                        fallbackTint = if (state.activeTab == tab) PiipAccent else PiipMuted
                                    )
                                },
                                label = { Text(tab.titleFa, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                if (isTv && state.selectedSeries == null) {
                    NavigationRail(
                        containerColor = PiipSurface.copy(alpha = 0.94f),
                        contentColor = PiipText,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        BrowseTab.entries.forEach { tab ->
                            val (norm, sel, vec) = tabAssets(tab)
                            NavigationRailItem(
                                selected = state.activeTab == tab,
                                onClick = { onSelectTab(tab) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = PiipAccent,
                                    selectedTextColor = PiipAccent,
                                    indicatorColor = Color(0xFF0C4A6E),
                                    unselectedIconColor = PiipMuted,
                                    unselectedTextColor = PiipMuted
                                ),
                                icon = {
                                    PiipSelectableIcon(
                                        normalFile = norm,
                                        selectedFile = sel,
                                        selected = state.activeTab == tab,
                                        fallbackVector = vec,
                                        contentDescription = tab.titleFa,
                                        size = 28.dp,
                                        fallbackTint = if (state.activeTab == tab) PiipAccent else PiipMuted
                                    )
                                },
                                label = { Text(tab.titleFa) },
                                modifier = Modifier.tvFocusBorder()
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (state.selectedSeries != null) {
                        SeriesDetailView(
                            series = state.selectedSeries,
                            seasons = state.seriesSeasons,
                            resumeMap = state.resumeMap,
                            onPlayEpisode = { ep, allEps -> onPlayItem(ep, allEps) }
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = onSearchChange,
                                placeholder = { Text("جست‌وجو در کانال‌ها، فیلم‌ها و سریال‌ها...", color = PiipMuted) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = PiipAccent) },
                                singleLine = true,
                                colors = piipTextFieldColors(),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                            )

                            if (groups.size > 1) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(groups) { g ->
                                        FilterChip(
                                            selected = state.selectedGroup == g,
                                            onClick = { onSelectGroup(g) },
                                            colors = piipFilterChipColors(),
                                            label = { Text(g, color = PiipText, maxLines = 1) },
                                            modifier = Modifier.tvFocusBorder()
                                        )
                                    }
                                }
                            }

                            LazyColumn(
                                contentPadding = PaddingValues(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(filtered, key = { it.uniqueKey() }) { item ->
                                    val isFav = item.uniqueKey() in state.favorites
                                    val resume = state.resumeMap[item.resumeKey()]
                                    MediaRowCard(
                                        item = item,
                                        isFavorite = isFav,
                                        resumeProgress = resume?.progress ?: 0f,
                                        onClick = {
                                            if (item.kind == MediaKind.SERIES) onOpenSeries(item)
                                            else onPlayItem(item, filtered)
                                        },
                                        onToggleFavorite = { onToggleFavorite(item) }
                                    )
                                }
                            }
                        }
                    }

                    if (state.isLoading) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(PiipBg.copy(alpha = 0.82f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = PiipAccent)
                                Spacer(Modifier.height(10.dp))
                                Text(state.loadingMessage.ifBlank { "در حال بارگذاری..." }, color = PiipText)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaRowCard(
    item: MediaItem,
    isFavorite: Boolean,
    resumeProgress: Float,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val context = LocalContext.current
    val hasNoCover = remember { PiipAssets.has(context, "nocover.jpg") }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = PiipSurface.copy(alpha = 0.92f),
            contentColor = PiipText
        ),
        border = BorderStroke(1.dp, PiipBorder.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusBorder(RoundedCornerShape(12.dp))
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PiipSurfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    val imgModel = when {
                        item.logo.isNotBlank() -> item.logo
                        hasNoCover -> PiipAssets.uri("nocover.jpg")
                        else -> null
                    }
                    if (imgModel != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(imgModel)
                                .crossfade(true)
                                .build(),
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            if (item.isLive) Icons.Default.LiveTv else Icons.Default.Movie,
                            contentDescription = null,
                            tint = PiipMuted
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.label(), color = PiipText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = buildList {
                        if (item.group.isNotBlank()) add(item.group)
                        if (item.rating.isNotBlank()) add("★ ${item.rating}")
                        val dur = humanDuration(item.duration)
                        if (dur.isNotBlank()) add(dur)
                        if (item.archive > 0) add("آرشیو ${item.archive} روز")
                    }.joinToString("  •  ")
                    if (meta.isNotEmpty()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = PiipMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = onToggleFavorite, modifier = Modifier.tvFocusBorder()) {
                    Icon(
                        if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "علاقه‌مندی",
                        tint = if (isFavorite) PiipGold else PiipMuted
                    )
                }
            }
            if (resumeProgress > 0.02f) {
                LinearProgressIndicator(
                    progress = { resumeProgress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = PiipAccent,
                    trackColor = PiipSurfaceAlt
                )
            }
        }
    }
}

@Composable
private fun SeriesDetailView(
    series: MediaItem,
    seasons: Map<Int, List<MediaItem>>,
    resumeMap: Map<String, com.piip.android.core.model.ResumeState>,
    onPlayEpisode: (MediaItem, List<MediaItem>) -> Unit
) {
    val allEpisodes = remember(seasons) { seasons.values.flatten() }
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (series.plot.isNotBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = PiipSurface.copy(alpha = 0.92f),
                        contentColor = PiipText
                    ),
                    border = BorderStroke(1.dp, PiipBorder)
                ) {
                    Text(series.plot, style = MaterialTheme.typography.bodySmall, color = PiipMuted, modifier = Modifier.padding(12.dp))
                }
            }
        }
        seasons.forEach { (seasonNo, episodes) ->
            item {
                Text(
                    "فصل $seasonNo (${episodes.size} قسمت)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PiipAccent,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(episodes, key = { it.uniqueKey() }) { ep ->
                val resume = resumeMap[ep.resumeKey()]
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = PiipSurface.copy(alpha = 0.92f),
                        contentColor = PiipText
                    ),
                    border = BorderStroke(1.dp, PiipBorder.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusBorder()
                        .clickable { onPlayEpisode(ep, allEpisodes) }
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = PiipAccent)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ep.label(), color = PiipText, fontWeight = FontWeight.Medium)
                                if (ep.plot.isNotBlank()) {
                                    Text(ep.plot, style = MaterialTheme.typography.bodySmall, color = PiipMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if ((resume?.progress ?: 0f) > 0.02f) {
                            LinearProgressIndicator(
                                progress = { resume!!.progress },
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                                color = PiipAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvOrgScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onChangeKind: (String) -> Unit,
    onSelectEntry: (IptvOrgEntry) -> Unit
) {
    BackHandler { onBack() }

    val kinds = listOf("countries" to "کشورها", "categories" to "دسته‌بندی‌ها", "languages" to "زبان‌ها", "regions" to "مناطق")
    Box(modifier = Modifier.fillMaxSize()) {
        PiipBackdrop(
            fileName = "bg_list.png",
            fallbackFileName = "bg_m3u.png",
            topScrimAlpha = 0.76f,
            bottomScrimAlpha = 0.94f
        )

        Scaffold(
            containerColor = Color.Transparent,
            contentColor = PiipText,
            topBar = {
                TopAppBar(
                    title = { Text("فهرست آزاد IPTV-org", color = PiipText, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp)) },
                    navigationIcon = {
                        PiipBackButton(
                            onClick = onBack,
                            label = "بازگشت",
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PiipSurface.copy(alpha = 0.94f),
                        titleContentColor = PiipText,
                        navigationIconContentColor = PiipText,
                        actionIconContentColor = PiipText
                    )
                )
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                LazyRow(
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(kinds) { (code, label) ->
                        FilterChip(
                            selected = state.iptvOrgKind == code,
                            onClick = { onChangeKind(code) },
                            colors = piipFilterChipColors(),
                            label = { Text(label, color = PiipText) },
                            modifier = Modifier.tvFocusBorder()
                        )
                    }
                }
                if (state.isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = PiipAccent)
                            Spacer(Modifier.height(10.dp))
                            Text(state.loadingMessage.ifBlank { "در حال بارگذاری..." }, color = PiipText)
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.iptvOrgEntries, key = { "${it.kind}:${it.code}" }) { entry ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = PiipSurface.copy(alpha = 0.92f),
                                    contentColor = PiipText
                                ),
                                border = BorderStroke(1.dp, PiipBorder.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusBorder()
                                    .clickable { onSelectEntry(entry) }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        PiipIcon(
                                            fileName = "folder.png",
                                            fallbackVector = Icons.Default.Folder,
                                            contentDescription = null,
                                            size = 22.dp,
                                            fallbackTint = PiipGold
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(entry.name, color = PiipText, fontWeight = FontWeight.Medium)
                                    }
                                    Text(entry.code.uppercase(), style = MaterialTheme.typography.labelSmall, color = PiipMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
