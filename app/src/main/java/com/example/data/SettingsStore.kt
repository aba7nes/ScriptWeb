package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "scriptweb_settings")

enum class SearchEngine(val label: String, val searchUrlTemplate: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    BRAVE("Brave", "https://search.brave.com/search?q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s");

    companion object {
        fun fromName(name: String?): SearchEngine =
            entries.firstOrNull { it.name == name } ?: DUCKDUCKGO
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Obsidian Dark"),
    LIGHT("Crisp Light");

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: DARK
    }
}

data class BrowserSettings(
    val scriptsEnabled: Boolean = true,
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val desktopModeDefault: Boolean = false,
    val javaScriptEnabled: Boolean = true,
    val blockPopups: Boolean = true,
    val allowMixedContent: Boolean = false
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val SCRIPTS_ENABLED = booleanPreferencesKey("scripts_enabled")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode_default")
        val JS_ENABLED = booleanPreferencesKey("js_enabled")
        val BLOCK_POPUPS = booleanPreferencesKey("block_popups")
        val ALLOW_MIXED_CONTENT = booleanPreferencesKey("allow_mixed_content")
    }

    val settingsFlow: Flow<BrowserSettings> = context.dataStore.data.map { prefs ->
        BrowserSettings(
            scriptsEnabled = prefs[Keys.SCRIPTS_ENABLED] ?: true,
            searchEngine = SearchEngine.fromName(prefs[Keys.SEARCH_ENGINE]),
            themeMode = ThemeMode.fromName(prefs[Keys.THEME_MODE]),
            desktopModeDefault = prefs[Keys.DESKTOP_MODE] ?: false,
            javaScriptEnabled = prefs[Keys.JS_ENABLED] ?: true,
            blockPopups = prefs[Keys.BLOCK_POPUPS] ?: true,
            allowMixedContent = prefs[Keys.ALLOW_MIXED_CONTENT] ?: false
        )
    }

    suspend fun setScriptsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SCRIPTS_ENABLED] = enabled }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.dataStore.edit { it[Keys.SEARCH_ENGINE] = engine.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDesktopModeDefault(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DESKTOP_MODE] = enabled }
    }

    suspend fun setJavaScriptEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.JS_ENABLED] = enabled }
    }

    suspend fun setBlockPopups(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BLOCK_POPUPS] = enabled }
    }

    suspend fun setAllowMixedContent(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_MIXED_CONTENT] = enabled }
    }
}
