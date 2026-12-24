package com.example.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.webkit.JavascriptInterface
import com.example.userscript.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class UserscriptBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient,
    private val onSetValue: (scriptId: Long, key: String, value: String) -> Unit,
    private val onDeleteValue: (scriptId: Long, key: String) -> Unit,
    private val onNotification: (title: String, message: String) -> Unit,
    private val onOpenInTab: (url: String, active: Boolean) -> Unit,
    private val onRegisterMenuCommand: (tabId: String, scriptId: Long, scriptName: String, cmdId: String, label: String) -> Unit,
    private val onLog: (tabId: String, level: LogLevel, source: String, message: String) -> Unit,
    private val onScriptExecuted: (tabId: String, scriptId: Long, scriptName: String) -> Unit,
    private val onEvalJs: (tabId: String, js: String) -> Unit
) {

    @JavascriptInterface
    fun gmSetValue(scriptId: Long, key: String, value: String) {
        onSetValue(scriptId, key, value)
    }

    @JavascriptInterface
    fun gmDeleteValue(scriptId: Long, key: String) {
        onDeleteValue(scriptId, key)
    }

    @JavascriptInterface
    fun gmSetClipboard(text: String) {
        scope.launch(Dispatchers.Main) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("ScriptWeb", text))
            }
        }
    }

    @JavascriptInterface
    fun gmNotification(title: String, text: String) {
        onNotification(title, text)
    }

    @JavascriptInterface
    fun gmOpenInTab(url: String, active: Boolean) {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            onOpenInTab(url, active)
        }
    }

    @JavascriptInterface
    fun gmRegisterMenuCommand(
        tabId: String,
        scriptId: Long,
        scriptName: String,
        cmdId: String,
        label: String
    ) {
        onRegisterMenuCommand(tabId, scriptId, scriptName, cmdId, label)
    }

    @JavascriptInterface
    fun logConsole(tabId: String, level: String, source: String, message: String) {
        val parsedLevel = when (level.lowercase()) {
            "error" -> LogLevel.ERROR
            "warn" -> LogLevel.WARN
            "info" -> LogLevel.INFO
            "script" -> LogLevel.SCRIPT
            else -> LogLevel.LOG
        }
        onLog(tabId, parsedLevel, source, message)
    }

    @JavascriptInterface
    fun onScriptExecuted(tabId: String, scriptId: Long, scriptName: String) {
        onScriptExecuted(tabId, scriptId, scriptName)
    }

    @JavascriptInterface
    fun gmXmlHttpRequest(
        tabId: String,
        reqId: String,
        scriptName: String,
        method: String,
        url: String,
        headersJson: String,
        data: String
    ) {
        val scheme = runCatching { Uri.parse(url).scheme?.lowercase() }.getOrNull()
        if (scheme != "http" && scheme != "https") {
            val errJson = JSONObject().put("error", "Blocked unsupported URL scheme").toString()
            onEvalJs(tabId, "window.__swDispatchXhr(${JSONObject.quote(reqId)}, 'onerror', ${JSONObject.quote(errJson)});")
            return
        }

        scope.launch(Dispatchers.IO) {
            try {
                val headersBuilder = Headers.Builder()
                var contentType = "text/plain; charset=utf-8"
                runCatching {
                    val obj = JSONObject(headersJson.ifBlank { "{}" })
                    obj.keys().forEach { key ->
                        val v = obj.optString(key, "")
                        if (key.equals("Content-Type", ignoreCase = true) && v.isNotBlank()) {
                            contentType = v
                        }
                        if (v.isNotBlank()) {
                            headersBuilder.add(key, v)
                        }
                    }
                }

                val upperMethod = method.uppercase().ifBlank { "GET" }
                val body = if (upperMethod == "GET" || upperMethod == "HEAD") {
                    null
                } else {
                    data.toRequestBody(contentType.toMediaTypeOrNull())
                }

                val req = Request.Builder()
                    .url(url)
                    .headers(headersBuilder.build())
                    .method(upperMethod, body)
                    .build()

                httpClient.newCall(req).execute().use { res ->
                    val responseText = res.body?.string().orEmpty()
                    val responseHeaders = res.headers.names().joinToString("\r\n") { name ->
                        "$name: ${res.headers.values(name).joinToString(", ")}"
                    }
                    val payload = JSONObject().apply {
                        put("status", res.code)
                        put("statusText", res.message)
                        put("responseText", responseText)
                        put("responseHeaders", responseHeaders)
                        put("finalUrl", res.request.url.toString())
                        put("readyState", 4)
                    }.toString()
                    onLog(tabId, LogLevel.SCRIPT, scriptName, "GM_xhr $upperMethod $url → ${res.code}")
                    onEvalJs(
                        tabId,
                        "window.__swDispatchXhr(${JSONObject.quote(reqId)}, 'onload', ${JSONObject.quote(payload)});"
                    )
                }
            } catch (e: Exception) {
                val errPayload = JSONObject().apply {
                    put("status", 0)
                    put("error", e.message ?: "Request failed")
                }.toString()
                onLog(tabId, LogLevel.ERROR, scriptName, "GM_xhr error: ${e.message}")
                onEvalJs(
                    tabId,
                    "window.__swDispatchXhr(${JSONObject.quote(reqId)}, 'onerror', ${JSONObject.quote(errPayload)});"
                )
            }
        }
    }
}
