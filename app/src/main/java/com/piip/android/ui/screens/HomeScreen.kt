package com.piip.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.piip.android.core.model.ServerProfile
import com.piip.android.core.model.ServerType
import com.piip.android.core.providers.M3uClient
import com.piip.android.ui.AppUiState
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipAssets
import com.piip.android.ui.theme.PiipBackdrop
import com.piip.android.ui.theme.PiipBg
import com.piip.android.ui.theme.PiipGold
import com.piip.android.ui.theme.PiipGreen
import com.piip.android.ui.theme.PiipIcon
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipRed
import com.piip.android.ui.theme.PiipSelectableIcon
import com.piip.android.ui.theme.PiipSurface
import com.piip.android.ui.theme.PiipSurfaceAlt
import com.piip.android.ui.theme.tvFocusBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AppUiState,
    isTv: Boolean,
    onAddOrEditServer: (ServerProfile) -> Unit,
    onDeleteServer: (String) -> Unit,
    onOpenServer: (ServerProfile) -> Unit,
    onProbeServer: (ServerProfile) -> Unit,
    onOpenIptvOrg: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
    onDismissProbe: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val hasFullLogo = remember { PiipAssets.has(context, "piip_logo_full.png") }

    Box(modifier = Modifier.fillMaxSize()) {
        PiipBackdrop(
            fileName = "bg_server_list.png",
            fallbackFileName = "bg_main.png",
            topScrimAlpha = 0.62f,
            bottomScrimAlpha = 0.90f
        )

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hasFullLogo) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(PiipAssets.uri("piip_logo_full.png"))
                                        .build(),
                                    contentDescription = "PIIP",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.height(36.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Column {
                                if (!hasFullLogo) {
                                    Text("PIIP IPTV", fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    if (isTv) "نسخه Android TV" else "پخش‌کننده Xtream / Stalker / M3U",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PiipMuted
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = PiipSurface.copy(alpha = 0.85f)),
                    actions = {
                        OutlinedButton(
                            onClick = { showAddDialog = true },
                            modifier = Modifier.padding(end = 6.dp).tvFocusBorder()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("سرور جدید")
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.tvFocusBorder()) {
                            PiipIcon(
                                fileName = "settings.png",
                                fallbackVector = Icons.Default.Settings,
                                contentDescription = "تنظیمات",
                                size = 26.dp
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                if (!isTv) {
                    FloatingActionButton(
                        onClick = { showAddDialog = true },
                        containerColor = PiipAccent
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "افزودن سرور")
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (state.errorMessage != null) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = PiipRed.copy(alpha = 0.25f))) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(state.errorMessage, color = PiipRed, modifier = Modifier.weight(1f))
                                    TextButton(onClick = onDismissError) { Text("بستن") }
                                }
                            }
                        }
                    }

                    if (state.probeResult != null) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = PiipGreen.copy(alpha = 0.22f))) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(state.probeResult, color = PiipGreen, modifier = Modifier.weight(1f))
                                    TextButton(onClick = onDismissProbe) { Text("باشه") }
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = PiipSurfaceAlt.copy(alpha = 0.86f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusBorder(RoundedCornerShape(14.dp), PiipGold)
                                .clickable { onOpenIptvOrg() }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PiipIcon(
                                    fileName = "live.png",
                                    fallbackVector = Icons.Default.Public,
                                    contentDescription = null,
                                    size = 38.dp,
                                    fallbackTint = PiipGold
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("کانال‌های آزاد جهانی (IPTV-org)", fontWeight = FontWeight.Bold)
                                    Text(
                                        "دسترسی مستقیم به فهرست کشورها، دسته‌بندی‌ها و زبان‌ها بدون نیاز به اکانت",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PiipMuted
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            "سرورهای من (${state.servers.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    if (state.servers.isEmpty()) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = PiipSurface.copy(alpha = 0.86f))) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(Icons.Default.Dns, contentDescription = null, tint = PiipMuted, modifier = Modifier.size(44.dp))
                                    Spacer(Modifier.height(10.dp))
                                    Text("هنوز سروری اضافه نکرده‌اید", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "دکمه «سرور جدید» را بزنید تا اکانت Xtream Codes، پورتال Stalker (MAC) یا لینک M3U خود را وارد کنید.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PiipMuted
                                    )
                                }
                            }
                        }
                    }

                    items(state.servers, key = { it.id }) { server ->
                        ServerRowCard(
                            server = server,
                            onOpen = { onOpenServer(server) },
                            onProbe = { onProbeServer(server) },
                            onDelete = { onDeleteServer(server.id) }
                        )
                    }
                }

                if (state.isLoading) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(PiipBg.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = PiipAccent)
                            Spacer(Modifier.height(12.dp))
                            Text(state.loadingMessage.ifBlank { "لطفاً صبر کنید..." })
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddServerDialog(
            onDismiss = { showAddDialog = false },
            onSave = {
                onAddOrEditServer(it)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun ServerRowCard(
    server: ServerProfile,
    onOpen: () -> Unit,
    onProbe: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val badgeColor = when (server.type) {
        ServerType.XTREAM -> PiipAccent
        ServerType.STALKER -> PiipGold
        ServerType.M3U -> PiipGreen
    }
    val emblemFile = when (server.type) {
        ServerType.XTREAM -> "emblem_xtream.png"
        ServerType.STALKER -> "emblem_stalker.png"
        ServerType.M3U -> "emblem_m3u.png"
    }
    val hasEmblem = remember(emblemFile) { PiipAssets.has(context, emblemFile) }

    Card(
        colors = CardDefaults.cardColors(containerColor = PiipSurface.copy(alpha = 0.88f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusBorder(RoundedCornerShape(14.dp))
            .clickable { onOpen() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasEmblem) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(PiipAssets.uri(emblemFile))
                        .build(),
                    contentDescription = server.type.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(44.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .background(badgeColor.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(server.type.name, color = badgeColor, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(server.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = when (server.type) {
                    ServerType.XTREAM -> "${server.url}  (${server.username})"
                    ServerType.STALKER -> "${server.url}  [${server.mac}]"
                    ServerType.M3U -> M3uClient.maskUrl(server.url)
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = PiipMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onProbe, modifier = Modifier.tvFocusBorder()) {
                PiipIcon(
                    fileName = "diagnose.png",
                    fallbackVector = Icons.Default.NetworkCheck,
                    contentDescription = "تست اتصال",
                    size = 24.dp,
                    fallbackTint = PiipGreen
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.tvFocusBorder()) {
                Icon(Icons.Default.Delete, contentDescription = "حذف", tint = PiipRed)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddServerDialog(
    onDismiss: () -> Unit,
    onSave: (ServerProfile) -> Unit
) {
    var type by remember { mutableStateOf(ServerType.XTREAM) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("00:1A:79:") }
    var xmltv by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("افزودن منبع IPTV") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerType.entries.forEach { t ->
                        val (norm, sel) = when (t) {
                            ServerType.XTREAM -> "xtream.png" to "xtream_s.png"
                            ServerType.STALKER -> "stalker.png" to "stalker_s.png"
                            ServerType.M3U -> "m3u.png" to "m3u_s.png"
                        }
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            leadingIcon = {
                                PiipSelectableIcon(
                                    normalFile = norm,
                                    selectedFile = sel,
                                    selected = type == t,
                                    fallbackVector = Icons.Default.Dns,
                                    contentDescription = null,
                                    size = 18.dp
                                )
                            },
                            label = { Text(t.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("نام دلخواه سرور") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = {
                        Text(
                            when (type) {
                                ServerType.XTREAM -> "آدرس سرور (مثلاً http://server.com:8080)"
                                ServerType.STALKER -> "آدرس پورتال (مثلاً http://portal.com/c/)"
                                ServerType.M3U -> "لینک پلی‌لیست M3U / M3U8"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (type == ServerType.XTREAM) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("نام کاربری") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("رمز عبور") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (type == ServerType.STALKER) {
                    OutlinedTextField(
                        value = mac,
                        onValueChange = { mac = it },
                        label = { Text("مک‌آدرس (00:1A:79:XX:XX:XX)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (type == ServerType.M3U) {
                    OutlinedTextField(
                        value = xmltv,
                        onValueChange = { xmltv = it },
                        label = { Text("آدرس XMLTV EPG (اختیاری)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanUrl = url.trim()
                    if (cleanUrl.isNotEmpty()) {
                        onSave(
                            ServerProfile(
                                name = name.trim().ifEmpty { "${type.name} Server" },
                                type = type,
                                url = cleanUrl,
                                username = username.trim(),
                                password = password.trim(),
                                mac = mac.trim(),
                                xmltvUrl = xmltv.trim()
                            )
                        )
                    }
                }
            ) {
                Text("ذخیره")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
