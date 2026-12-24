package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.example.userscript.LogLevel
import org.json.JSONObject

private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 ScriptWeb/1.0"
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36 ScriptWeb/1.0"

class WebViewPool(
    private val context: Context,
    private val viewModel: MainViewModel,
    private val onShowFileChooser: (ValueCallback<Array<Uri>>) -> Boolean,
    private val onEnterFullscreen: (View, WebChromeClient.CustomViewCallback) -> Unit,
    private val onExitFullscreen: () -> Unit,
    private val onJsAlertRequest: (title: String, message: String, result: JsResult) -> Unit,
    private val onJsConfirmRequest: (title: String, message: String, result: JsResult) -> Unit
) {
    private val pool = mutableMapOf<String, WebView>()

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreate(tab: BrowserTab): WebView {
        pool[tab.id]?.let { existing ->
            applyLiveSettings(existing, tab)
            return existing
        }

        val webView = WebView(context).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#0E1015"))
            settings.apply {
                javaScriptEnabled = viewModel.settings.value.javaScriptEnabled
                domStorageEnabled = true
                databaseEnabled = true
                javaScriptCanOpenWindowsAutomatically = !viewModel.settings.value.blockPopups
                setSupportMultipleWindows(true)
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                allowFileAccess = false
                allowContentAccess = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = if (viewModel.settings.value.allowMixedContent) {
                    WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                } else {
                    WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                userAgentString = if (tab.isDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                cacheMode = if (tab.isIncognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
            }

            CookieManager.getInstance().setAcceptCookie(!tab.isIncognito)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, !tab.isIncognito)

            addJavascriptInterface(viewModel.bridge, "ScriptWebBridge")

            setFindListener { activeOrdinal, numberOfMatches, _ ->
                viewModel.onFindResults(activeOrdinal, numberOfMatches)
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    val uri = request.url ?: return false
                    val urlStr = uri.toString()
                    val scheme = uri.scheme?.lowercase()

                    if (viewModel.isUserscriptInstallUrl(urlStr)) {
                        viewModel.interceptUserscriptInstall(urlStr)
                        return true
                    }

                    if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "data" || scheme == "blob") {
                        return false
                    }

                    // External app scheme (tel:, mailto:, etc.)
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    viewModel.onPageStarted(tab.id, url)
                    viewModel.onPageHistoryChanged(tab.id, view.canGoBack(), view.canGoForward())
                }

                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    viewModel.onPageFinished(tab.id, url, view.title.orEmpty())
                    viewModel.onPageHistoryChanged(tab.id, view.canGoBack(), view.canGoForward())
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    super.onReceivedError(view, request, error)
                    if (request.isForMainFrame) {
                        viewModel.onPageError(tab.id, error.description?.toString() ?: "Failed to load page")
                    }
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    viewModel.onPageProgress(tab.id, newProgress)
                }

                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (!title.isNullOrBlank()) {
                        viewModel.onPageTitle(tab.id, title)
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    return onShowFileChooser(filePathCallback)
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    onEnterFullscreen(view, callback)
                }

                override fun onHideCustomView() {
                    onExitFullscreen()
                }

                override fun onJsAlert(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult
                ): Boolean {
                    val host = runCatching { Uri.parse(url ?: "").host }.getOrNull() ?: "Page"
                    onJsAlertRequest(host, message.orEmpty(), result)
                    return true
                }

                override fun onJsConfirm(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult
                ): Boolean {
                    val host = runCatching { Uri.parse(url ?: "").host }.getOrNull() ?: "Page"
                    onJsConfirmRequest(host, message.orEmpty(), result)
                    return true
                }

                override fun onJsPrompt(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    defaultValue: String?,
                    result: JsPromptResult
                ): Boolean {
                    result.cancel()
                    return true
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    if (viewModel.settings.value.blockPopups && !isUserGesture) {
                        return false
                    }
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val temp = WebView(context)
                    temp.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            v: WebView,
                            req: WebResourceRequest
                        ): Boolean {
                            val target = req.url?.toString() ?: return true
                            if (viewModel.isUserscriptInstallUrl(target)) {
                                viewModel.interceptUserscriptInstall(target)
                            } else {
                                viewModel.openNewTab(target, makeActive = true)
                            }
                            v.destroy()
                            return true
                        }
                    }
                    transport.webView = temp
                    resultMsg.sendToTarget()
                    return true
                }
            }
        }

        if (!tab.isHome) {
            webView.loadUrl(tab.url)
        }
        pool[tab.id] = webView
        return webView
    }

    private fun applyLiveSettings(webView: WebView, tab: BrowserTab) {
        val prefs = viewModel.settings.value
        webView.settings.javaScriptEnabled = prefs.javaScriptEnabled
        webView.settings.javaScriptCanOpenWindowsAutomatically = !prefs.blockPopups
        webView.settings.mixedContentMode = if (prefs.allowMixedContent) {
            WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        } else {
            WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        val desiredUa = if (tab.isDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
        if (webView.settings.userAgentString != desiredUa) {
            webView.settings.userAgentString = desiredUa
        }
    }

    fun executeCommand(cmd: WebViewCommand) {
        when (cmd) {
            is WebViewCommand.LoadUrl -> {
                pool[cmd.tabId]?.loadUrl(cmd.url)
            }
            is WebViewCommand.Reload -> {
                pool[cmd.tabId]?.reload()
            }
            is WebViewCommand.Stop -> {
                pool[cmd.tabId]?.stopLoading()
            }
            is WebViewCommand.GoBack -> {
                pool[cmd.tabId]?.let { wv ->
                    if (wv.canGoBack()) wv.goBack()
                    else viewModel.navigateActiveTabHome()
                }
            }
            is WebViewCommand.GoForward -> {
                pool[cmd.tabId]?.let { wv -> if (wv.canGoForward()) wv.goForward() }
            }
            is WebViewCommand.EvaluateJs -> {
                pool[cmd.tabId]?.evaluateJavascript(cmd.script, null)
            }
            is WebViewCommand.SetDesktopMode -> {
                pool[cmd.tabId]?.let { wv ->
                    wv.settings.userAgentString = if (cmd.desktop) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                    wv.settings.useWideViewPort = true
                    wv.settings.loadWithOverviewMode = true
                    wv.reload()
                }
            }
            is WebViewCommand.FindAllAsync -> {
                pool[cmd.tabId]?.findAllAsync(cmd.query)
            }
            is WebViewCommand.FindNext -> {
                pool[cmd.tabId]?.findNext(cmd.forward)
            }
            is WebViewCommand.ClearMatches -> {
                pool[cmd.tabId]?.clearMatches()
            }
            is WebViewCommand.DestroyTab -> {
                pool.remove(cmd.tabId)?.let { wv ->
                    wv.stopLoading()
                    wv.removeJavascriptInterface("ScriptWebBridge")
                    wv.destroy()
                }
            }
            is WebViewCommand.ClearAllCaches -> {
                pool.values.forEach { it.clearCache(true) }
            }
            is WebViewCommand.TriggerRepl -> {
                val wv = pool[cmd.tabId] ?: return
                val wrapped = """
                    (function() {
                        try {
                            const r = (0, eval)(${JSONObject.quote(cmd.expression)});
                            if (r === undefined) return 'undefined';
                            if (typeof r === 'string') return r;
                            return JSON.stringify(r, null, 2);
                        } catch (e) {
                            return 'ERROR: ' + e.message;
                        }
                    })();
                """.trimIndent()
                wv.evaluateJavascript(wrapped) { rawResult ->
                    val decoded = runCatching {
                        if (rawResult == null || rawResult == "null") "null"
                        else JSONObject("{\"v\":$rawResult}").optString("v", rawResult)
                    }.getOrDefault(rawResult ?: "undefined")
                    val level = if (decoded.startsWith("ERROR:")) LogLevel.ERROR else LogLevel.LOG
                    viewModel.appendLog(cmd.tabId, level, "REPL ←", decoded)
                }
            }
        }
    }

    fun destroyAll() {
        pool.values.forEach { wv ->
            runCatching {
                wv.stopLoading()
                wv.removeJavascriptInterface("ScriptWebBridge")
                wv.destroy()
            }
        }
        pool.clear()
    }
}
