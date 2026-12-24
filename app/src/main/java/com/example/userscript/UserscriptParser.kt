package com.example.userscript

object UserscriptParser {

    private val HEADER_REGEX = Regex(
        """//\s*==UserScript==\s*(.*?)\s*//\s*==/UserScript==""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val DIRECTIVE_REGEX = Regex("""^\s*//\s*@([a-zA-Z0-9_-]+)\s+(.*)$""")

    fun parse(source: String): ParsedMetadata {
        val headerMatch = HEADER_REGEX.find(source)
        val warnings = mutableListOf<String>()

        if (headerMatch == null) {
            return ParsedMetadata(
                name = "Untitled Script",
                hasHeaderBlock = false,
                warnings = listOf("Missing // ==UserScript== metadata block")
            )
        }

        val rawHeader = headerMatch.value
        val body = headerMatch.groupValues[1]

        var name = ""
        var namespace = "https://scriptweb.local/"
        var version = "1.0.0"
        var description = ""
        var author = ""
        var runAtRaw: String? = null
        var icon = ""
        var updateUrl = ""
        var downloadUrl = ""
        var homepageUrl = ""
        var noFrames = false

        val matches = mutableListOf<String>()
        val includes = mutableListOf<String>()
        val excludes = mutableListOf<String>()
        val grants = mutableListOf<String>()
        val requires = mutableListOf<String>()

        body.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("// @noframes")) {
                noFrames = true
                return@forEach
            }
            val match = DIRECTIVE_REGEX.find(line) ?: return@forEach
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim()
            if (value.isEmpty()) return@forEach

            when (key) {
                "name" -> if (name.isEmpty()) name = value
                "namespace" -> namespace = value
                "version" -> version = value
                "description" -> if (description.isEmpty()) description = value
                "author" -> author = value
                "match" -> matches.add(value)
                "include" -> includes.add(value)
                "exclude", "exclude-match" -> excludes.add(value)
                "run-at" -> runAtRaw = value
                "grant" -> if (!grants.contains(value)) grants.add(value)
                "require" -> if (!requires.contains(value)) requires.add(value)
                "icon", "icon64" -> if (icon.isEmpty()) icon = value
                "updateurl" -> updateUrl = value
                "downloadurl" -> downloadUrl = value
                "homepage", "homepageurl", "website" -> if (homepageUrl.isEmpty()) homepageUrl = value
                "noframes" -> noFrames = true
            }
        }

        if (name.isBlank()) {
            name = "Untitled Script"
            warnings.add("Missing @name directive")
        }
        if (matches.isEmpty() && includes.isEmpty()) {
            warnings.add("No @match or @include rules — script won't auto-run on any site")
        }

        return ParsedMetadata(
            name = name,
            namespace = namespace,
            version = version,
            description = description,
            author = author,
            matches = matches,
            includes = includes,
            excludes = excludes,
            runAt = RunAt.fromHeader(runAtRaw),
            grants = grants,
            requires = requires,
            icon = icon,
            updateUrl = updateUrl,
            downloadUrl = downloadUrl,
            homepageUrl = homepageUrl,
            noFrames = noFrames,
            rawHeader = rawHeader,
            hasHeaderBlock = true,
            warnings = warnings
        )
    }

    fun createTemplate(targetHost: String? = null): String {
        val matchRule = if (!targetHost.isNullOrBlank()) {
            "*://$targetHost/*"
        } else {
            "*://*/*"
        }
        val scriptTitle = if (!targetHost.isNullOrBlank()) {
            "Custom Script for $targetHost"
        } else {
            "New Userscript"
        }
        return """
// ==UserScript==
// @name         $scriptTitle
// @namespace    https://scriptweb.local/
// @version      1.0.0
// @description  Describe what your userscript does
// @author       You
// @match        $matchRule
// @run-at       document-end
// @grant        GM_addStyle
// @grant        GM_getValue
// @grant        GM_setValue
// @grant        GM_registerMenuCommand
// ==/UserScript==

(function() {
    'use strict';

    console.log('[$scriptTitle] Active on', location.href);

    GM_registerMenuCommand('Run quick check', () => {
        const title = document.title || location.hostname;
        alert('ScriptWeb active on: ' + title);
    });
})();
        """.trimIndent()
    }
}
