package com.example.userscript

import com.example.data.UserscriptEntity
import org.json.JSONArray
import org.json.JSONObject

object UserscriptInjector {

    /**
     * Generates the console capture & internal GM bridge runtime helper injected once per page.
     */
    fun buildRuntimeBootstrapJs(tabId: String): String {
        val safeTabId = JSONObject.quote(tabId)
        return """
(function() {
    if (window.__swRuntimeInstalled) return;
    window.__swRuntimeInstalled = true;
    const __swTabId = $safeTabId;
    window.__swMenuCallbacks = window.__swMenuCallbacks || {};
    window.__swXhrCallbacks = window.__swXhrCallbacks || {};
    window.__swInjectedIds = window.__swInjectedIds || {};

    function __swFormatArgs(args) {
        return Array.from(args).map(function(a) {
            if (typeof a === 'string') return a;
            if (a instanceof Error) return a.name + ': ' + a.message;
            try { return JSON.stringify(a); } catch (_) { return String(a); }
        }).join(' ');
    }

    ['log', 'info', 'warn', 'error'].forEach(function(lvl) {
        const orig = console[lvl] ? console[lvl].bind(console) : null;
        console[lvl] = function() {
            try {
                if (window.ScriptWebBridge) {
                    window.ScriptWebBridge.logConsole(__swTabId, lvl, 'Page', __swFormatArgs(arguments));
                }
            } catch (_) {}
            if (orig) orig.apply(console, arguments);
        };
    });

    window.addEventListener('error', function(e) {
        try {
            if (window.ScriptWebBridge && e && e.message) {
                window.ScriptWebBridge.logConsole(__swTabId, 'error', 'WindowError', e.message + (e.lineno ? ' (line ' + e.lineno + ')' : ''));
            }
        } catch (_) {}
    });

    window.__swDispatchMenuCommand = function(cmdId) {
        const fn = window.__swMenuCallbacks[cmdId];
        if (typeof fn === 'function') {
            try { fn(); } catch (err) {
                if (window.ScriptWebBridge) {
                    window.ScriptWebBridge.logConsole(__swTabId, 'error', 'MenuCommand', String(err));
                }
            }
        }
    };

    window.__swDispatchXhr = function(reqId, eventType, payloadJson) {
        const cb = window.__swXhrCallbacks[reqId];
        if (!cb) return;
        try {
            const payload = JSON.parse(payloadJson || '{}');
            if (eventType === 'onload' && typeof cb.onload === 'function') cb.onload(payload);
            if (eventType === 'onerror' && typeof cb.onerror === 'function') cb.onerror(payload);
            if (eventType === 'ontimeout' && typeof cb.ontimeout === 'function') cb.ontimeout(payload);
        } catch (err) {
            if (window.ScriptWebBridge) {
                window.ScriptWebBridge.logConsole(__swTabId, 'error', 'GM_xhr', String(err));
            }
        } finally {
            delete window.__swXhrCallbacks[reqId];
        }
    };
})();
        """.trimIndent()
    }

