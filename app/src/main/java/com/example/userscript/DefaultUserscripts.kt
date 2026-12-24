package com.example.userscript

import com.example.data.UserscriptEntity

object DefaultUserscripts {

    fun buildDefaults(): List<UserscriptEntity> {
        val now = System.currentTimeMillis()
        val rawScripts = listOf(
            RawDefault(
                enabled = true,
                code = EXAMPLE_CUSTOMIZER
            ),
            RawDefault(
                enabled = true,
                code = READING_PROGRESS_AND_TOP
            ),
            RawDefault(
                enabled = true,
                code = VIDEO_SPEED_CONTROLLER
            ),
            RawDefault(
                enabled = true,
                code = COOKIE_BANNER_HIDER
            ),
            RawDefault(
                enabled = true,
                code = JSON_PRETTY_VIEWER
            ),
            RawDefault(
                enabled = true,
                code = TEXT_INSPECTOR_MENU
            ),
            RawDefault(
                enabled = false,
                code = UNIVERSAL_DARK_MODE
            ),
            RawDefault(
                enabled = false,
                code = COPY_UNLOCK
            )
        )

        return rawScripts.mapIndexed { idx, raw ->
            val meta = UserscriptParser.parse(raw.code)
            UserscriptEntity(
                name = meta.name,
                namespace = meta.namespace,
                version = meta.version,
                description = meta.description,
                author = meta.author,
                matchPatterns = meta.allIncludeRules.joinToString("\n"),
                excludePatterns = meta.excludes.joinToString("\n"),
                runAt = meta.runAt.headerValue,
                grants = meta.grants.joinToString("\n"),
                requires = meta.requires.joinToString("\n"),
                sourceCode = raw.code,
                enabled = raw.enabled,
                updateUrl = meta.updateUrl,
                downloadUrl = meta.downloadUrl,
                homepageUrl = meta.homepageUrl,
                noFrames = meta.noFrames,
                createdAt = now - ((rawScripts.size - idx) * 1000L),
                updatedAt = now - ((rawScripts.size - idx) * 1000L)
            )
        }
    }

    private data class RawDefault(val enabled: Boolean, val code: String)

    private val EXAMPLE_CUSTOMIZER = """
// ==UserScript==
// @name         ScriptWeb Live Demo Badge
// @namespace    https://scriptweb.local/
// @version      1.0.0
// @description  Shows a live interactive userscript badge and visit counter on example.com
// @author       ScriptWeb
// @match        *://example.com/*
// @match        *://www.example.com/*
// @run-at       document-end
// @grant        GM_addStyle
// @grant        GM_getValue
// @grant        GM_setValue
// @grant        GM_registerMenuCommand
// ==/UserScript==

(function() {
    'use strict';
    const visits = (Number(GM_getValue('visit_count', 0)) || 0) + 1;
    GM_setValue('visit_count', visits);

    GM_addStyle(`
        body {
            background: #0E1015 !important;
            color: #F2F5FA !important;
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif !important;
        }
        div {
            background: #161A23 !important;
            border: 1px solid #10D69A !important;
            box-shadow: 0 18px 42px rgba(16, 214, 154, 0.14) !important;
            color: #E7ECF5 !important;
            border-radius: 16px !important;
        }
        a { color: #10D69A !important; }
        .sw-demo-pill {
            display: inline-flex;
            align-items: center;
            gap: 8px;
            margin-bottom: 14px;
            padding: 6px 12px;
            border-radius: 999px;
            background: rgba(16, 214, 154, 0.15);
            border: 1px solid #10D69A;
            color: #10D69A;
            font-size: 12px;
            font-weight: 700;
            letter-spacing: 0.4px;
        }
    `);

    const box = document.querySelector('div');
    if (box && !document.querySelector('.sw-demo-pill')) {
        const pill = document.createElement('span');
        pill.className = 'sw-demo-pill';
        pill.textContent = 'USERSCRIPT ACTIVE • VISIT #' + visits;
        box.prepend(pill);
    }

    GM_registerMenuCommand('Reset Visit Counter', () => {
        GM_setValue('visit_count', 0);
        location.reload();
    });

    console.log('Demo badge injected. Total visits:', visits);
})();
    """.trimIndent()

