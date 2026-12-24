package com.example.userscript

enum class RunAt(val headerValue: String, val badgeLabel: String) {
    DOCUMENT_START("document-start", "START"),
    DOCUMENT_BODY("document-body", "BODY"),
    DOCUMENT_END("document-end", "END"),
    DOCUMENT_IDLE("document-idle", "IDLE"),
    CONTEXT_MENU("context-menu", "MENU");

    companion object {
        fun fromHeader(value: String?): RunAt {
            val normalized = value?.trim()?.lowercase() ?: return DOCUMENT_END
            return entries.firstOrNull { it.headerValue == normalized } ?: DOCUMENT_END
        }
    }
}

data class ParsedMetadata(
    val name: String = "Untitled Script",
    val namespace: String = "https://scriptweb.local/",
    val version: String = "1.0.0",
    val description: String = "",
    val author: String = "",
    val matches: List<String> = emptyList(),
    val includes: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
    val runAt: RunAt = RunAt.DOCUMENT_END,
    val grants: List<String> = emptyList(),
    val requires: List<String> = emptyList(),
    val icon: String = "",
    val updateUrl: String = "",
    val downloadUrl: String = "",
    val homepageUrl: String = "",
    val noFrames: Boolean = false,
    val rawHeader: String = "",
    val hasHeaderBlock: Boolean = false,
    val warnings: List<String> = emptyList()
) {
    val allIncludeRules: List<String>
        get() = matches + includes

    val isPotentiallyPrivileged: Boolean
        get() = grants.any { it.equals("GM_xmlhttpRequest", ignoreCase = true) || it.equals("GM.xmlHttpRequest", ignoreCase = true) }
}

enum class LogLevel {
    LOG, INFO, WARN, ERROR, SCRIPT
}

data class ConsoleLogEntry(
    val id: Long,
    val timestamp: Long,
    val level: LogLevel,
    val source: String,
    val message: String,
    val tabId: String = ""
)

data class MenuCommand(
    val id: String,
    val scriptId: Long,
    val scriptName: String,
    val label: String,
    val tabId: String
)

data class PendingScriptInstall(
    val sourceUrl: String,
    val sourceCode: String,
    val metadata: ParsedMetadata,
    val existingScriptId: Long? = null,
    val requiredLibraries: Map<String, String> = emptyMap()
)

data class ScriptStorageItem(
    val scriptId: Long,
    val key: String,
    val value: String
)
