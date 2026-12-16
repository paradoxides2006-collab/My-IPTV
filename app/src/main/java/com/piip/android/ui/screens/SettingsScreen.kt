package com.piip.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.piip.android.core.model.AppSettings
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipBackdrop
import com.piip.android.ui.theme.PiipIcon
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipSurface
import com.piip.android.ui.theme.tvFocusBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSave: (AppSettings) -> Unit,
    onBack: () -> Unit
) {
    var geminiKey by remember { mutableStateOf(settings.geminiApiKey) }
    var osKey by remember { mutableStateOf(settings.openSubtitlesApiKey) }
    var subDlKey by remember { mutableStateOf(settings.subDlApiKey) }
    var defaultUa by remember { mutableStateOf(settings.defaultUserAgent) }
    var delaySec by remember { mutableIntStateOf(settings.translationDelaySec) }
    var chVol by remember { mutableFloatStateOf(settings.channelVolume) }
    var trVol by remember { mutableFloatStateOf(settings.translationVolume) }

    Box(modifier = Modifier.fillMaxSize()) {
        PiipBackdrop(
            fileName = "bg_main.png",
            fallbackFileName = "bg_list.png",
            topScrimAlpha = 0.78f,
            bottomScrimAlpha = 0.94f
        )

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { Text("تنظیمات PIIP", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.tvFocusBorder()) {
                            PiipIcon(
                                fileName = "back.png",
                                fallbackVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "بازگشت",
                                size = 24.dp
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = PiipSurface.copy(alpha = 0.88f))
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("کلیدهای سرویس زیرنویس", fontWeight = FontWeight.Bold, color = PiipAccent)
                OutlinedTextField(
                    value = osKey,
                    onValueChange = { osKey = it },
                    label = { Text("OpenSubtitles API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subDlKey,
                    onValueChange = { subDlKey = it },
                    label = { Text("SubDL API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("تنظیمات پخش‌کننده", fontWeight = FontWeight.Bold, color = PiipAccent)
                OutlinedTextField(
                    value = defaultUa,
                    onValueChange = { defaultUa = it },
                    label = { Text("User-Agent پیش‌فرض") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("آماده‌سازی دوبله زنده Gemini (فاز ۳)", fontWeight = FontWeight.Bold, color = PiipAccent)
                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = { geminiKey = it },
                    label = { Text("Gemini API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("تأخیر هماهنگ‌سازی ترجمه: $delaySec ثانیه", style = MaterialTheme.typography.bodySmall, color = PiipMuted)
                Slider(
                    value = delaySec.toFloat(),
                    onValueChange = { delaySec = it.toInt() },
                    valueRange = 1f..12f,
                    steps = 10
                )
                Text("ولوم صدای اصلی کانال هنگام دوبله: ${(chVol * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = PiipMuted)
                Slider(value = chVol, onValueChange = { chVol = it }, valueRange = 0f..1f)
                Text("ولوم صدای دوبله فارسی: ${(trVol * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = PiipMuted)
                Slider(value = trVol, onValueChange = { trVol = it }, valueRange = 0f..1f)

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        onSave(
                            settings.copy(
                                geminiApiKey = geminiKey.trim(),
                                openSubtitlesApiKey = osKey.trim(),
                                subDlApiKey = subDlKey.trim(),
                                defaultUserAgent = defaultUa.trim(),
                                translationDelaySec = delaySec,
                                channelVolume = chVol,
                                translationVolume = trVol
                            )
                        )
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth().tvFocusBorder()
                ) {
                    Text("ذخیره تنظیمات")
                }
            }
        }
    }
}
