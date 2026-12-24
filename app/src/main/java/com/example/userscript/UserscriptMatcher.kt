package com.example.userscript

import android.net.Uri
import com.example.data.UserscriptEntity

object UserscriptMatcher {

    fun matchesScript(script: UserscriptEntity, url: String): Boolean {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("scriptweb:")) {
            return false
        }
        val includes = script.matchPatterns.splitLinesClean()
        val excludes = script.excludePatterns.splitLinesClean()
        if (includes.isEmpty()) return false

        val matchedInclude = includes.any { pattern -> matchesRule(pattern, url) }
        if (!matchedInclude) return false

        val matchedExclude = excludes.any { pattern -> matchesRule(pattern, url) }
        return !matchedExclude
    }

    fun matchesRule(rawPattern: String, url: String): Boolean {
        val pattern = rawPattern.trim()
        if (pattern.isEmpty()) return false

        // All URLs wildcard
        if (pattern == "*" || pattern == "<all_urls>" || pattern == "*://*/*") {
            return url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true)
        }

        // Regex rule: /pattern/flags
        if (pattern.length >= 2 && pattern.startsWith("/") && pattern.lastIndexOf("/") > 0) {
            val lastSlash = pattern.lastIndexOf("/")
            val body = pattern.substring(1, lastSlash)
            val flags = pattern.substring(lastSlash + 1)
            val options = mutableSetOf<RegexOption>()
            if (flags.contains("i")) options.add(RegexOption.IGNORE_CASE)
            if (flags.contains("m")) options.add(RegexOption.MULTILINE)
            return runCatching {
                Regex(body, options).containsMatchIn(url)
            }.getOrDefault(false)
        }

        // Chrome/Tampermonkey @match pattern: scheme://host/path
        val schemeSplit = pattern.indexOf("://")
        if (schemeSplit > 0) {
            val parsedUri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
            val urlScheme = parsedUri.scheme?.lowercase() ?: return false
            val urlHost = parsedUri.host?.lowercase() ?: return false
            val urlPathAndQuery = buildString {
                val p = parsedUri.encodedPath
                append(if (p.isNullOrEmpty()) "/" else p)
                val q = parsedUri.encodedQuery
                if (!q.isNullOrEmpty()) append("?$q")
            }

            val patternScheme = pattern.substring(0, schemeSplit).lowercase()
            val rest = pattern.substring(schemeSplit + 3)
            val pathStart = rest.indexOf('/')
            val patternHost = (if (pathStart >= 0) rest.substring(0, pathStart) else rest).lowercase()
            val patternPath = if (pathStart >= 0) rest.substring(pathStart) else "/*"

            val schemeMatches = when (patternScheme) {
                "*" -> urlScheme == "http" || urlScheme == "https"
                else -> urlScheme == patternScheme
            }
            if (!schemeMatches) return false

            val hostMatches = when {
                patternHost == "*" -> true
                patternHost.startsWith("*.") -> {
                    val suffix = patternHost.removePrefix("*.")
                    urlHost == suffix || urlHost.endsWith(".$suffix")
                }
                patternHost.contains("*") -> globToRegex(patternHost).matches(urlHost)
                else -> urlHost == patternHost
            }
            if (!hostMatches) return false

            return globToRegex(patternPath).matches(urlPathAndQuery)
        }

        // Fallback @include glob matching
        return globToRegex(pattern).matches(url)
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        for (ch in glob) {
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '.', '(', ')', '+', '|', '^', '$', '{', '}', '[', ']', '\\' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    private fun String.splitLinesClean(): List<String> =
        lines().map { it.trim() }.filter { it.isNotEmpty() }
}
