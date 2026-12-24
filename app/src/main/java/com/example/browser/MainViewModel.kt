package com.example.browser

import android.app.Application
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.BookmarkEntity
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.data.HistoryEntity
import com.example.data.ScriptStorageEntity
import com.example.data.SearchEngine
import com.example.data.SettingsStore
import com.example.data.ThemeMode
import com.example.data.UserscriptEntity
import com.example.userscript.ConsoleLogEntry
import com.example.userscript.LogLevel
import com.example.userscript.MenuCommand
import com.example.userscript.PendingScriptInstall
import com.example.userscript.RunAt
import com.example.userscript.UserscriptInjector
import com.example.userscript.UserscriptMatcher
import com.example.userscript.UserscriptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong

sealed interface WebViewCommand {
    data class LoadUrl(val tabId: String, val url: String) : WebViewCommand
    data class Reload(val tabId: String) : WebViewCommand
    data class Stop(val tabId: String) : WebViewCommand
    data class GoBack(val tabId: String) : WebViewCommand
    data class GoForward(val tabId: String) : WebViewCommand
    data class EvaluateJs(val tabId: String, val script: String) : WebViewCommand
    data class SetDesktopMode(val tabId: String, val desktop: Boolean) : WebViewCommand
    data class FindAllAsync(val tabId: String, val query: String) : WebViewCommand
    data class FindNext(val tabId: String, val forward: Boolean) : WebViewCommand
    data class ClearMatches(val tabId: String) : WebViewCommand
    data class DestroyTab(val tabId: String) : WebViewCommand
    data object ClearAllCaches : WebViewCommand
    data class TriggerRepl(val tabId: String, val expression: String) : WebViewCommand
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    val repository = BrowserRepository(db, application.cacheDir)
    private val settingsStore = SettingsStore(application)

    private val logIdCounter = AtomicLong(1L)