    /**
     * Wraps an individual userscript with isolated GM_* & GM.* APIs, preloaded storage snapshot,
     * optional @require libraries, and deduplication per navigation.
     */
    fun wrapUserscript(
        script: UserscriptEntity,
        storageSnapshot: Map<String, String>,
        tabId: String,
        requiredLibraries: List<String>,
        allowDuplicateExecution: Boolean = false
    ): String {
        val storageJson = JSONObject(storageSnapshot).toString()
        val grantsArray = JSONArray(script.grants.lines().map { it.trim() }.filter { it.isNotEmpty() }).toString()
        val matchesArray = JSONArray(script.matchPatterns.lines().map { it.trim() }.filter { it.isNotEmpty() }).toString()
        val excludesArray = JSONArray(script.excludePatterns.lines().map { it.trim() }.filter { it.isNotEmpty() }).toString()

        val gmInfoJson = JSONObject().apply {
            put("scriptHandler", "ScriptWeb")
            put("version", "1.0.0")
            put("script", JSONObject().apply {
                put("name", script.name)
                put("namespace", script.namespace)
                put("version", script.version)
                put("description", script.description)
                put("author", script.author)
                put("run-at", script.runAt)
                put("matches", JSONArray(matchesArray))
                put("excludes", JSONArray(excludesArray))
                put("grants", JSONArray(grantsArray))
            })
        }.toString()

        val safeTabId = JSONObject.quote(tabId)
        val safeScriptName = JSONObject.quote(script.name)
        val libsCombined = requiredLibraries.joinToString("\n;\n")
        val dedupeCheck = if (allowDuplicateExecution) {
            ""
        } else {
            "if (window.__swInjectedIds && window.__swInjectedIds[${script.id}]) return;\n" +
                "window.__swInjectedIds = window.__swInjectedIds || {};\n" +
                "window.__swInjectedIds[${script.id}] = true;"
        }

        return """
(function() {
    $dedupeCheck
    const __swId = ${script.id};
    const __swName = $safeScriptName;
    const __swTabId = $safeTabId;
    const __swStore = $storageJson;
    const GM_info = $gmInfoJson;
    const unsafeWindow = window;

    function GM_getValue(key, defaultValue) {
        if (Object.prototype.hasOwnProperty.call(__swStore, key)) {
            const raw = __swStore[key];
            try { return JSON.parse(raw); } catch (_) { return raw; }
        }
        return defaultValue;
    }

    function GM_setValue(key, value) {
        const serialized = typeof value === 'string' ? JSON.stringify(value) : JSON.stringify(value);
        __swStore[key] = serialized;
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmSetValue(__swId, String(key), String(serialized));
        }
    }

    function GM_deleteValue(key) {
        delete __swStore[key];
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmDeleteValue(__swId, String(key));
        }
    }

    function GM_listValues() {
        return Object.keys(__swStore);
    }

    function GM_addStyle(css) {
        try {
            const style = document.createElement('style');
            style.setAttribute('data-scriptweb-id', String(__swId));
            style.textContent = String(css || '');
            (document.head || document.documentElement).appendChild(style);
            return style;
        } catch (err) {
            console.error('[' + __swName + '] GM_addStyle error:', err);
            return null;
        }
    }

    function GM_setClipboard(text) {
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmSetClipboard(String(text || ''));
        }
    }

    function GM_notification(arg1, arg2, arg3, arg4) {
        let title = __swName;
        let text = '';
        if (typeof arg1 === 'object' && arg1 !== null) {
            title = arg1.title || __swName;
            text = arg1.text || '';
        } else {
            text = String(arg1 || '');
            if (typeof arg2 === 'string') title = arg2;
        }
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmNotification(String(title), String(text));
        }
    }

    function GM_openInTab(url, options) {
        const active = (typeof options === 'boolean') ? !options : !(options && options.active === false);
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmOpenInTab(String(url || ''), active);
        }
    }

    function GM_registerMenuCommand(label, callback) {
        const cmdId = 'sw_cmd_' + __swId + '_' + Math.random().toString(36).slice(2, 9);
        window.__swMenuCallbacks = window.__swMenuCallbacks || {};
        window.__swMenuCallbacks[cmdId] = callback;
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmRegisterMenuCommand(__swTabId, __swId, __swName, cmdId, String(label || 'Action'));
        }
        return cmdId;
    }

    function GM_log() {
        const msg = Array.from(arguments).map(function(a) {
            if (typeof a === 'string') return a;
            try { return JSON.stringify(a); } catch (_) { return String(a); }
        }).join(' ');
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.logConsole(__swTabId, 'script', __swName, msg);
        }
    }

    function GM_xmlhttpRequest(details) {
        if (!details || !details.url) return;
        const reqId = 'sw_xhr_' + Math.random().toString(36).slice(2, 11);
        window.__swXhrCallbacks = window.__swXhrCallbacks || {};
        window.__swXhrCallbacks[reqId] = {
            onload: details.onload,
            onerror: details.onerror,
            ontimeout: details.ontimeout
        };
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.gmXmlHttpRequest(
                __swTabId,
                reqId,
                __swName,
                String(details.method || 'GET'),
                String(details.url),
                JSON.stringify(details.headers || {}),
                details.data != null ? String(details.data) : ''
            );
        }
        return { abort: function() { delete window.__swXhrCallbacks[reqId]; } };
    }

    const GM = {
        info: GM_info,
        getValue: function(k, d) { return Promise.resolve(GM_getValue(k, d)); },
        setValue: function(k, v) { GM_setValue(k, v); return Promise.resolve(); },
        deleteValue: function(k) { GM_deleteValue(k); return Promise.resolve(); },
        listValues: function() { return Promise.resolve(GM_listValues()); },
        addStyle: function(css) { return Promise.resolve(GM_addStyle(css)); },
        setClipboard: function(t) { GM_setClipboard(t); return Promise.resolve(); },
        notification: function(a, b) { GM_notification(a, b); return Promise.resolve(); },
        openInTab: function(u, o) { GM_openInTab(u, o); return Promise.resolve(); },
        registerMenuCommand: function(l, cb) { return Promise.resolve(GM_registerMenuCommand(l, cb)); },
        xmlHttpRequest: function(details) {
            return new Promise(function(resolve, reject) {
                GM_xmlhttpRequest(Object.assign({}, details, {
                    onload: function(res) { if (details.onload) details.onload(res); resolve(res); },
                    onerror: function(err) { if (details.onerror) details.onerror(err); reject(err); }
                }));
            });
        }
    };

    try {
        $libsCombined
        ;
        ${script.sourceCode}
        ;
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.onScriptExecuted(__swTabId, __swId, __swName);
        }
    } catch (err) {
        if (window.ScriptWebBridge) {
            window.ScriptWebBridge.logConsole(__swTabId, 'error', __swName, (err && err.stack) ? err.stack : String(err));
        }
    }
})();
        """.trimIndent()
    }
}
