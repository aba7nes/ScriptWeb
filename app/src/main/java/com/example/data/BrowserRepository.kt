package com.example.data

import com.example.userscript.DefaultUserscripts
import com.example.userscript.PendingScriptInstall
import com.example.userscript.UserscriptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class BrowserRepository(
    private val db: AppDatabase,
    private val cacheDir: File
) {
    private val userscriptDao = db.userscriptDao()
    private val storageDao = db.scriptStorageDao()
    private val bookmarkDao = db.bookmarkDao()
    private val historyDao = db.historyDao()

    private val requireCacheDir = File(cacheDir, "userscript_requires").apply { mkdirs() }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val scriptsFlow: Flow<List<UserscriptEntity>> = userscriptDao.observeAll()
    val bookmarksFlow: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val historyFlow: Flow<List<HistoryEntity>> = historyDao.observeRecent()

    fun observeStorageForScript(scriptId: Long): Flow<List<ScriptStorageEntity>> =
        storageDao.observeForScript(scriptId)

    suspend fun ensureSeeded() {
        withContext(Dispatchers.IO) {
            if (userscriptDao.count() == 0) {
                userscriptDao.insertAll(DefaultUserscripts.buildDefaults())
            }
            // Seed starter bookmarks if completely empty
            if (bookmarkDao.findByUrl("https://greasyfork.org/") == null &&
                bookmarkDao.findByUrl("https://example.com/") == null
            ) {
                bookmarkDao.insert(BookmarkEntity(title = "Greasy Fork Scripts", url = "https://greasyfork.org/"))
                bookmarkDao.insert(BookmarkEntity(title = "Example.com Demo", url = "https://example.com/"))
                bookmarkDao.insert(BookmarkEntity(title = "OpenUserJS", url = "https://openuserjs.org/"))
            }
        }
    }

    suspend fun saveScriptSource(source: String, existingId: Long? = null, enabledOverride: Boolean? = null): Long {
        val meta = UserscriptParser.parse(source)
        val existing = when {
            existingId != null && existingId > 0L -> userscriptDao.getById(existingId)
            else -> userscriptDao.findByIdentity(meta.name, meta.namespace)
        }
        val now = System.currentTimeMillis()
        val entity = UserscriptEntity(
            id = existing?.id ?: 0L,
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
            sourceCode = source,
            enabled = enabledOverride ?: existing?.enabled ?: true,
            updateUrl = meta.updateUrl,
            downloadUrl = meta.downloadUrl,
            homepageUrl = meta.homepageUrl,
            noFrames = meta.noFrames,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            runCount = existing?.runCount ?: 0
        )
        return userscriptDao.insert(entity)
    }

    suspend fun setScriptEnabled(id: Long, enabled: Boolean) {
        userscriptDao.setEnabled(id, enabled)
    }

    suspend fun duplicateScript(script: UserscriptEntity): Long {
        val duplicatedSource = script.sourceCode.replaceFirst(
            Regex("""(//\s*@name\s+)(.+)"""),
            "$1${script.name} (Copy)"
        )
        val now = System.currentTimeMillis()
        return userscriptDao.insert(
            script.copy(
                id = 0L,
                name = "${script.name} (Copy)",
                sourceCode = duplicatedSource,
                createdAt = now,
                updatedAt = now,
                runCount = 0
            )
        )
    }

    suspend fun deleteScript(id: Long) {
        userscriptDao.deleteById(id)
        storageDao.clearForScript(id)
    }

    suspend fun incrementRunCount(id: Long) {
        userscriptDao.incrementRunCount(id)
    }

    suspend fun getScriptById(id: Long): UserscriptEntity? = userscriptDao.getById(id)

    suspend fun getStorageMap(scriptId: Long): Map<String, String> =
        storageDao.getAllForScript(scriptId).associate { it.key to it.value }

    suspend fun setStorageValue(scriptId: Long, key: String, value: String) {
        storageDao.setValue(ScriptStorageEntity(scriptId, key, value))
    }

    suspend fun deleteStorageValue(scriptId: Long, key: String) {
        storageDao.deleteValue(scriptId, key)
    }

    suspend fun clearScriptStorage(scriptId: Long) {
        storageDao.clearForScript(scriptId)
    }

    suspend fun fetchPendingInstall(url: String): Result<PendingScriptInstall> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "ScriptWeb-Android/1.0 Userscript-Manager")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code} while downloading script")
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) error("Empty response from server")
                    val meta = UserscriptParser.parse(body)
                    val existing = userscriptDao.findByIdentity(meta.name, meta.namespace)
                    val required = mutableMapOf<String, String>()
                    meta.requires.forEach { reqUrl ->
                        fetchTextIfHttp(reqUrl)?.let { libCode ->
                            required[reqUrl] = libCode
                            saveCachedRequire(reqUrl, libCode)
                        }
                    }
                    PendingScriptInstall(
                        sourceUrl = url,
                        sourceCode = body,
                        metadata = meta,
                        existingScriptId = existing?.id,
                        requiredLibraries = required
                    )
                }
            }
        }

    fun getCachedRequire(url: String): String? {
        val file = requireFileFor(url)
        return if (file.exists()) runCatching { file.readText() }.getOrNull() else null
    }

    suspend fun cacheRequiresForScript(sourceCode: String) = withContext(Dispatchers.IO) {
        val meta = UserscriptParser.parse(sourceCode)
        meta.requires.forEach { reqUrl ->
            if (!requireFileFor(reqUrl).exists()) {
                fetchTextIfHttp(reqUrl)?.let { saveCachedRequire(reqUrl, it) }
            }
        }
    }

    private fun saveCachedRequire(url: String, content: String) {
        runCatching { requireFileFor(url).writeText(content) }
    }

    private fun requireFileFor(url: String): File {
        val safeName = url.hashCode().toUInt().toString(16) + ".js"
        return File(requireCacheDir, safeName)
    }

    private fun fetchTextIfHttp(url: String): String? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return runCatching {
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { res ->
                if (res.isSuccessful) res.body?.string() else null
            }
        }.getOrNull()
    }

    suspend fun toggleBookmark(title: String, url: String): Boolean {
        if (url.isBlank() || url.startsWith("about:")) return false
        val existing = bookmarkDao.findByUrl(url)
        return if (existing != null) {
            bookmarkDao.deleteByUrl(url)
            false
        } else {
            bookmarkDao.insert(BookmarkEntity(title = title.ifBlank { url }, url = url))
            true
        }
    }

    suspend fun addBookmark(title: String, url: String) {
        if (url.isBlank()) return
        bookmarkDao.insert(BookmarkEntity(title = title.ifBlank { url }, url = url))
    }

    suspend fun deleteBookmark(id: Long) = bookmarkDao.deleteById(id)

    suspend fun recordHistory(title: String, url: String) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("data:")) return
        historyDao.insert(HistoryEntity(title = title.ifBlank { url }, url = url))
    }

    suspend fun deleteHistoryItem(id: Long) = historyDao.deleteById(id)

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun buildBackupJson(scripts: List<UserscriptEntity>): String = withContext(Dispatchers.Default) {
        val arr = org.json.JSONArray()
        scripts.forEach { s ->
            arr.put(
                org.json.JSONObject().apply {
                    put("name", s.name)
                    put("namespace", s.namespace)
                    put("version", s.version)
                    put("enabled", s.enabled)
                    put("sourceCode", s.sourceCode)
                }
            )
        }
        arr.toString(2)
    }
}