    val scripts: StateFlow<List<UserscriptEntity>> = repository.scriptsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<HistoryEntity>> = repository.historyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<BrowserSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowserSettings())

    private val initialTab = BrowserTab()
    private val _tabs = MutableStateFlow(listOf(initialTab))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(initialTab.id)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _screenStack = MutableStateFlow<List<AppScreen>>(listOf(AppScreen.Browser))
    val screenStack: StateFlow<List<AppScreen>> = _screenStack.asStateFlow()

    private val _consoleLogs = MutableStateFlow<List<ConsoleLogEntry>>(emptyList())
    val consoleLogs: StateFlow<List<ConsoleLogEntry>> = _consoleLogs.asStateFlow()

    private val _menuCommandsByTab = MutableStateFlow<Map<String, List<MenuCommand>>>(emptyMap())
    val menuCommandsByTab: StateFlow<Map<String, List<MenuCommand>>> = _menuCommandsByTab.asStateFlow()

    private val _activeScriptIdsByTab = MutableStateFlow<Map<String, Set<Long>>>(emptyMap())
    val activeScriptIdsByTab: StateFlow<Map<String, Set<Long>>> = _activeScriptIdsByTab.asStateFlow()

    private val _pendingInstall = MutableStateFlow<PendingScriptInstall?>(null)
    val pendingInstall: StateFlow<PendingScriptInstall?> = _pendingInstall.asStateFlow()

    private val _isInstalling = MutableStateFlow(false)
    val isInstalling: StateFlow<Boolean> = _isInstalling.asStateFlow()

    private val _toast = MutableStateFlow<ScriptToast?>(null)
    val toast: StateFlow<ScriptToast?> = _toast.asStateFlow()

    private val _findState = MutableStateFlow(FindInPageState())
    val findState: StateFlow<FindInPageState> = _findState.asStateFlow()

    private val _webViewCommands = MutableSharedFlow<WebViewCommand>(extraBufferCapacity = 64)
    val webViewCommands: SharedFlow<WebViewCommand> = _webViewCommands.asSharedFlow()

    val bridge = UserscriptBridge(
        context = application,
        scope = viewModelScope,
        httpClient = repository.httpClient,
        onSetValue = { scriptId, key, value ->
            viewModelScope.launch { repository.setStorageValue(scriptId, key, value) }
        },
        onDeleteValue = { scriptId, key ->
            viewModelScope.launch { repository.deleteStorageValue(scriptId, key) }
        },
        onNotification = { title, message ->
            showToast(title, message)
        },
        onOpenInTab = { url, active ->
            viewModelScope.launch(Dispatchers.Main) {
                openNewTab(url = url, makeActive = active)
            }
        },
        onRegisterMenuCommand = { tabId, scriptId, scriptName, cmdId, label ->
            _menuCommandsByTab.update { map ->
                val list = map[tabId].orEmpty()
                if (list.any { it.id == cmdId }) map
                else map + (tabId to (list + MenuCommand(cmdId, scriptId, scriptName, label, tabId)))
            }
        },
        onLog = { tabId, level, source, message ->
            appendLog(tabId, level, source, message)
        },
        onScriptExecuted = { tabId, scriptId, scriptName ->
            _activeScriptIdsByTab.update { map ->
                val current = map[tabId].orEmpty()
                map + (tabId to (current + scriptId))
            }
            appendLog(tabId, LogLevel.SCRIPT, scriptName, "Injected successfully")
            viewModelScope.launch { repository.incrementRunCount(scriptId) }
        },
        onEvalJs = { tabId, js ->
            viewModelScope.launch {
                _webViewCommands.emit(WebViewCommand.EvaluateJs(tabId, js))
            }
        }
    )

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            appendLog("", LogLevel.INFO, "ScriptWeb", "Tampermonkey-compatible userscript engine ready.")
        }
    }

    val currentScreen: AppScreen
        get() = _screenStack.value.lastOrNull() ?: AppScreen.Browser

    val activeTab: BrowserTab
        get() = _tabs.value.firstOrNull { it.id == _activeTabId.value } ?: _tabs.value.first()

    fun navigateTo(screen: AppScreen) {
        _screenStack.update { stack -> stack + screen }
    }

    fun popScreen(): Boolean {
        val current = _screenStack.value
        return if (current.size > 1) {
            _screenStack.value = current.dropLast(1)
            true
        } else {
            false
        }
    }

    fun goHomeScreen() {
        _screenStack.value = listOf(AppScreen.Browser)
    }

    fun openNewTab(
        url: String = HOME_URL,
        makeActive: Boolean = true,
        incognito: Boolean = false
    ): BrowserTab {
        val tab = BrowserTab(
            url = url,
            title = if (url == HOME_URL) "New Tab" else url,
            isDesktopMode = settings.value.desktopModeDefault,
            isIncognito = incognito
        )
        _tabs.update { it + tab }
        if (makeActive) {
            _activeTabId.value = tab.id
            goHomeScreen()
        }
        if (url != HOME_URL) {
            viewModelScope.launch { _webViewCommands.emit(WebViewCommand.LoadUrl(tab.id, url)) }
        }
        return tab
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            _activeTabId.value = tabId
            goHomeScreen()
        }
    }

    fun closeTab(tabId: String) {
        val currentTabs = _tabs.value
        if (currentTabs.size <= 1) {
            // Reset last tab to home page instead of leaving 0 tabs
            val old = currentTabs.first()
            _menuCommandsByTab.update { it - old.id }
            _activeScriptIdsByTab.update { it - old.id }
            val replacement = BrowserTab(isDesktopMode = settings.value.desktopModeDefault)
            _tabs.value = listOf(replacement)
            _activeTabId.value = replacement.id
            viewModelScope.launch { _webViewCommands.emit(WebViewCommand.DestroyTab(old.id)) }
            return
        }

        val idx = currentTabs.indexOfFirst { it.id == tabId }
        val updated = currentTabs.filterNot { it.id == tabId }
        _tabs.value = updated
        _menuCommandsByTab.update { it - tabId }
        _activeScriptIdsByTab.update { it - tabId }
        if (_activeTabId.value == tabId) {
            val nextIdx = (idx - 1).coerceIn(0, updated.lastIndex)
            _activeTabId.value = updated[nextIdx].id
        }
        viewModelScope.launch { _webViewCommands.emit(WebViewCommand.DestroyTab(tabId)) }
    }

    fun duplicateTab(tabId: String) {
        val src = _tabs.value.firstOrNull { it.id == tabId } ?: return
        openNewTab(url = src.url, makeActive = true, incognito = src.isIncognito)
    }

    fun submitOmnibox(rawInput: String, targetTabId: String = _activeTabId.value) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        if (trimmed.equals("about:home", ignoreCase = true)) {
            _tabs.update { list ->
                list.map {
                    if (it.id == targetTabId) it.copy(url = HOME_URL, title = "New Tab", isLoading = false, progress = 0, lastError = null)
                    else it
                }
            }
            goHomeScreen()
            return
        }

        val resolved = resolveUrlOrSearch(trimmed, settings.value.searchEngine)

        if (isUserscriptInstallUrl(resolved)) {
            interceptUserscriptInstall(resolved)
            return
        }

        _tabs.update { list ->
            list.map {
                if (it.id == targetTabId) it.copy(url = resolved, isLoading = true, progress = 10, lastError = null)
                else it
            }
        }
        goHomeScreen()
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.LoadUrl(targetTabId, resolved))
        }
    }

    fun resolveUrlOrSearch(input: String, engine: SearchEngine): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true) ||
            trimmed.startsWith("about:", ignoreCase = true)
        ) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(" ") &&
            (trimmed.contains(".") || trimmed.startsWith("localhost", ignoreCase = true))
        return if (looksLikeDomain) {
            if (trimmed.startsWith("localhost", ignoreCase = true) || Regex("""^\d+\.\d+\.\d+\.\d+""").containsMatchIn(trimmed)) {
                "http://$trimmed"
            } else {
                "https://$trimmed"
            }
        } else {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            engine.searchUrlTemplate.format(encoded)
        }
    }

    fun isUserscriptInstallUrl(url: String): Boolean {
        val clean = url.substringBefore("?").substringBefore("#").lowercase()
        return clean.endsWith(".user.js")
    }

    fun interceptUserscriptInstall(url: String) {
        if (_isInstalling.value) return
        _isInstalling.value = true
        showToast("Fetching userscript", url.substringAfterLast('/'))
        viewModelScope.launch {
            val result = repository.fetchPendingInstall(url)
            _isInstalling.value = false
            result.onSuccess { pending ->
                _pendingInstall.value = pending
                appendLog("", LogLevel.INFO, "Installer", "Parsed '${pending.metadata.name}' v${pending.metadata.version}")
            }.onFailure { err ->
                showToast("Install failed", err.message ?: "Unable to fetch script", isError = true)
                appendLog("", LogLevel.ERROR, "Installer", "Failed to load $url: ${err.message}")
            }
        }
    }

    fun confirmPendingInstall() {
        val pending = _pendingInstall.value ?: return
        viewModelScope.launch {
            val id = repository.saveScriptSource(
                source = pending.sourceCode,
                existingId = pending.existingScriptId,
                enabledOverride = true
            )
            _pendingInstall.value = null
            showToast(
                if (pending.existingScriptId != null) "Script updated" else "Script installed",
                "${pending.metadata.name} v${pending.metadata.version}"
            )
            appendLog("", LogLevel.SCRIPT, pending.metadata.name, "Installed (#$id) and ready to run")
            // If current page matches, reload so user sees it right away
            val curUrl = activeTab.url
            val all = repository.getScriptById(id)
            if (all != null && UserscriptMatcher.matchesScript(all, curUrl)) {
                reloadActiveTab()
            }
        }
    }

    fun dismissPendingInstall() {
        _pendingInstall.value = null
    }

    fun importLocalScriptContent(content: String, fileName: String = "local.user.js") {
        val meta = UserscriptParser.parse(content)
        _pendingInstall.value = PendingScriptInstall(
            sourceUrl = fileName,
            sourceCode = content,
            metadata = meta
        )
    }

    fun onPageStarted(tabId: String, url: String) {
        _menuCommandsByTab.update { it - tabId }
        _activeScriptIdsByTab.update { it - tabId }
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    it.copy(
                        url = url,
                        isLoading = true,
                        progress = 15,
                        isSecure = url.startsWith("https://", ignoreCase = true),
                        lastError = null
                    )
                } else it
            }
        }
        injectScriptsForPhase(tabId, url, setOf(RunAt.DOCUMENT_START, RunAt.DOCUMENT_BODY))
    }

    fun onPageProgress(tabId: String, progress: Int) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(progress = progress, isLoading = progress < 100) else it
            }
        }
    }

    fun onPageTitle(tabId: String, title: String) {
        if (title.isBlank()) return
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(title = title) else it }
        }
    }

    fun onPageHistoryChanged(tabId: String, canGoBack: Boolean, canGoForward: Boolean) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(canGoBack = canGoBack, canGoForward = canGoForward) else it
            }
        }
    }

    fun onPageFinished(tabId: String, url: String, title: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId }
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    it.copy(
                        url = url,
                        title = title.ifBlank { it.title },
                        isLoading = false,
                        progress = 100,
                        isSecure = url.startsWith("https://", ignoreCase = true)
                    )
                } else it
            }
        }

        if (tab != null && !tab.isIncognito) {
            viewModelScope.launch { repository.recordHistory(title.ifBlank { url }, url) }
        }

        injectScriptsForPhase(tabId, url, setOf(RunAt.DOCUMENT_START, RunAt.DOCUMENT_BODY, RunAt.DOCUMENT_END, RunAt.DOCUMENT_IDLE))
    }

    fun onPageError(tabId: String, description: String) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(isLoading = false, lastError = description) else it }
        }
    }

    private fun injectScriptsForPhase(tabId: String, url: String, allowedPhases: Set<RunAt>) {
        if (!settings.value.scriptsEnabled) return
        val currentScripts = scripts.value
        val matching = currentScripts.filter { script ->
            script.enabled &&
                UserscriptMatcher.matchesScript(script, url) &&
                RunAt.fromHeader(script.runAt) in allowedPhases
        }

        viewModelScope.launch {
            // Always inject bootstrap first so console capture & GM bridge helpers exist
            _webViewCommands.emit(
                WebViewCommand.EvaluateJs(tabId, UserscriptInjector.buildRuntimeBootstrapJs(tabId))
            )

            matching.forEach { script ->
                val storageMap = repository.getStorageMap(script.id)
                val requiredLibs = script.requires.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .mapNotNull { repository.getCachedRequire(it) }
                val wrapped = UserscriptInjector.wrapUserscript(
                    script = script,
                    storageSnapshot = storageMap,
                    tabId = tabId,
                    requiredLibraries = requiredLibs,
                    allowDuplicateExecution = false
                )
                _webViewCommands.emit(WebViewCommand.EvaluateJs(tabId, wrapped))
            }
        }
    }

    fun runScriptManuallyOnActiveTab(script: UserscriptEntity) {
        val tab = activeTab
        if (tab.isHome) {
            showToast("Open a website first", "Cannot run userscripts on the Start Page", isError = true)
            return
        }
        viewModelScope.launch {
            _webViewCommands.emit(
                WebViewCommand.EvaluateJs(tab.id, UserscriptInjector.buildRuntimeBootstrapJs(tab.id))
            )
            val storageMap = repository.getStorageMap(script.id)
            val requiredLibs = script.requires.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { repository.getCachedRequire(it) }
            val wrapped = UserscriptInjector.wrapUserscript(
                script = script,
                storageSnapshot = storageMap,
                tabId = tab.id,
                requiredLibraries = requiredLibs,
                allowDuplicateExecution = true
            )
            _webViewCommands.emit(WebViewCommand.EvaluateJs(tab.id, wrapped))
            showToast("Executed", script.name)
            goHomeScreen()
        }
    }

    fun dispatchMenuCommand(command: MenuCommand) {
        viewModelScope.launch {
            _webViewCommands.emit(
                WebViewCommand.EvaluateJs(
                    command.tabId,
                    "window.__swDispatchMenuCommand && window.__swDispatchMenuCommand(${org.json.JSONObject.quote(command.id)});"
                )
            )
        }
    }

    fun matchingScriptsForUrl(url: String): List<UserscriptEntity> {
        return scripts.value.filter { UserscriptMatcher.matchesScript(it, url) }
    }

    fun toggleScriptEnabled(scriptId: Long, enabled: Boolean) {
        viewModelScope.launch {
            repository.setScriptEnabled(scriptId, enabled)
            if (enabled) {
                val s = repository.getScriptById(scriptId)
                if (s != null) repository.cacheRequiresForScript(s.sourceCode)
            }
        }
    }

    fun saveScript(source: String, existingId: Long?, onSaved: (Long) -> Unit) {
        viewModelScope.launch {
            val id = repository.saveScriptSource(source, existingId)
            repository.cacheRequiresForScript(source)
            val meta = UserscriptParser.parse(source)
            showToast("Saved", meta.name)
            onSaved(id)
        }
    }

    fun duplicateScript(script: UserscriptEntity) {
        viewModelScope.launch {
            repository.duplicateScript(script)
            showToast("Duplicated", script.name)
        }
    }

    fun deleteScript(scriptId: Long) {
        viewModelScope.launch {
            repository.deleteScript(scriptId)
            showToast("Deleted", "Userscript removed")
        }
    }

    fun checkScriptUpdate(script: UserscriptEntity) {
        val url = script.downloadUrl.ifBlank { script.updateUrl }
        if (url.isBlank()) {
            showToast("No update URL", "Add @updateURL or @downloadURL to this script", isError = true)
            return
        }
        interceptUserscriptInstall(url)
    }

    fun observeScriptStorage(scriptId: Long) = repository.observeStorageForScript(scriptId)

    fun setScriptStorageValue(scriptId: Long, key: String, value: String) {
        viewModelScope.launch { repository.setStorageValue(scriptId, key, value) }
    }

    fun deleteScriptStorageValue(scriptId: Long, key: String) {
        viewModelScope.launch { repository.deleteStorageValue(scriptId, key) }
    }

    fun reloadActiveTab() {
        val tab = activeTab
        if (!tab.isHome) {
            viewModelScope.launch { _webViewCommands.emit(WebViewCommand.Reload(tab.id)) }
        }
    }

    fun stopActiveTab() {
        viewModelScope.launch { _webViewCommands.emit(WebViewCommand.Stop(activeTab.id)) }
    }

    fun goBackActiveTab() {
        viewModelScope.launch { _webViewCommands.emit(WebViewCommand.GoBack(activeTab.id)) }
    }

    fun goForwardActiveTab() {
        viewModelScope.launch { _webViewCommands.emit(WebViewCommand.GoForward(activeTab.id)) }
    }

    fun navigateActiveTabHome() {
        val tabId = activeTab.id
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(url = HOME_URL, title = "New Tab", isLoading = false, progress = 0, lastError = null)
                else it
            }
        }
    }

    fun toggleDesktopModeForActiveTab() {
        val tab = activeTab
        val next = !tab.isDesktopMode
        _tabs.update { list -> list.map { if (it.id == tab.id) it.copy(isDesktopMode = next) else it } }
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.SetDesktopMode(tab.id, next))
        }
        showToast(if (next) "Desktop site" else "Mobile site", "Reloading tab")
    }

    fun toggleBookmarkActiveTab() {
        val tab = activeTab
        if (tab.isHome) return
        viewModelScope.launch {
            val added = repository.toggleBookmark(tab.title, tab.url)
            showToast(if (added) "Bookmarked" else "Bookmark removed", tab.title)
        }
    }

    fun addBookmark(title: String, url: String) {
        viewModelScope.launch {
            repository.addBookmark(title, url)
            showToast("Bookmark added", title)
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { repository.deleteBookmark(id) }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repository.deleteHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            showToast("History cleared", "All browsing history removed")
        }
    }

    fun clearBrowserCacheAndCookies() {
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.ClearAllCaches)
            withContext(Dispatchers.Main) {
                runCatching {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                }
            }
            showToast("Data cleared", "Cookies, cache, and site storage cleared")
        }
    }

    fun evaluateReplExpression(expression: String) {
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return
        val tab = activeTab
        appendLog(tab.id, LogLevel.INFO, "REPL >", trimmed)
        if (tab.isHome) {
            appendLog(tab.id, LogLevel.WARN, "REPL", "Open a web page first to evaluate JavaScript.")
            return
        }
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.TriggerRepl(tab.id, trimmed))
        }
    }

    fun appendLog(tabId: String, level: LogLevel, source: String, message: String) {
        val entry = ConsoleLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestamp = System.currentTimeMillis(),
            level = level,
            source = source,
            message = message,
            tabId = tabId
        )
        _consoleLogs.update { list -> (list + entry).takeLast(400) }
    }

    fun clearConsoleLogs() {
        _consoleLogs.value = emptyList()
    }

    fun startFindInPage() {
        _findState.value = FindInPageState(active = true)
    }

    fun updateFindQuery(query: String) {
        _findState.update { it.copy(query = query) }
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.FindAllAsync(activeTab.id, query))
        }
    }

    fun findNext(forward: Boolean) {
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.FindNext(activeTab.id, forward))
        }
    }

    fun onFindResults(activeOrdinal: Int, count: Int) {
        _findState.update {
            it.copy(
                activeMatch = if (count > 0) activeOrdinal + 1 else 0,
                totalMatches = count
            )
        }
    }

    fun closeFindInPage() {
        _findState.value = FindInPageState(active = false)
        viewModelScope.launch {
            _webViewCommands.emit(WebViewCommand.ClearMatches(activeTab.id))
        }
    }

    fun setScriptsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setScriptsEnabled(enabled)
            showToast(if (enabled) "Userscripts enabled" else "Userscripts paused", "Reload page to apply")
        }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { settingsStore.setSearchEngine(engine) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun setDesktopModeDefault(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setDesktopModeDefault(enabled) }
    }

    fun setJavaScriptEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setJavaScriptEnabled(enabled) }
    }

    fun setBlockPopups(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setBlockPopups(enabled) }
    }

    fun setAllowMixedContent(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAllowMixedContent(enabled) }
    }

    suspend fun getBackupJson(): String = repository.buildBackupJson(scripts.value)

    fun showToast(title: String, message: String, isError: Boolean = false) {
        _toast.value = ScriptToast(title = title, message = message, isError = isError)
    }

    fun dismissToast() {
        _toast.value = null
    }

    fun hostOf(url: String): String? {
        if (url.isBlank() || url == HOME_URL) return null
        return runCatching { Uri.parse(url).host }.getOrNull()
    }
}