    private val READING_PROGRESS_AND_TOP = """
// ==UserScript==
// @name         Reading Progress & Top Button
// @namespace    https://scriptweb.local/
// @version      1.1.0
// @description  Adds a slim mint reading progress bar and a quick scroll-to-top pill on long pages
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-end
// @grant        GM_addStyle
// ==/UserScript==

(function() {
    'use strict';
    if (window.top !== window.self) return;

    GM_addStyle(`
        #sw-read-bar {
            position: fixed;
            top: 0;
            left: 0;
            height: 3px;
            width: 0%;
            background: linear-gradient(90deg, #10D69A, #38BDF8);
            z-index: 2147483646;
            pointer-events: none;
            transition: width 80ms linear;
        }
        #sw-top-btn {
            position: fixed;
            right: 16px;
            bottom: 24px;
            width: 40px;
            height: 40px;
            border-radius: 20px;
            border: 1px solid rgba(16, 214, 154, 0.55);
            background: rgba(14, 16, 21, 0.88);
            color: #10D69A;
            font-size: 18px;
            font-weight: bold;
            display: none;
            align-items: center;
            justify-content: center;
            z-index: 2147483645;
            box-shadow: 0 6px 18px rgba(0, 0, 0, 0.35);
            cursor: pointer;
        }
    `);

    const bar = document.createElement('div');
    bar.id = 'sw-read-bar';
    document.documentElement.appendChild(bar);

    const btn = document.createElement('button');
    btn.id = 'sw-top-btn';
    btn.textContent = '↑';
    btn.title = 'Scroll to top';
    btn.addEventListener('click', () => window.scrollTo({ top: 0, behavior: 'smooth' }));
    document.documentElement.appendChild(btn);

    function update() {
        const doc = document.documentElement;
        const max = doc.scrollHeight - window.innerHeight;
        if (max <= 250) {
            bar.style.width = '0%';
            btn.style.display = 'none';
            return;
        }
        const pct = Math.min(100, Math.max(0, (window.scrollY / max) * 100));
        bar.style.width = pct.toFixed(1) + '%';
        btn.style.display = window.scrollY > 420 ? 'flex' : 'none';
    }

    window.addEventListener('scroll', update, { passive: true });
    update();
})();
    """.trimIndent()

    private val VIDEO_SPEED_CONTROLLER = """
// ==UserScript==
// @name         HTML5 Video Speed Controller
// @namespace    https://scriptweb.local/
// @version      1.2.0
// @description  Floating speed control pill (0.5x to 3x) automatically added to HTML5 videos
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-end
// @grant        GM_addStyle
// @grant        GM_getValue
// @grant        GM_setValue
// ==/UserScript==

(function() {
    'use strict';
    const speeds = [0.75, 1, 1.25, 1.5, 2, 2.5, 3];
    let currentSpeed = Number(GM_getValue('preferred_speed', 1)) || 1;

    function attach(video) {
        if (!video || video.dataset.swSpeedBound) return;
        video.dataset.swSpeedBound = '1';
        video.playbackRate = currentSpeed;

        const parent = video.parentElement;
        if (!parent) return;
        if (getComputedStyle(parent).position === 'static') {
            parent.style.position = 'relative';
        }

        const badge = document.createElement('button');
        badge.textContent = currentSpeed + 'x';
        badge.style.cssText = 'position:absolute;top:10px;left:10px;z-index:2147483640;padding:4px 9px;border-radius:12px;border:1px solid rgba(16,214,154,.6);background:rgba(14,16,21,.78);color:#10D69A;font:700 12px monospace;cursor:pointer;';
        badge.addEventListener('click', (e) => {
            e.preventDefault();
            e.stopPropagation();
            const idx = (speeds.indexOf(currentSpeed) + 1) % speeds.length;
            currentSpeed = speeds[idx];
            video.playbackRate = currentSpeed;
            badge.textContent = currentSpeed + 'x';
            GM_setValue('preferred_speed', currentSpeed);
        });
        parent.appendChild(badge);
    }

    function scan() {
        document.querySelectorAll('video').forEach(attach);
    }
    scan();
    const obs = new MutationObserver(scan);
    obs.observe(document.documentElement, { childList: true, subtree: true });
})();
    """.trimIndent()

    private val COOKIE_BANNER_HIDER = """
// ==UserScript==
// @name         Cookie & Consent Banner Hider
// @namespace    https://scriptweb.local/
// @version      1.0.2
// @description  Hides common intrusive cookie consent bars and floating newsletter overlays
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-start
// @grant        GM_addStyle
// ==/UserScript==

(function() {
    'use strict';
    GM_addStyle(`
        #onetrust-banner-sdk,
        #onetrust-consent-sdk,
        #CybotCookiebotDialog,
        .cc-window,
        .cc-banner,
        .cookie-banner,
        .cookie-notice,
        #cookie-banner,
        #cookieNotice,
        #qc-cmp2-container,
        .fc-consent-root,
        [aria-label="cookieconsent"],
        [id*="gdpr-banner"],
        [class*="cookie-consent-banner"] {
            display: none !important;
            visibility: hidden !important;
            pointer-events: none !important;
        }
        body.modal-open-cookie {
            overflow: auto !important;
        }
    `);
})();
    """.trimIndent()

