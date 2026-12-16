package com.piip.android.core.data

import android.content.Context
import com.piip.android.core.model.AppSettings
import com.piip.android.core.model.ResumeState
import com.piip.android.core.model.ServerProfile
import com.piip.android.core.net.HttpHelper
import kotlinx.serialization.encodeToString

class AppStorage(context: Context) {
    private val prefs = context.getSharedPreferences("piip_android_prefs", Context.MODE_PRIVATE)
    private val json = HttpHelper.json

    companion object {
        private const val KEY_SERVERS = "servers_json"
        private const val KEY_FAVORITES = "favorites_json"
        private const val KEY_RESUME = "resume_json"
        private const val KEY_SETTINGS = "settings_json"
    }

    fun loadServers(): List<ServerProfile> {
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ServerProfile>>(raw) }.getOrDefault(emptyList())
    }

    fun saveServers(servers: List<ServerProfile>) {
        prefs.edit().putString(KEY_SERVERS, json.encodeToString(servers)).apply()
    }

    fun loadFavorites(): Set<String> {
        val raw = prefs.getString(KEY_FAVORITES, null) ?: return emptySet()
        return runCatching { json.decodeFromString<Set<String>>(raw) }.getOrDefault(emptySet())
    }

    fun saveFavorites(favs: Set<String>) {
        prefs.edit().putString(KEY_FAVORITES, json.encodeToString(favs)).apply()
    }

    fun loadResumeMap(): Map<String, ResumeState> {
        val raw = prefs.getString(KEY_RESUME, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, ResumeState>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveResumeMap(map: Map<String, ResumeState>) {
        // Keep the most recent 400 entries so prefs stay compact
        val trimmed = if (map.size > 400) {
            map.entries.sortedByDescending { it.value.updatedAt }.take(400).associate { it.key to it.value }
        } else map
        prefs.edit().putString(KEY_RESUME, json.encodeToString(trimmed)).apply()
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
    }
}
