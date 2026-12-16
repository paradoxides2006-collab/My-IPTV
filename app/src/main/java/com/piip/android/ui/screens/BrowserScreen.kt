package com.piip.android.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.piip.android.core.model.MediaItem
import com.piip.android.core.model.MediaKind
import com.piip.android.core.model.humanDuration
import com.piip.android.core.providers.IptvOrgEntry
import com.piip.android.ui.AppUiState
import com.piip.android.ui.BrowseTab
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipBg
import com.piip.android.ui.theme.PiipGold
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipSurface
import com.piip.android.ui.theme.PiipSurfaceAlt
import com.piip.android.ui.theme.tvFocusBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    state: AppUiState,
    isTv: Boolean,
    onBack: () -> Unit,
    onSelectTab: (BrowseTab) -> Unit,
    onSelectGroup: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleFavorite: (MediaItem) -> Unit,
    onPlayItem: (MediaItem, List<MediaItem>) -> Unit,
    onOpenSeries: (MediaItem) -> Unit,
    onCloseSeries: () -> Unit
) {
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

    val tabIcon: (BrowseTab) -> androidx.compose.ui.graphics.vector.ImageVector = { tab ->
        when (tab) {
            BrowseTab.LIVE -> Icons.Default.LiveTv
            BrowseTab.MOVIES -> Icons.Default.Movie
            BrowseTab.SERIES -> Icons.Default.Tv
            BrowseTab.FAVORITES -> Icons.Default.Star
        }
    }

    Scaffold(
        containerColor = PiipBg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            state.selectedSeries?.name ?: state.activeServer?.name ?: "مرورگر IPTV",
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
                    IconButton(
                        onClick = { if (state.selectedSeries != null) onCloseSeries() else onBack() },
                        modifier = Modifier.tvFocusBorder()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PiipSurface)
            )
        },
        bottomBar = {
            if (!isTv && state.selectedSeries == null) {
                NavigationBar(containerColor = PiipSurface) {
                    BrowseTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = state.activeTab == tab,
                            onClick = { onSelectTab(tab) },
                            icon = { Icon(tabIcon(tab), contentDescription = tab.titleFa) },
                            label = { Text(tab.titleFa, maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Row(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (isTv && state.selectedSeries == null) {
                NavigationRail(containerColor = PiipSurface, modifier = Modifier.fillMaxHeight()) {
                    BrowseTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = state.activeTab == tab,
                            onClick = { onSelectTab(tab) },
                            icon = { Icon(tabIcon(tab), contentDescription = tab.titleFa) },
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
                            placeholder = { Text("جست‌وجو در کانال‌ها، فیلم‌ها و سریال‌ها...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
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
                                        label = { Text(g, maxLines = 1) },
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
                        modifier = Modifier.fillMaxSize().background(PiipBg.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = PiipAccent)
                            Spacer(Modifier.height(10.dp))
                            Text(state.loadingMessage.ifBlank { "در حال بارگذاری..." })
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
    Card(
        colors = CardDefaults.cardColors(containerColor = PiipSurface),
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
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PiipSurfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.logo.isNotBlank()) {
                        AsyncImage(
                            model = item.logo,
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
                    Text(item.label(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                Card(colors = CardDefaults.cardColors(containerColor = PiipSurface)) {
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
                    colors = CardDefaults.cardColors(containerColor = PiipSurface),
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
                                Text(ep.label(), fontWeight = FontWeight.Medium)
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
    val kinds = listOf("countries" to "کشورها", "categories" to "دسته‌بندی‌ها", "languages" to "زبان‌ها", "regions" to "مناطق")
    Scaffold(
        containerColor = PiipBg,
        topBar = {
            TopAppBar(
                title = { Text("فهرست آزاد IPTV-org", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusBorder()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PiipSurface)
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
                        label = { Text(label) },
                        modifier = Modifier.tvFocusBorder()
                    )
                }
            }
            if (state.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PiipAccent)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.iptvOrgEntries, key = { "${it.kind}:${it.code}" }) { entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = PiipSurface),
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
                                Text(entry.name, fontWeight = FontWeight.Medium)
                                Text(entry.code.uppercase(), style = MaterialTheme.typography.labelSmall, color = PiipMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}