    private val JSON_PRETTY_VIEWER = """
// ==UserScript==
// @name         JSON Pretty Formatter
// @namespace    https://scriptweb.local/
// @version      1.0.0
// @description  Beautifies raw JSON responses in the browser with monospace obsidian syntax colors
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-end
// @grant        GM_addStyle
// ==/UserScript==

(function() {
    'use strict';
    const ct = (document.contentType || '').toLowerCase();
    const pre = document.body && document.body.children.length === 1 && document.body.firstElementChild.tagName === 'PRE'
        ? document.body.firstElementChild
        : null;
    if (!ct.includes('json') && !pre) return;
    const raw = (pre ? pre.textContent : document.body.textContent || '').trim();
    if (!raw || (!raw.startsWith('{') && !raw.startsWith('['))) return;

    try {
        const parsed = JSON.parse(raw);
        const formatted = JSON.stringify(parsed, null, 2);
        const escaped = formatted
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/("(\\u[a-zA-Z0-9]{4}|\\[^u]|[^\\"])*"(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d*)?(?:[eE][+\-]?\d+)?)/g, (m) => {
                let cls = 'num';
                if (/^"/.test(m)) cls = /:$/.test(m) ? 'key' : 'str';
                else if (/true|false/.test(m)) cls = 'bool';
                else if (/null/.test(m)) cls = 'null';
                return '<span class="swj-' + cls + '">' + m + '</span>';
            });

        GM_addStyle(`
            body { background: #0E1015 !important; color: #E2E8F0 !important; margin: 0; padding: 14px; font-family: monospace; font-size: 13px; line-height: 1.5; }
            pre { margin: 0; white-space: pre-wrap; word-break: break-word; }
            .swj-key { color: #7DD3FC; }
            .swj-str { color: #10D69A; }
            .swj-num { color: #F5A623; }
            .swj-bool { color: #C084FC; }
            .swj-null { color: #FF5D6C; }
        `);
        document.body.innerHTML = '<pre>' + escaped + '</pre>';
    } catch (_) {}
})();
    """.trimIndent()

    private val TEXT_INSPECTOR_MENU = """
// ==UserScript==
// @name         Page Stats & Copy Helpers
// @namespace    https://scriptweb.local/
// @version      1.0.0
// @description  Adds handy page actions to the Userscript popup menu (copy Markdown link, word count)
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-idle
// @grant        GM_registerMenuCommand
// @grant        GM_setClipboard
// @grant        GM_notification
// ==/UserScript==

(function() {
    'use strict';
    GM_registerMenuCommand('Copy Markdown Link', () => {
        const md = '[' + (document.title || location.hostname) + '](' + location.href + ')';
        GM_setClipboard(md);
        GM_notification({ title: 'Copied Markdown', text: md });
    });

    GM_registerMenuCommand('Count Page Words', () => {
        const text = (document.body ? document.body.innerText : '').trim();
        const words = text ? text.split(/\s+/).length : 0;
        const mins = Math.max(1, Math.round(words / 220));
        GM_notification({
            title: 'Page Reading Stats',
            text: words.toLocaleString() + ' words • ~' + mins + ' min read'
        });
    });
})();
    """.trimIndent()

    private val UNIVERSAL_DARK_MODE = """
// ==UserScript==
// @name         Universal Dark Mode
// @namespace    https://scriptweb.local/
// @version      1.0.0
// @description  Inverts bright websites into a comfortable low-glare dark mode while keeping photos natural
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-start
// @grant        GM_addStyle
// ==/UserScript==

(function() {
    'use strict';
    GM_addStyle(`
        html {
            filter: invert(0.92) hue-rotate(180deg) !important;
            background: #111 !important;
        }
        img, video, picture, canvas, svg image, [style*="background-image"] {
            filter: invert(1) hue-rotate(180deg) !important;
        }
    `);
})();
    """.trimIndent()

    private val COPY_UNLOCK = """
// ==UserScript==
// @name         Copy & Text Select Unlock
// @namespace    https://scriptweb.local/
// @version      1.0.0
// @description  Re-enables text selection, copying, and context menus on restrictive websites
// @author       ScriptWeb
// @match        *://*/*
// @run-at       document-end
// @grant        GM_addStyle
// ==/UserScript==

(function() {
    'use strict';
    GM_addStyle(`
        *, *::before, *::after {
            user-select: text !important;
            -webkit-user-select: text !important;
        }
    `);
    ['copy', 'cut', 'contextmenu', 'selectstart', 'dragstart'].forEach(evt => {
        window.addEventListener(evt, e => e.stopPropagation(), true);
    });
    console.log('[Copy Unlock] Text selection restored');
})();
    """.trimIndent()
}
