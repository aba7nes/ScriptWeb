package com.example.ui.screens

import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.browser.BrowserTab
import com.example.browser.FindInPageState
import com.example.browser.WebViewPool
import com.example.data.BookmarkEntity
import com.example.data.UserscriptEntity
import com.example.ui.components.BrowserMenuSheet
import com.example.ui.components.PageScriptsPopupSheet
import com.example.ui.components.TabSwitcherSheet
import com.example.userscript.MenuCommand

@Composable
fun BrowserScreen(
    tabs: List<BrowserTab>,
    activeTab: BrowserTab,
    scripts: List<UserscriptEntity>,
    matchingScripts: List<UserscriptEntity>,
    activeScriptIds: Set<Long>,
    menuCommands: List<MenuCommand>,
    bookmarks: List<BookmarkEntity>,
    scriptsEnabled: Boolean,
    findState: FindInPageState,
    webViewPool: WebViewPool,
    onSubmitOmnibox: (String) -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onGoHome: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onDuplicateTab: (String) -> Unit,
    onNewTab: (Boolean) -> Unit,
    onToggleEngine: (Boolean) -> Unit,
    onToggleScript: (Long, Boolean) -> Unit,
    onRunScriptNow: (UserscriptEntity) -> Unit,
    onDispatchMenuCommand: (MenuCommand) -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onStartFind: () -> Unit,
    onUpdateFindQuery: (String) -> Unit,
    onFindNext: (Boolean) -> Unit,
    onCloseFind: () -> Unit,
    onOpenDashboard: (Int) -> Unit,
    onOpenEditor: (Long?, String?) -> Unit,
    onOpenConsole: () -> Unit,
    onOpenLibrary: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    hostOf: (String) -> String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var omniboxText by remember { mutableStateOf(if (activeTab.isHome) "" else activeTab.url) }
    var omniboxFocused by remember { mutableStateOf(false) }

    var showScriptsSheet by remember { mutableStateOf(false) }
    var showTabsSheet by remember { mutableStateOf(false) }
    var showMenuSheet by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab.id, activeTab.url, omniboxFocused) {
        if (!omniboxFocused) {
            omniboxText = if (activeTab.isHome) "" else activeTab.url
        }
    }

    // Intercept system back button for WebView history or Find bar
    BackHandler(enabled = findState.active || (!activeTab.isHome && activeTab.canGoBack)) {
        when {
            findState.active -> onCloseFind()
            !activeTab.isHome && activeTab.canGoBack -> onGoBack()
        }
    }

    val isBookmarked = remember(bookmarks, activeTab.url) {
        !activeTab.isHome && bookmarks.any { it.url == activeTab.url }
    }

    val runningOrMatchedCount = if (scriptsEnabled) {
        maxOf(activeScriptIds.size, matchingScripts.count { it.enabled })
    } else 0

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .imePadding()
    ) {
        // Top Omnibox Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Omnibox pill
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = 1.dp,
                                color = if (omniboxFocused) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when {
                                    activeTab.isIncognito -> Icons.Rounded.VisibilityOff
                                    activeTab.isHome -> Icons.Rounded.Search
                                    activeTab.isSecure -> Icons.Rounded.Lock
                                    else -> Icons.Rounded.Public
                                },
                                contentDescription = null,
                                tint = when {
                                    activeTab.isSecure && !activeTab.isHome -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (omniboxText.isEmpty()) {
                                    Text(
                                        text = "Search or enter URL / .user.js",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = omniboxText,
                                    onValueChange = { omniboxText = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Go
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onGo = {
                                            focusManager.clearFocus()
                                            onSubmitOmnibox(omniboxText)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp)
                                        .onFocusChanged { omniboxFocused = it.isFocused }
                                        .testTag("omnibox_input")
                                )
                            }
                            if (omniboxFocused && omniboxText.isNotEmpty()) {
                                IconButton(
                                    onClick = { omniboxText = "" },
                                    modifier = Modifier.testTag("omnibox_clear_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear URL",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else if (!activeTab.isHome) {
                                IconButton(
                                    onClick = { if (activeTab.isLoading) onStop() else onReload() },
                                    modifier = Modifier.testTag("omnibox_reload_btn")
                                ) {
                                    Icon(
                                        imageVector = if (activeTab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                        contentDescription = if (activeTab.isLoading) "Stop loading" else "Reload page",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Tampermonkey-style Userscript Badge Button (48dp touch target)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (scriptsEnabled && runningOrMatchedCount > 0) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                            )
                            .border(
                                1.dp,
                                if (scriptsEnabled && runningOrMatchedCount > 0) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { showScriptsSheet = true }
                            .testTag("toolbar_scripts_badge"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Extension,
                            contentDescription = "Userscripts manager ($runningOrMatchedCount active)",
                            tint = if (scriptsEnabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                        if (scriptsEnabled && runningOrMatchedCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "$runningOrMatchedCount",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }

                // Loading Progress Bar
                if (activeTab.isLoading && !activeTab.isHome) {
                    LinearProgressIndicator(
                        progress = { (activeTab.progress / 100f).coerceIn(0.05f, 1f) },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                // Find in Page bar
                AnimatedVisibility(visible = findState.active) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BasicTextField(
                            value = findState.query,
                            onValueChange = onUpdateFindQuery,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 8.dp)
                        ) { inner ->
                            if (findState.query.isEmpty()) {
                                Text(
                                    "Find in page...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                        Text(
                            text = "${findState.activeMatch}/${findState.totalMatches}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(onClick = { onFindNext(false) }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match")
                        }
                        IconButton(onClick = { onFindNext(true) }) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match")
                        }
                        IconButton(onClick = onCloseFind) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close find")
                        }
                    }
                }
            }
        }

        // Main Content Viewport
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (activeTab.isHome) {
                StartPage(
                    scripts = scripts,
                    bookmarks = bookmarks,
                    scriptsEnabled = scriptsEnabled,
                    isIncognito = activeTab.isIncognito,
                    onNavigate = onSubmitOmnibox,
                    onOpenDashboard = onOpenDashboard,
                    onOpenEditor = { id -> onOpenEditor(id, null) },
                    onOpenConsole = onOpenConsole,
                    onToggleScript = onToggleScript,
                    onToggleEngine = onToggleEngine
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { container ->
                        val webView = webViewPool.getOrCreate(activeTab)
                        val alreadyAttached = container.childCount == 1 && container.getChildAt(0) === webView
                        if (!alreadyAttached) {
                            (webView.parent as? ViewGroup)?.removeView(webView)
                            container.removeAllViews()
                            container.addView(
                                webView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Bottom Navigation Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    IconButton(
                        onClick = onGoBack,
                        enabled = !activeTab.isHome,
                        modifier = Modifier.testTag("nav_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = if (!activeTab.isHome) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }

                    IconButton(
                        onClick = onGoForward,
                        enabled = !activeTab.isHome && activeTab.canGoForward,
                        modifier = Modifier.testTag("nav_forward")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Forward",
                            tint = if (!activeTab.isHome && activeTab.canGoForward) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }

                    IconButton(
                        onClick = onGoHome,
                        modifier = Modifier.testTag("nav_home")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = "Start Page",
                            tint = if (activeTab.isHome) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Tab counter badge button (48dp touch target)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showTabsSheet = true }
                            .testTag("nav_tabs"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .border(
                                    width = 1.8.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = RoundedCornerShape(7.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${tabs.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    IconButton(
                        onClick = { showMenuSheet = true },
                        modifier = Modifier.testTag("nav_menu")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Browser menu",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    if (showScriptsSheet) {
        PageScriptsPopupSheet(
            currentUrl = activeTab.url,
            currentHost = hostOf(activeTab.url),
            scriptsEnabled = scriptsEnabled,
            matchingScripts = matchingScripts,
            activeScriptIds = activeScriptIds,
            menuCommands = menuCommands,
            onToggleEngine = onToggleEngine,
            onToggleScript = onToggleScript,
            onRunScriptNow = onRunScriptNow,
            onEditScript = { id -> onOpenEditor(id, null) },
            onCreateForSite = { host -> onOpenEditor(null, host) },
            onOpenDashboard = { onOpenDashboard(0) },
            onOpenConsole = onOpenConsole,
            onDispatchMenuCommand = onDispatchMenuCommand,
            onReloadPage = onReload,
            onDismiss = { showScriptsSheet = false }
        )
    }

    if (showTabsSheet) {
        TabSwitcherSheet(
            tabs = tabs,
            activeTabId = activeTab.id,
            onSelectTab = onSelectTab,
            onCloseTab = onCloseTab,
            onDuplicateTab = onDuplicateTab,
            onNewTab = onNewTab,
            onDismiss = { showTabsSheet = false }
        )
    }

    if (showMenuSheet) {
        BrowserMenuSheet(
            tab = activeTab,
            isBookmarked = isBookmarked,
            onToggleBookmark = onToggleBookmark,
            onToggleDesktopMode = onToggleDesktopMode,
            onFindInPage = onStartFind,
            onShare = {
                if (!activeTab.isHome) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, activeTab.title)
                        putExtra(Intent.EXTRA_TEXT, activeTab.url)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share URL"))
                }
            },
            onOpenBookmarks = { onOpenLibrary(0) },
            onOpenHistory = { onOpenLibrary(1) },
            onOpenDashboard = { onOpenDashboard(0) },
            onOpenConsole = onOpenConsole,
            onOpenSettings = onOpenSettings,
            onReload = onReload,
            onDismiss = { showMenuSheet = false }
        )
    }
}
