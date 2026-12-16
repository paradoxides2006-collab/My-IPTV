package com.piip.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.piip.android.core.model.AppSettings
import com.piip.android.core.translate.GeminiLiveTranslator
import com.piip.android.ui.theme.PiipAccent
import com.piip.android.ui.theme.PiipBackButton
import com.piip.android.ui.theme.PiipBackdrop
import com.piip.android.ui.theme.PiipBorder
import com.piip.android.ui.theme.PiipGreen
import com.piip.android.ui.theme.PiipMuted
import com.piip.android.ui.theme.PiipRed
import com.piip.android.ui.theme.PiipSurface
import com.piip.android.ui.theme.PiipSurfaceAlt
import com.piip.android.ui.theme.PiipText
import com.piip.android.ui.theme.piipFilterChipColors
import com.piip.android.ui.theme.piipTextFieldColors
import com.piip.android.ui.theme.tvFocusBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    geminiTestStatus: String?,
    isTestingGemini: Boolean,
    onTestGemini: (apiKey: String, model: String, language: String) -> Unit,
    onSave: (AppSettings) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var geminiKey by remember { mutableStateOf(settings.geminiApiKey) }
    var geminiModel by remember { mutableStateOf(settings.geminiModel) }
    var translationLang by remember { mutableStateOf(settings.translationLanguage) }
    var autoStartDub by remember { mutableStateOf(settings.translationEnabled) }
    var silenceGate by remember { mutableStateOf(settings.silenceGateEnabled) }
    var maxBacklog by remember { mutableFloatStateOf(settings.maxBacklogSec) }
    var chVol by remember { mutableFloatStateOf(settings.channelVolume) }
    var trVol by remember { mutableFloatStateOf(settings.translationVolume) }
    var osKey by remember { mutableStateOf(settings.openSubtitlesApiKey) }
    var subDlKey by remember { mutableStateOf(settings.subDlApiKey) }
    var defaultUa by remember { mutableStateOf(settings.defaultUserAgent) }

    Box(modifier = Modifier.fillMaxSize()) {
        PiipBackdrop(
            fileName = "bg_main.png",
            fallbackFileName = "bg_list.png",
            topScrimAlpha = 0.82f,
            bottomScrimAlpha = 0.95f
        )

        Scaffold(
            containerColor = Color.Transparent,
            contentColor = PiipText,
            topBar = {
                TopAppBar(
                    title = { Text("تنظیمات PIIP", color = PiipText, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp)) },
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("دوبله زنده فارسی با Gemini Live", fontWeight = FontWeight.Bold, color = PiipAccent)

                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = { geminiKey = it },
                    label = { Text("Gemini API Key (از aistudio.google.com)") },
                    singleLine = true,
                    colors = piipTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("مدل Gemini Live:", style = MaterialTheme.typography.bodySmall, color = PiipMuted)
                LazyRow(
                    contentPadding = PaddingValues(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(GeminiLiveTranslator.MODELS) { m ->
                        FilterChip(
                            selected = geminiModel == m,
                            onClick = { geminiModel = m },
                            colors = piipFilterChipColors(),
                            label = { Text(m, color = PiipText, maxLines = 1) },
                            modifier = Modifier.tvFocusBorder()
                        )
                    }
                }
                OutlinedTextField(
                    value = geminiModel,
                    onValueChange = { geminiModel = it },
                    label = { Text("نام مدل (قابل ویرایش دستی)") },
                    singleLine = true,
                    colors = piipTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("زبان مقصد دوبله:", style = MaterialTheme.typography.bodySmall, color = PiipMuted)
                LazyRow(
                    contentPadding = PaddingValues(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(GeminiLiveTranslator.LANGUAGES) { (code, label) ->
                        FilterChip(
                            selected = translationLang == code,
                            onClick = { translationLang = code },
                            colors = piipFilterChipColors(),
                            label = { Text(label, color = PiipText) },
                            modifier = Modifier.tvFocusBorder()
                        )
                    }
                }

                OutlinedButton(
                    onClick = { onTestGemini(geminiKey, geminiModel, translationLang) },
                    enabled = !isTestingGemini,
                    border = BorderStroke(1.dp, PiipAccent.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = PiipSurfaceAlt.copy(alpha = 0.9f),
                        contentColor = PiipText
                    ),
                    modifier = Modifier.fillMaxWidth().tvFocusBorder()
                ) {
                    if (isTestingGemini) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = PiipAccent)
                    } else {
                        Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = PiipAccent, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("تست اتصال و اعتبار کلید Gemini", color = PiipText, fontWeight = FontWeight.SemiBold)
                }

                if (!geminiTestStatus.isNullOrBlank()) {
                    val isOk = geminiTestStatus.startsWith("موفق")
                    Text(
                        geminiTestStatus,
                        color = if (isOk) PiipGreen else PiipRed,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("شروع خودکار دوبله هنگام باز کردن کانال", color = PiipText, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoStartDub, onCheckedChange = { autoStartDub = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("فیلتر هوشمند سکوت (Silence Gate)", color = PiipText, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "بخش‌های بی‌صدا به Gemini فرستاده نمی‌شوند (کاهش هزینه و تأخیر)",
                            style = MaterialTheme.typography.labelSmall,
                            color = PiipMuted
                        )
                    }
                    Switch(checked = silenceGate, onCheckedChange = { silenceGate = it })
                }

                Text("ولوم صدای اصلی کانال هنگام دوبله: ${(chVol * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = PiipText)
                Slider(value = chVol, onValueChange = { chVol = it }, valueRange = 0f..1f)

                Text("ولوم صدای دوبله: ${(trVol * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = PiipText)
                Slider(value = trVol, onValueChange = { trVol = it }, valueRange = 0f..1f)

                Text("حداکثر بافر صف دوبله: ${maxBacklog.toInt()} ثانیه", style = MaterialTheme.typography.bodySmall, color = PiipText)
                Slider(value = maxBacklog, onValueChange = { maxBacklog = it }, valueRange = 3f..12f, steps = 8)

                HorizontalDivider(color = PiipBorder, modifier = Modifier.padding(vertical = 4.dp))
                Text("کلیدهای سرویس زیرنویس", fontWeight = FontWeight.Bold, color = PiipAccent)
                OutlinedTextField(
                    value = osKey,
                    onValueChange = { osKey = it },
                    label = { Text("OpenSubtitles API Key") },
                    singleLine = true,
                    colors = piipTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subDlKey,
                    onValueChange = { subDlKey = it },
                    label = { Text("SubDL API Key") },
                    singleLine = true,
                    colors = piipTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(color = PiipBorder, modifier = Modifier.padding(vertical = 4.dp))
                Text("تنظیمات پخش‌کننده", fontWeight = FontWeight.Bold, color = PiipAccent)
                OutlinedTextField(
                    value = defaultUa,
                    onValueChange = { defaultUa = it },
                    label = { Text("User-Agent پیش‌فرض") },
                    singleLine = true,
                    colors = piipTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        onSave(
                            settings.copy(
                                geminiApiKey = geminiKey.trim(),
                                geminiModel = geminiModel.trim().ifEmpty { GeminiLiveTranslator.TRANSLATE_MODEL },
                                translationLanguage = translationLang,
                                translationEnabled = autoStartDub,
                                silenceGateEnabled = silenceGate,
                                maxBacklogSec = maxBacklog,
                                channelVolume = chVol,
                                translationVolume = trVol,
                                openSubtitlesApiKey = osKey.trim(),
                                subDlApiKey = subDlKey.trim(),
                                defaultUserAgent = defaultUa.trim()
                            )
                        )
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth().tvFocusBorder()
                ) {
                    Text("ذخیره تنظیمات", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
