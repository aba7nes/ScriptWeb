package com.example.browser

import java.util.UUID

const val HOME_URL = "about:home"

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = HOME_URL,
    val title: String = "New Tab",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val isIncognito: Boolean = false,
    val isSecure: Boolean = false,
    val lastError: String? = null
) {
    val isHome: Boolean
        get() = url.isBlank() || url == HOME_URL
}

sealed class AppScreen {
    data object Browser : AppScreen()
    data class Dashboard(val initialTab: Int = 0) : AppScreen()
    data class Editor(val scriptId: Long? = null, val initialHost: String? = null) : AppScreen()
    data object Console : AppScreen()
    data class Library(val initialTab: Int = 0) : AppScreen()
    data object Settings : AppScreen()
}

data class FindInPageState(
    val active: Boolean = false,
    val query: String = "",
    val activeMatch: Int = 0,
    val totalMatches: Int = 0
)

data class ScriptToast(
    val id: Long = System.nanoTime(),
    val title: String,
    val message: String,
    val isError: Boolean = false
)
