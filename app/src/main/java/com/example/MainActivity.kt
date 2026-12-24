package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.AppScreen
import com.example.browser.MainViewModel
import com.example.browser.WebViewPool
import com.example.ui.components.InstallConfirmationDialog
import com.example.ui.components.ScriptToastBanner
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.ConsoleScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ScriptEditorScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ScriptWebTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreenViewState = mutableStateOf<View?>(null)
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private data class JsDialogRequest(
        val title: String,
        val message: String,
        val isConfirm: Boolean,
        val result: JsResult
    )

    private var jsDialogState = mutableStateOf<JsDialogRequest?>(null)

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        filePathCallback?.onReceiveValue(uris.toTypedArray())
        filePathCallback = null
    }

    private lateinit var webViewPool: WebViewPool

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        webViewPool = WebViewPool(
            context = this,
            viewModel = viewModel,
            onShowFileChooser = { callback ->
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                runCatching { fileChooserLauncher.launch(arrayOf("*/*")) }
                    .onFailure {
                        filePathCallback?.onReceiveValue(null)
                        filePathCallback = null
                    }
                    .isSuccess
            },
            onEnterFullscreen = { view, callback ->
                fullscreenCallback?.onCustomViewHidden()
                fullscreenViewState.value = view
                fullscreenCallback = callback
            },
            onExitFullscreen = {
                fullscreenViewState.value = null
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
            },
            onJsAlertRequest = { title, message, result ->
                jsDialogState.value = JsDialogRequest(title, message, false, result)
            },
            onJsConfirmRequest = { title, message, result ->
                jsDialogState.value = JsDialogRequest(title, message, true, result)
            }
        )

        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            ScriptWebTheme(themeMode = settings.themeMode) {
                ScriptWebApp(
                    viewModel = viewModel,
                    webViewPool = webViewPool,
                    fullscreenView = fullscreenViewState.value,
                    jsDialog = jsDialogState.value,
                    onDismissJsDialog = { jsDialogState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("http://", ignoreCase = true) || data.startsWith("https://", ignoreCase = true)) {
            if (viewModel.isUserscriptInstallUrl(data)) {
                viewModel.interceptUserscriptInstall(data)
            } else {
                viewModel.openNewTab(url = data, makeActive = true)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        filePathCallback?.onReceiveValue(null)
        jsDialogState.value?.result?.cancel()
        webViewPool.destroyAll()
    }

    @Composable
    private fun ScriptWebApp(
        viewModel: MainViewModel,
        webViewPool: WebViewPool,
        fullscreenView: View?,
        jsDialog: JsDialogRequest?,
        onDismissJsDialog: () -> Unit
    ) {
        val tabs by viewModel.tabs.collectAsStateWithLifecycle()
        val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
        val screenStack by viewModel.screenStack.collectAsStateWithLifecycle()
        val scripts by viewModel.scripts.collectAsStateWithLifecycle()
        val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
        val history by viewModel.history.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val consoleLogs by viewModel.consoleLogs.collectAsStateWithLifecycle()
        val menuCommandsByTab by viewModel.menuCommandsByTab.collectAsStateWithLifecycle()
        val activeScriptIdsByTab by viewModel.activeScriptIdsByTab.collectAsStateWithLifecycle()
        val pendingInstall by viewModel.pendingInstall.collectAsStateWithLifecycle()
        val isInstalling by viewModel.isInstalling.collectAsStateWithLifecycle()
        val toast by viewModel.toast.collectAsStateWithLifecycle()
        val findState by viewModel.findState.collectAsStateWithLifecycle()

        val activeTab = remember(tabs, activeTabId) {
            tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
        }
        val matchingScripts = remember(scripts, activeTab.url) {
            viewModel.matchingScriptsForUrl(activeTab.url)
        }
        val activeScriptIds = activeScriptIdsByTab[activeTab.id].orEmpty()
        val menuCommands = menuCommandsByTab[activeTab.id].orEmpty()
        val currentScreen = screenStack.lastOrNull() ?: AppScreen.Browser

        LaunchedEffect(webViewPool) {
            viewModel.webViewCommands.collect { cmd ->
                webViewPool.executeCommand(cmd)
            }
        }

        // Auto-dismiss script notification toasts
        LaunchedEffect(toast?.id) {
            if (toast != null) {
                delay(3200)
                viewModel.dismissToast()
            }
        }

        DisposableEffect(Unit) {
            onDispose { }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when (currentScreen) {
                is AppScreen.Browser -> {
                    BrowserScreen(
                        tabs = tabs,
                        activeTab = activeTab,
                        scripts = scripts,
                        matchingScripts = matchingScripts,
                        activeScriptIds = activeScriptIds,
                        menuCommands = menuCommands,
                        bookmarks = bookmarks,
                        scriptsEnabled = settings.scriptsEnabled,
                        findState = findState,
                        webViewPool = webViewPool,
                        onSubmitOmnibox = { viewModel.submitOmnibox(it) },
                        onGoBack = { viewModel.goBackActiveTab() },
                        onGoForward = { viewModel.goForwardActiveTab() },
                        onGoHome = { viewModel.navigateActiveTabHome() },
                        onReload = { viewModel.reloadActiveTab() },
                        onStop = { viewModel.stopActiveTab() },
                        onSelectTab = { viewModel.selectTab(it) },
                        onCloseTab = { viewModel.closeTab(it) },
                        onDuplicateTab = { viewModel.duplicateTab(it) },
                        onNewTab = { incognito -> viewModel.openNewTab(incognito = incognito) },
                        onToggleEngine = { viewModel.setScriptsEnabled(it) },
                        onToggleScript = { id, enabled -> viewModel.toggleScriptEnabled(id, enabled) },
                        onRunScriptNow = { viewModel.runScriptManuallyOnActiveTab(it) },
                        onDispatchMenuCommand = { viewModel.dispatchMenuCommand(it) },
                        onToggleBookmark = { viewModel.toggleBookmarkActiveTab() },
                        onToggleDesktopMode = { viewModel.toggleDesktopModeForActiveTab() },
                        onStartFind = { viewModel.startFindInPage() },
                        onUpdateFindQuery = { viewModel.updateFindQuery(it) },
                        onFindNext = { viewModel.findNext(it) },
                        onCloseFind = { viewModel.closeFindInPage() },
                        onOpenDashboard = { tab -> viewModel.navigateTo(AppScreen.Dashboard(tab)) },
                        onOpenEditor = { id, host -> viewModel.navigateTo(AppScreen.Editor(id, host)) },
                        onOpenConsole = { viewModel.navigateTo(AppScreen.Console) },
                        onOpenLibrary = { tab -> viewModel.navigateTo(AppScreen.Library(tab)) },
                        onOpenSettings = { viewModel.navigateTo(AppScreen.Settings) },
                        hostOf = { viewModel.hostOf(it) }
                    )
                }

                is AppScreen.Dashboard -> {
                    DashboardScreen(
                        initialTab = currentScreen.initialTab,
                        scripts = scripts,
                        currentUrl = activeTab.url,
                        scriptsEnabled = settings.scriptsEnabled,
                        isInstalling = isInstalling,
                        onBack = { viewModel.popScreen() },
                        onToggleEngine = { viewModel.setScriptsEnabled(it) },
                        onToggleScript = { id, enabled -> viewModel.toggleScriptEnabled(id, enabled) },
                        onEditScript = { id -> viewModel.navigateTo(AppScreen.Editor(id, null)) },
                        onRunScriptNow = { viewModel.runScriptManuallyOnActiveTab(it) },
                        onDuplicateScript = { viewModel.duplicateScript(it) },
                        onDeleteScript = { viewModel.deleteScript(it) },
                        onCheckUpdate = { viewModel.checkScriptUpdate(it) },
                        onInstallFromUrl = { url -> viewModel.interceptUserscriptInstall(url) },
                        onImportLocalScript = { content, name -> viewModel.importLocalScriptContent(content, name) },
                        onBrowseStoreUrl = { url -> viewModel.submitOmnibox(url) },
                        getBackupJson = { viewModel.getBackupJson() },
                        onShowToast = { t, m, err -> viewModel.showToast(t, m, err) }
                    )
                }

                is AppScreen.Editor -> {
                    ScriptEditorScreen(
                        scriptId = currentScreen.scriptId,
                        initialHost = currentScreen.initialHost,
                        scripts = scripts,
                        observeStorage = { id -> viewModel.observeScriptStorage(id) },
                        onSave = { code, id, cb -> viewModel.saveScript(code, id, cb) },
                        onRunOnActiveTab = { viewModel.runScriptManuallyOnActiveTab(it) },
                        onSetStorageValue = { id, k, v -> viewModel.setScriptStorageValue(id, k, v) },
                        onDeleteStorageValue = { id, k -> viewModel.deleteScriptStorageValue(id, k) },
                        onBack = { viewModel.popScreen() }
                    )
                }

                is AppScreen.Console -> {
                    ConsoleScreen(
                        logs = consoleLogs,
                        activePageHost = viewModel.hostOf(activeTab.url),
                        onEvaluateRepl = { viewModel.evaluateReplExpression(it) },
                        onClearLogs = { viewModel.clearConsoleLogs() },
                        onShowToast = { t, m, err -> viewModel.showToast(t, m, err) },
                        onBack = { viewModel.popScreen() }
                    )
                }

                is AppScreen.Library -> {
                    LibraryScreen(
                        initialTab = currentScreen.initialTab,
                        bookmarks = bookmarks,
                        history = history,
                        onOpenUrl = { url -> viewModel.submitOmnibox(url) },
                        onAddBookmark = { t, u -> viewModel.addBookmark(t, u) },
                        onDeleteBookmark = { id -> viewModel.deleteBookmark(id) },
                        onDeleteHistory = { id -> viewModel.deleteHistoryItem(id) },
                        onClearHistory = { viewModel.clearHistory() },
                        onBack = { viewModel.popScreen() }
                    )
                }

                is AppScreen.Settings -> {
                    SettingsScreen(
                        settings = settings,
                        onSetScriptsEnabled = { viewModel.setScriptsEnabled(it) },
                        onSetSearchEngine = { viewModel.setSearchEngine(it) },
                        onSetThemeMode = { viewModel.setThemeMode(it) },
                        onSetDesktopModeDefault = { viewModel.setDesktopModeDefault(it) },
                        onSetJsEnabled = { viewModel.setJavaScriptEnabled(it) },
                        onSetBlockPopups = { viewModel.setBlockPopups(it) },
                        onSetAllowMixedContent = { viewModel.setAllowMixedContent(it) },
                        onClearData = { viewModel.clearBrowserCacheAndCookies() },
                        onClearHistory = { viewModel.clearHistory() },
                        getBackupJson = { viewModel.getBackupJson() },
                        onShowToast = { t, m, err -> viewModel.showToast(t, m, err) },
                        onBack = { viewModel.popScreen() }
                    )
                }
            }

            // Fullscreen HTML5 Video Overlay
            if (fullscreenView != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                (fullscreenView.parent as? android.view.ViewGroup)?.removeView(fullscreenView)
                                addView(fullscreenView)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Floating Script / Action Toast Banner
            ScriptToastBanner(
                toast = toast,
                onDismiss = { viewModel.dismissToast() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 68.dp)
            )
        }

        // Auto-Intercepted .user.js Install Confirmation Dialog
        pendingInstall?.let { pending ->
            InstallConfirmationDialog(
                pending = pending,
                onConfirm = { viewModel.confirmPendingInstall() },
                onDismiss = { viewModel.dismissPendingInstall() }
            )
        }

        // JS alert() / confirm() Dialog
        jsDialog?.let { dlg ->
            AlertDialog(
                onDismissRequest = {
                    dlg.result.cancel()
                    onDismissJsDialog()
                },
                title = { Text(dlg.title) },
                text = { Text(dlg.message) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            dlg.result.confirm()
                            onDismissJsDialog()
                        }
                    ) { Text("OK") }
                },
                dismissButton = if (dlg.isConfirm) {
                    {
                        TextButton(
                            onClick = {
                                dlg.result.cancel()
                                onDismissJsDialog()
                            }
                        ) { Text("Cancel") }
                    }
                } else null
            )
        }
    }
}
