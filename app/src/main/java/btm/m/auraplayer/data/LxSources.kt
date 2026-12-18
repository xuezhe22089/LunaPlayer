// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Provider id stored on [Song.provider] for 落雪 custom sources. */
const val PROVIDER_LX = "lx"

/** 私有音源单脚本大小上限：5 MB。 */
const val MAX_LX_SCRIPT_BYTES = 5 * 1024 * 1024

/** 在线音源脚本下载重试次数：安禾站点在国际回源上偶发整段停顿，单次成功率不足。 */
private const val DOWNLOAD_ATTEMPTS = 6

val Song.isLx: Boolean get() = cloud && provider == PROVIDER_LX

/** `aura://lx/wy/song-id?info=<urlencoded json>`; info keeps the exact ids LX scripts expect. */
internal fun lxSongUri(platform: String, remoteId: String, musicInfo: JSONObject): String =
    Uri.Builder().scheme("aura").authority(PROVIDER_LX).appendPath(platform)
        .appendPath(remoteId).appendQueryParameter("info", musicInfo.toString()).build().toString()

internal fun Song.lxMusicInfoFromUri(): JSONObject = runCatching {
    JSONObject(Uri.parse(uri).getQueryParameter("info").orEmpty())
}.getOrDefault(JSONObject())

internal fun Song.lxPlatformFromUri(): String =
    lxPlatform.ifBlank { Uri.parse(uri).pathSegments?.getOrNull(0).orEmpty() }

internal fun Song.lxRemoteIdFromUri(): String =
    lxRemoteId.ifBlank { Uri.parse(uri).pathSegments?.getOrNull(1).orEmpty() }

/** LX platform aliases used by the custom-source protocol. */
object LxPlatforms {
    const val NETEASE = "wy"
    const val QQ = "tx"
    const val KUWO = "kw"
    const val KUGOU = "kg"
    const val MIGU = "mg"

    val ALL = listOf(NETEASE, QQ, KUWO, KUGOU, MIGU)

    /** Catalogs AuraPlayer can search locally; LX scripts themselves never provide search. */
    val SEARCHABLE = listOf(NETEASE, QQ, KUWO)

    fun label(key: String): String = when (key.lowercase(Locale.ROOT)) {
        NETEASE, "netease" -> "网易云音乐"
        QQ, "qq" -> "QQ音乐"
        KUWO, "kuwo", "bodian" -> "酷我音乐"
        KUGOU, "kugou" -> "酷狗音乐"
        MIGU, "migu" -> "咪咕音乐"
        "qs", "qishui", "dy" -> "汽水音乐"
        "local" -> "本地"
        else -> key
    }

    /** 音源卡片底部胶囊短标签（对齐设计稿：`网易云`、`QQ`、`酷我`、`酷狗`、`咪咕`）。 */
    fun shortLabel(key: String): String = when (key.lowercase(Locale.ROOT)) {
        NETEASE, "netease" -> "网易云"
        QQ, "qq" -> "QQ"
        KUWO, "kuwo", "bodian" -> "酷我"
        KUGOU, "kugou" -> "酷狗"
        MIGU, "migu" -> "咪咕"
        "qs", "qishui", "dy" -> "汽水"
        "local" -> "本地"
        else -> key.uppercase(Locale.ROOT)
    }

    fun normalize(value: String?): String = value?.lowercase(Locale.ROOT)?.takeIf(ALL::contains) ?: KUWO
}

data class LxPlatformInfo(
    val key: String,
    val name: String = "",
    val actions: List<String> = emptyList(),
    val qualitys: List<String> = emptyList(),
) {
    fun supports(action: String): Boolean = actions.isEmpty() || action in actions
    fun encode(): JSONObject = JSONObject()
        .put("key", key).put("name", name)
        .put("actions", JSONArray(actions)).put("qualitys", JSONArray(qualitys))

    companion object {
        fun decode(json: JSONObject): LxPlatformInfo = LxPlatformInfo(
            key = json.optString("key"),
            name = json.optString("name"),
            actions = json.optJSONArray("actions")?.toStringList().orEmpty(),
            qualitys = json.optJSONArray("qualitys")?.toStringList().orEmpty(),
        )
    }
}

data class LxSource(
    val id: String,
    val name: String,
    val description: String = "",
    val version: String = "",
    val author: String = "",
    val homepage: String = "",
    val url: String = "",
    val script: String = "",
    val scriptFileName: String = "",
    val enabled: Boolean = true,
    val platforms: List<LxPlatformInfo> = emptyList(),
    val addedAt: Long = 0L,
    val lastError: String = "",
) {
    /** 统一格式化版本号展示，例如 `9.1.2` -> `v9.1.2`，已含 `v` 前缀则不重复追加。 */
    val displayVersion: String
        get() {
            val v = version.trim()
            if (v.isEmpty()) return ""
            return if (v.startsWith("v", ignoreCase = true) || !v.first().isDigit()) v else "v$v"
        }

    /** 汇总该音源声明的所有去重音质档位。 */
    val allQualities: List<String>
        get() = platforms.flatMap { it.qualitys }.distinct()

    /**
     * 编码元数据。
     * @param includeInlineScript 落盘到 `filesDir/custom_sources/index.json` 时传 false，避免多 MB 脚本撑大索引。
     */
    fun encode(includeInlineScript: Boolean = true): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("description", description)
        .put("version", version)
        .put("author", author)
        .put("homepage", homepage)
        .put("url", url)
        .put("scriptFileName", scriptFileName)
        .apply { if (includeInlineScript) put("script", script) }
        .put("enabled", enabled)
        .put("platforms", JSONArray(platforms.map(LxPlatformInfo::encode)))
        .put("addedAt", addedAt)
        .put("lastError", lastError)

    companion object {
        fun decode(json: JSONObject): LxSource = LxSource(
            id = json.optString("id"),
            name = json.optString("name"),
            description = json.optString("description"),
            version = json.optString("version"),
            author = json.optString("author"),
            homepage = json.optString("homepage"),
            url = json.optString("url"),
            script = json.optString("script"),
            scriptFileName = json.optString("scriptFileName"),
            enabled = json.optBoolean("enabled", true),
            platforms = json.optJSONArray("platforms")?.let { array ->
                (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(LxPlatformInfo::decode) }
            }.orEmpty(),
            addedAt = json.optLong("addedAt"),
            lastError = json.optString("lastError"),
        )
    }
}

/** 单源延迟测速状态，供私有音源卡片胶囊按钮实时展示。 */
sealed interface LxSpeedTestState {
    data object Idle : LxSpeedTestState
    data object Testing : LxSpeedTestState
    data class Success(val latencyMs: Long, val platform: String) : LxSpeedTestState
    data class Failed(val reason: String, val timeout: Boolean = false) : LxSpeedTestState
}

data class LxLyric(
    val lyric: String = "",
    val translated: String = "",
    val roma: String = "",
    val wordByWord: String = "",
)

/** 一次解析的结果；[actualLevel] 可能低于请求档位，调用方可据此提示降级。 */
data class LxResolution(
    val url: String,
    val requestedLevel: String,
    val actualLevel: String,
    val sourceName: String,
    val platform: String = "",
) {
    val downgraded: Boolean get() = requestedLevel != actualLevel
    val quality: LxQuality get() = LxQualities.of(actualLevel)
}

class LxException(message: String, val sourceName: String = "") : IOException(message)

private fun JSONArray.toStringList(): List<String> = (0 until length()).map { optString(it) }

/** LX allows `actions` / `qualitys` as an array of names or as an object keyed by name. */
internal fun JSONObject.stringList(name: String): List<String> {
    optJSONArray(name)?.let { return it.toStringList() }
    val obj = optJSONObject(name) ?: return emptyList()
    val names = obj.names() ?: return emptyList()
    return (0 until names.length()).map { names.optString(it) }
}

/** Script results are either a JSON string URL or a JSON object. */
internal fun parseLxResult(raw: String): JSONObject {
    val value = runCatching { org.json.JSONTokener(raw).nextValue() }.getOrNull()
    return when (value) {
        is JSONObject -> value
        is JSONArray -> JSONObject().put("url", value.optString(0))
        is String -> JSONObject().put("url", value)
        else -> JSONObject()
    }
}

/** Parses the metadata header required by the LX custom-source protocol. */
internal object LxScriptMeta {
    private val tag = Regex("@(name|description|version|author|homepage)\\s+([^\\r\\n]*)")

    fun parse(script: String): Map<String, String> {
        val cleaned = script.removePrefix("\uFEFF")
        val blockEnd = cleaned.indexOf("*/")
        val header = if (blockEnd >= 0 && blockEnd <= 16_384) {
            cleaned.substring(0, blockEnd)
        } else {
            cleaned.take(4_096)
        }
        val map = LinkedHashMap<String, String>()
        for (match in tag.findAll(header)) {
            val key = match.groupValues[1].lowercase(Locale.ROOT)
            val value = match.groupValues[2].trim().removeSuffix("*/").trim()
            if (value.isEmpty() && key in map) continue
            if (key == "description" && !map[key].isNullOrBlank() && value.isNotBlank()) {
                map[key] = "${map[key]} · $value"
            } else if (key !in map || map[key].isNullOrBlank()) {
                map[key] = value
            }
        }
        return map
    }

    fun validateSizeBytes(script: String) {
        val trimmed = script.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) throw LxException("音源脚本为空")
        val byteCount = trimmed.toByteArray(Charsets.UTF_8).size
        if (byteCount > MAX_LX_SCRIPT_BYTES) {
            throw LxException("音源脚本超过 5 MB 上限（当前 %.2f MB）".format(Locale.ROOT, byteCount / (1024.0 * 1024.0)))
        }
    }
}

/**
 * Persists imported `.js` scripts in `filesDir/custom_sources` and resolves playback URLs
 * through enabled sources ordered by priority.
 */
class LxSourceManager internal constructor(
    private val storageDir: File,
    private val legacyPrefs: SharedPreferences? = null,
    runtimeFactory: () -> LxScriptEngine,
) {
    constructor(context: Context) : this(
        storageDir = File(context.applicationContext.filesDir, "custom_sources"),
        legacyPrefs = context.applicationContext.getSharedPreferences("aura.lx_sources", Context.MODE_PRIVATE),
        runtimeFactory = { LxRuntime(context.applicationContext) },
    )

    private val indexFile = File(storageDir, "index.json")
    private val lock = ReentrantLock()
    private val runtime by lazy(runtimeFactory)
    private val scriptClient by lazy {
        CloudHttpClient.media.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            // 安禾站点在 IPv6 路径上几乎必然卡死（实测 0 字节后超时），有 IPv4 时优先只用 IPv4。
            .dns(object : Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val all = Dns.SYSTEM.lookup(hostname)
                    val v4 = all.filterIsInstance<Inet4Address>()
                    return if (v4.isNotEmpty()) v4 else all
                }
            })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(150, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
    private val urlCache = HashMap<String, Pair<LxResolution, Long>>()
    private val sources = mutableListOf<LxSource>()
    private val _state = MutableStateFlow<List<LxSource>>(emptyList())
    val state: StateFlow<List<LxSource>> = _state.asStateFlow()

    private val _speedStates = MutableStateFlow<Map<String, LxSpeedTestState>>(emptyMap())
    val speedStates: StateFlow<Map<String, LxSpeedTestState>> = _speedStates.asStateFlow()

    val console: LxConsole get() = runtime.console

    init {
        storageDir.mkdirs()
        loadFromDiskOrMigrateLegacy()
    }

    private fun loadFromDiskOrMigrateLegacy() {
        if (indexFile.isFile) {
            val loaded = runCatching {
                val array = JSONArray(indexFile.readText(Charsets.UTF_8))
                (0 until array.length()).mapNotNull { idx ->
                    val json = array.optJSONObject(idx) ?: return@mapNotNull null
                    val meta = LxSource.decode(json)
                    val file = resolveScriptFile(meta)
                    val scriptText = when {
                        meta.script.isNotBlank() -> meta.script
                        file.isFile -> runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                        else -> ""
                    }
                    if (meta.id.isBlank() || scriptText.isBlank()) null
                    else meta.copy(script = scriptText, scriptFileName = file.name)
                }
            }.getOrDefault(emptyList())
            sources.clear()
            sources.addAll(loaded)
            _state.value = sources.toList()
            return
        }

        // 兼容迁移旧版存放在 SharedPreferences 里的音源数据到 filesDir/custom_sources
        val legacyRaw = legacyPrefs?.getString("sources", null).orEmpty()
        if (legacyRaw.isNotBlank()) {
            val migrated = runCatching {
                val array = JSONArray(legacyRaw)
                (0 until array.length()).mapNotNull { idx ->
                    array.optJSONObject(idx)?.let(LxSource::decode)?.takeIf { it.id.isNotBlank() && it.script.isNotBlank() }
                }
            }.getOrDefault(emptyList())
            if (migrated.isNotEmpty()) {
                for (item in migrated) {
                    val fileName = safeScriptFileName(item.id)
                    writeScriptAtomically(File(storageDir, fileName), item.script)
                    sources += item.copy(scriptFileName = fileName)
                }
                persist()
                legacyPrefs?.edit()?.remove("sources")?.apply()
                return
            }
        }
        _state.value = emptyList()
    }

    private fun safeScriptFileName(id: String): String {
        val clean = id.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { UUID.randomUUID().toString() }
        return if (clean.endsWith(".js", ignoreCase = true)) clean else "$clean.js"
    }

    private fun resolveScriptFile(source: LxSource): File {
        val name = source.scriptFileName.takeIf { it.isNotBlank() && !it.contains('/') && !it.contains('\\') }
            ?: safeScriptFileName(source.id)
        return File(storageDir, name)
    }

    private fun writeScriptAtomically(target: File, script: String) {
        storageDir.mkdirs()
        val temp = File(storageDir, "${target.name}.tmp")
        temp.writeText(script, Charsets.UTF_8)
        if (target.exists() && !temp.renameTo(target)) {
            target.writeText(script, Charsets.UTF_8)
            temp.delete()
        } else if (!target.exists()) {
            if (!temp.renameTo(target)) {
                target.writeText(script, Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    fun all(): List<LxSource> = _state.value

    fun enabled(): List<LxSource> = _state.value.filter { it.enabled }

    /** 当前最高优先级的已启用主私有音源（设置入口副文本展示）。 */
    fun primaryEnabled(): LxSource? = enabled().firstOrNull()

    fun byId(id: String): LxSource? = _state.value.firstOrNull { it.id == id }

    @Synchronized
    fun update(source: LxSource) {
        val fileName = source.scriptFileName.ifBlank { safeScriptFileName(source.id) }
        if (source.script.isNotBlank()) {
            writeScriptAtomically(File(storageDir, fileName), source.script)
        }
        val normalized = source.copy(scriptFileName = fileName)
        val index = sources.indexOfFirst { it.id == normalized.id }
        if (index >= 0) sources[index] = normalized else sources += normalized
        persist()
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) {
        byId(id)?.let { update(it.copy(enabled = enabled, lastError = "")) }
    }

    /** 将指定音源置顶为最高优先级主私有音源。 */
    @Synchronized
    fun pinToTop(id: String) {
        val index = sources.indexOfFirst { it.id == id }
        if (index <= 0) return
        val item = sources.removeAt(index)
        sources.add(0, item)
        clearCache()
        persist()
    }

    /** 上移一位优先级。 */
    @Synchronized
    fun moveUp(id: String) {
        val index = sources.indexOfFirst { it.id == id }
        if (index <= 0) return
        val item = sources.removeAt(index)
        sources.add(index - 1, item)
        clearCache()
        persist()
    }

    /** 下移一位优先级。 */
    @Synchronized
    fun moveDown(id: String) {
        val index = sources.indexOfFirst { it.id == id }
        if (index < 0 || index >= sources.lastIndex) return
        val item = sources.removeAt(index)
        sources.add(index + 1, item)
        clearCache()
        persist()
    }

    @Synchronized
    fun remove(id: String) {
        val removed = sources.filter { it.id == id }
        sources.removeAll { it.id == id }
        for (item in removed) {
            runCatching { resolveScriptFile(item).delete() }
        }
        _speedStates.value = _speedStates.value - id
        clearCache()
        persist()
    }

    /** Validates by running init, so a broken or oversized (>5 MB) script can't be saved. */
    suspend fun import(script: String, url: String = "", fallbackName: String = ""): LxSource = withIo {
        importBlocking(script, url, fallbackName)
    }

    internal fun importBlocking(script: String, url: String = "", fallbackName: String = ""): LxSource {
        LxScriptMeta.validateSizeBytes(script)
        val trimmed = script.removePrefix("\uFEFF").trim()
        val meta = LxScriptMeta.parse(trimmed)
        val id = UUID.randomUUID().toString()
        val candidate = LxSource(
            id = id,
            name = meta["name"]?.ifBlank { fallbackName }?.ifBlank { "未命名音源" } ?: fallbackName.ifBlank { "未命名音源" },
            description = meta["description"].orEmpty(),
            version = meta["version"].orEmpty(),
            author = meta["author"].orEmpty(),
            homepage = meta["homepage"].orEmpty(),
            url = url,
            script = trimmed,
            scriptFileName = safeScriptFileName(id),
            addedAt = System.currentTimeMillis(),
        )
        val platforms = lock.withLock {
            runtime.load(candidate)
            runtime.lastPlatforms
        }
        val saved = candidate.copy(platforms = platforms)
        update(saved)
        return saved
    }

    private fun downloadScript(rawUrl: String): Pair<String, String> {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            throw LxException("请输入有效的 http:// 或 https:// 音源地址")
        }
        var lastError: IOException? = null
        var received = 0
        repeat(DOWNLOAD_ATTEMPTS) { attempt ->
            val startedAt = System.currentTimeMillis()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "AuraPlayer-LX/1.0")
                .header("Accept", "application/javascript, text/javascript, */*")
                .header("Accept-Encoding", "identity")
                // 安禾站点走 Cloudflare，边缘缓存命中时偶发整段停顿；强制回源能明显降低卡死概率。
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .build()
            try {
                scriptClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw LxException("下载音源失败（HTTP ${resp.code}）")
                    val body = resp.body ?: throw LxException("音源响应为空")
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    body.byteStream().use { input ->
                        val chunk = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(chunk)
                            if (read < 0) break
                            total += read
                            received = total
                            if (total > MAX_LX_SCRIPT_BYTES) throw LxException("音源脚本超过 5 MB 上限")
                            out.write(chunk, 0, read)
                        }
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isEmpty()) throw LxException("音源响应为空")
                    Log.i(
                        "AuraLxImport",
                        "脚本下载成功：第 ${attempt + 1} 次尝试，${bytes.size} 字节，耗时 ${System.currentTimeMillis() - startedAt} ms",
                    )
                    return url to String(bytes, Charsets.UTF_8)
                }
            } catch (e: LxException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                Log.w(
                    "AuraLxImport",
                    "脚本下载第 ${attempt + 1} 次失败：${e::class.java.simpleName}: ${e.message}，" +
                        "已接收 $received 字节，耗时 ${System.currentTimeMillis() - startedAt} ms",
                )
                if (attempt < DOWNLOAD_ATTEMPTS - 1) runCatching { Thread.sleep(600L * (attempt + 1)) }
            }
        }
        Log.e("AuraLxImport", "脚本下载失败，已重试 $DOWNLOAD_ATTEMPTS 次，最后错误：${lastError?.javaClass?.simpleName}: ${lastError?.message}")
        throw LxException("下载音源失败：网络连续中断，已重试 $DOWNLOAD_ATTEMPTS 次，请稍后再试")
    }

    suspend fun importUrl(rawUrl: String): LxSource = withIo {
        val (url, script) = downloadScript(rawUrl)
        val name = Uri.decode(url.substringBefore('?').substringAfterLast('/')).removeSuffix(".js")
        importBlocking(script, url, name)
    }

    /** 刷新在线导入的音源（保留原有 ID、启用状态与排序位置）。 */
    suspend fun refreshOnline(id: String): LxSource = withIo {
        val existing = byId(id) ?: throw LxException("音源不存在")
        if (existing.url.isBlank()) throw LxException("该音源为本地导入，未关联在线链接")
        updateUrlBlocking(existing, existing.url)
    }

    suspend fun updateUrl(id: String, rawUrl: String): LxSource = withIo {
        val existing = byId(id) ?: throw LxException("音源不存在")
        updateUrlBlocking(existing, rawUrl)
    }

    private fun updateUrlBlocking(existing: LxSource, rawUrl: String): LxSource {
        val (url, script) = downloadScript(rawUrl)
        LxScriptMeta.validateSizeBytes(script)
        val trimmed = script.removePrefix("\uFEFF").trim()
        val meta = LxScriptMeta.parse(trimmed)
        val candidate = existing.copy(
            name = meta["name"]?.ifBlank { existing.name } ?: existing.name,
            description = meta["description"].orEmpty().ifBlank { existing.description },
            version = meta["version"].orEmpty(),
            author = meta["author"].orEmpty(),
            homepage = meta["homepage"].orEmpty(),
            url = url,
            script = trimmed,
            lastError = "",
        )
        val platforms = lock.withLock {
            runtime.load(candidate)
            runtime.lastPlatforms
        }
        val saved = candidate.copy(platforms = platforms)
        clearCache()
        update(saved)
        return saved
    }

    /** Rechecks init without replacing an existing source unless the script still works. */
    suspend fun recheck(id: String): LxSource = withIo {
        val source = byId(id) ?: throw LxException("音源不存在")
        try {
            val platforms = lock.withLock {
                runtime.load(source)
                runtime.lastPlatforms
            }
            val next = source.copy(platforms = platforms, lastError = "")
            update(next)
            next
        } catch (e: Exception) {
            val message = e.message ?: "检查失败"
            update(source.copy(lastError = message))
            throw LxException(message)
        }
    }

    /**
     * 单源真实请求延迟测速：
     * 按该脚本声明的平台能力挑选探测曲目发起一次真实 `musicUrl` 解析，测量端到端毫秒耗时。
     */
    suspend fun measureLatency(id: String): LxSpeedTestState = withIo {
        val source = byId(id) ?: return@withIo LxSpeedTestState.Failed("音源不存在")
        _speedStates.value = _speedStates.value + (id to LxSpeedTestState.Testing)
        val musicPlatforms = source.platforms.filter { it.supports("musicUrl") }
        val preferredOrder = listOf(LxPlatforms.KUWO, LxPlatforms.NETEASE, LxPlatforms.QQ, LxPlatforms.KUGOU, LxPlatforms.MIGU)
        val orderedPlatforms = musicPlatforms.sortedBy { info ->
            preferredOrder.indexOf(info.key).takeIf { it >= 0 } ?: Int.MAX_VALUE
        }
        if (orderedPlatforms.isEmpty()) {
            // 若脚本未声明 musicUrl 平台，则测量沙箱初始化耗时作为基准延迟
            val startNs = System.nanoTime()
            val initResult = runCatching {
                lock.withLock { runtime.load(source) }
            }
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val state = if (initResult.isSuccess) {
                LxSpeedTestState.Success(elapsedMs, "init")
            } else {
                val msg = initResult.exceptionOrNull()?.message.orEmpty()
                LxSpeedTestState.Failed(msg.ifBlank { "初始化失败" }, timeout = msg.contains("超时"))
            }
            _speedStates.value = _speedStates.value + (id to state)
            return@withIo state
        }

        var lastFailure: LxSpeedTestState.Failed? = null
        // 最多探测前 2 个支持平台，兼顾测速准确度与响应速度
        for (platformInfo in orderedPlatforms.take(2)) {
            val probeInfo = buildSpeedProbeMusicInfo(platformInfo.key)
            val quality = if ("128k" in platformInfo.qualitys || platformInfo.qualitys.isEmpty()) {
                "128k"
            } else {
                platformInfo.qualitys.first()
            }
            val payload = JSONObject().put("type", quality).put("musicInfo", probeInfo)
            val startNs = System.nanoTime()
            try {
                val url = lock.withLock {
                    runtime.load(source)
                    val raw = runtime.call(platformInfo.key, "musicUrl", payload, timeoutMs = 10_000L)
                        ?: throw LxException("未返回地址", source.name)
                    val parsed = parseLxResult(raw)
                    if (parsed.optString("key") == "error") {
                        throw LxException(parsed.optString("message").ifBlank { "测速返回错误" }, source.name)
                    }
                    parsed.optString("url").ifBlank { raw.trim('"') }
                }
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                    val ok = LxSpeedTestState.Success(elapsedMs, platformInfo.key)
                    _speedStates.value = _speedStates.value + (id to ok)
                    if (source.lastError.isNotBlank()) update(source.copy(lastError = ""))
                    return@withIo ok
                } else {
                    lastFailure = LxSpeedTestState.Failed("无效链接")
                }
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                val isTimeout = msg.contains("超时", ignoreCase = true) || msg.contains("timeout", ignoreCase = true)
                lastFailure = LxSpeedTestState.Failed(
                    reason = if (isTimeout) "超时" else msg.ifBlank { "测速失败" },
                    timeout = isTimeout,
                )
            }
        }
        val finalFailure = lastFailure ?: LxSpeedTestState.Failed("测速失败")
        _speedStates.value = _speedStates.value + (id to finalFailure)
        finalFailure
    }

    private fun buildSpeedProbeMusicInfo(platform: String): JSONObject = when (platform) {
        LxPlatforms.NETEASE -> JSONObject()
            .put("id", 1901371647L).put("songId", 1901371647L).put("songmid", "1901371647")
            .put("name", "孤勇者").put("songname", "孤勇者").put("singer", "陈奕迅")
            .put("albumName", "孤勇者").put("interval", "04:16")
        LxPlatforms.QQ -> JSONObject()
            .put("id", "0025NhlN2yWrP4").put("songmid", "0025NhlN2yWrP4").put("strMediaMid", "0025NhlN2yWrP4")
            .put("songId", 332735802L).put("name", "孤勇者").put("songname", "孤勇者")
            .put("singer", "陈奕迅").put("albumName", "孤勇者").put("interval", "04:16")
        LxPlatforms.KUGOU -> JSONObject()
            .put("hash", "53E2F2D2131DC995C0E22A1B9E83F9E4").put("id", "53E2F2D2131DC995C0E22A1B9E83F9E4")
            .put("songmid", "53E2F2D2131DC995C0E22A1B9E83F9E4").put("albumId", "50998636")
            .put("name", "孤勇者").put("songname", "孤勇者").put("singer", "陈奕迅")
        LxPlatforms.MIGU -> JSONObject()
            .put("copyrightId", "60054701923").put("id", "60054701923").put("songmid", "60054701923")
            .put("name", "晴天").put("songname", "晴天").put("singer", "周杰伦")
        else -> JSONObject() // kw (酷我)
            .put("id", 198057568L).put("rid", "198057568").put("songId", 198057568L)
            .put("songmid", "198057568").put("name", "孤勇者").put("songname", "孤勇者")
            .put("singer", "陈奕迅").put("albumName", "孤勇者").put("interval", "04:16")
    }

    fun supportedQualities(platform: String): List<String> = enabled()
        .flatMap { source -> source.platforms.firstOrNull { it.key == platform }?.qualitys.orEmpty() }
        .distinct()

    /** 真正会用来解析该平台的源，顺序与 [resolveBlocking] 的遍历一致。 */
    fun resolvingSource(platform: String): LxSource? = enabled().firstOrNull { source ->
        source.platforms.any { it.key == platform && it.supports("musicUrl") }
    }

    fun qualitiesFor(platform: String): List<LxQuality> {
        val definition = resolvingSource(platform)?.platforms?.firstOrNull { it.key == platform }
            ?: return emptyList()
        val declared = definition.qualitys
        val tiers = listOf(
            "128k" to setOf("128k"),
            "320k" to setOf("320k"),
            "flac" to setOf("flac", "flac24bit", "hires", "24bit", "lossless"),
        )
        return tiers.mapNotNull { (level, aliases) ->
            if (declared.any { it in aliases }) LxQualities.of(level) else null
        }
    }

    fun supports(platform: String, action: String = "musicUrl"): Boolean = enabled().any { source ->
        source.platforms.any { it.key == platform && it.supports(action) }
    }

    fun resolveBlocking(platform: String, musicInfo: JSONObject, level: String): String =
        resolveDetailedBlocking(platform, musicInfo, level).url

    /**
     * 脚本声明的是请求档位，实际返回的文件可能不同。地址扩展名能直接看出编码时以它为准，
     * 看不出来时保留脚本声明值，交给解码器在出声后校正。
     */
    private fun actualLevelFromUrl(url: String, declaredLevel: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val isLossless = path.endsWith(".flac") || path.endsWith(".wav") || path.endsWith(".ape") ||
            path.endsWith(".m4a") && declaredLevel in setOf("lossless", "hires", "flac", "flac24bit")
        val isLossy = path.endsWith(".mp3") || path.endsWith(".m4a") || path.endsWith(".aac") || path.endsWith(".ogg")
        val declaredLossless = declaredLevel in setOf("lossless", "hires", "flac", "flac24bit", "jymaster", "master")
        return when {
            declaredLossless && isLossy && !isLossless -> "exhigh"
            !declaredLossless && isLossless -> "lossless"
            else -> declaredLevel
        }
    }

    fun resolveDetailedBlocking(
        platform: String,
        musicInfo: JSONObject,
        level: String,
        excludedSources: Set<String> = emptySet(),
    ): LxResolution {
        val baseKey = listOf(platform, musicInfo.toString(), level).joinToString("|")
        // 排除列表参与缓存键：同一请求在换源后会得到不同结果，不能命中上一个源的缓存。
        val cacheKey = if (excludedSources.isEmpty()) baseKey else baseKey + "|ex:" + excludedSources.sorted().joinToString(",")
        val now = System.currentTimeMillis()
        synchronized(urlCache) {
            urlCache[cacheKey]?.takeIf { it.second > now }?.let { return it.first }
        }
        val candidates = enabled().filter { it.name !in excludedSources }
        if (candidates.isEmpty()) {
            throw LxException("已启用私有音源只剩被排除的源")
        }
        val targetRank = AudioSourceRoutingEngine.qualityRankOf(level).coerceAtLeast(0)
        val durationMs = musicInfo.optLong("duration", 0L).takeIf { it > 0L }
            ?: musicInfo.optLong("interval", 0L).takeIf { it > 0L } ?: 0L
        val headers = AudioSourceRouter.defaultHeadersFor(platform)
        val error = StringBuilder()
        var best: LxResolution? = null
        var bestRank = -1
        val startedAt = System.currentTimeMillis()
        // 同一档位若前面的脚本只返回低音质（常见于脚本对无损请求只给 128k 试听级 MP3），
        // 继续问后面的脚本，直到有脚本达到期望档位或用完时间预算，避免第一个响应的低质源胜出。
        val totalBudgetMs = 4_000L
        for (source in candidates) {
            val definition = source.platforms.firstOrNull { it.key == platform && it.supports("musicUrl") }
                ?: continue
            if (best != null && System.currentTimeMillis() - startedAt >= totalBudgetMs) break
            val quality = pickQuality(definition.qualitys, level)
            val info = JSONObject().put("type", quality).put("musicInfo", musicInfo)
            try {
                // 只在执行脚本期间持锁，发请求校验文件头放到锁外，避免一个源的网络耗时卡住后续源。
                val raw = lock.withLock {
                    runtime.load(source)
                    runtime.call(platform, "musicUrl", info)
                } ?: throw LxException("音源没有返回地址")
                val value = parseLxResult(raw)
                if (value.optString("key") == "error") {
                    throw LxException(value.optString("message"), source.name)
                }
                val url = value.optString("url").ifBlank { raw.trim('"') }
                if (!url.startsWith("http://", ignoreCase = true) &&
                    !url.startsWith("https://", ignoreCase = true)
                ) throw LxException("音源返回了非 HTTP 地址", source.name)
                val probe = runCatching {
                    AudioFormatProbe.probe(
                        url = url,
                        headers = headers,
                        claimedLevel = quality,
                        durationMs = durationMs,
                        timeoutMs = 1_800L,
                    )
                }.getOrNull()
                // 先用文件头实测档位，探测超时或无法识别时再退回按 URL 扩展名判断。
                val resolvedLevel = when {
                    probe != null && probe.valid && !probe.uncertain && probe.level.isNotBlank() -> probe.level
                    else -> actualLevelFromUrl(url, quality)
                }
                val resolution = LxResolution(url, level, resolvedLevel, source.name, platform = platform)
                val rank = AudioSourceRoutingEngine.qualityRankOf(resolvedLevel).coerceAtLeast(0)
                if (rank >= targetRank) {
                    cacheResolution(cacheKey, resolution, now + 3 * 60 * 1000L)
                    return resolution
                }
                if (rank > bestRank) {
                    best = resolution
                    bestRank = rank
                }
            } catch (e: Exception) {
                if (e is LxException && e.sourceName.isNotBlank()) {
                    error.appendLine("${e.sourceName}: ${e.message}")
                } else {
                    error.appendLine("${source.name}: ${e.message ?: "解析失败"}")
                }
            }
        }
        best?.let { resolution ->
            // 没有达到期望档位时只短期缓存，下次优先重新找更高音质。
            cacheResolution(cacheKey, resolution, now + 60_000L)
            return resolution
        }
        val detail = error.toString().trim().ifBlank { "没有支持 ${LxPlatforms.label(platform)} 的已启用私有音源" }
        runCatching { android.util.Log.e("AuraLx", "解析失败 [$platform/$level]：$detail") }
        throw LxException("私有音源解析失败：$detail")
    }

    private fun cacheResolution(cacheKey: String, resolution: LxResolution, expiresAtMs: Long) {
        synchronized(urlCache) {
            val now = System.currentTimeMillis()
            if (urlCache.size > 64) urlCache.entries.removeAll { it.value.second <= now }
            urlCache[cacheKey] = resolution to expiresAtMs
        }
    }

    /** Only a few sources expose the lyric action; treat it as best-effort. */
    fun lyric(platform: String, musicInfo: JSONObject): LxLyric? {
        for (source in enabled()) {
            source.platforms.firstOrNull { it.key == platform && it.supports("lyric") } ?: continue
            try {
                lock.withLock {
                    runtime.load(source)
                    val raw = runtime.call(platform, "lyric", JSONObject().put("musicInfo", musicInfo), 10_000)
                        ?: return@withLock null
                    val json = parseLxResult(raw)
                    if (json.optString("key") == "error") return@withLock null
                    val lyric = json.optString("lyric").ifBlank { json.optString("lryic") }
                    if (lyric.isBlank()) return@withLock null
                    return LxLyric(
                        lyric = lyric,
                        translated = json.optString("tlyric").ifBlank { json.optString("tlryic") },
                        roma = json.optString("rlyric"),
                        wordByWord = json.optString("lxlyric"),
                    )
                }?.let { return it }
            } catch (_: Exception) {
                // Lyrics are an optional extension; silence is better than blocking playback.
            }
        }
        return null
    }

    fun clearCache() {
        synchronized(urlCache) { urlCache.clear() }
    }

    @Synchronized
    private fun persist() {
        storageDir.mkdirs()
        val array = JSONArray(sources.map { it.encode(includeInlineScript = false) })
        val temp = File(storageDir, "index.json.tmp")
        temp.writeText(array.toString(2), Charsets.UTF_8)
        if (indexFile.exists() && !temp.renameTo(indexFile)) {
            indexFile.writeText(array.toString(2), Charsets.UTF_8)
            temp.delete()
        } else if (!indexFile.exists() && !temp.renameTo(indexFile)) {
            indexFile.writeText(array.toString(2), Charsets.UTF_8)
            temp.delete()
        }
        _state.value = sources.toList()
    }

    private fun pickQuality(available: List<String>, level: String): String {
        val requested = level.trim()
        if (requested.isNotEmpty() && requested in available) return requested
        val stream = btm.m.auraplayer.playback.StreamQuality.entries.firstOrNull { it.level == requested }
            ?: LxQualities.knownLevels[requested]?.stream
            ?: btm.m.auraplayer.playback.StreamQuality.HIGH
        return LxQualities.pick(available, stream)
    }

    private suspend inline fun <T> withIo(crossinline body: () -> T): T =
        withContext(Dispatchers.IO) { body() }
}

/**
 * Converts a catalog result into a song resolved by LX. The original platform ids are kept in
 * [Song.lxMusicInfoFromUri] so each script receives exactly the fields its platform expects.
 */
internal fun Song.toLxSong(platform: String): Song {
    val remoteId = when (platform) {
        LxPlatforms.QQ -> qqMid()
        else -> id.toString()
    }
    val info = LxMusicInfo(platform, remoteId, this)
    val stableId = remoteId.toLongOrNull() ?: (remoteId.hashCode().toLong() and Long.MAX_VALUE)
    return copy(
        id = stableId,
        uri = lxSongUri(platform, remoteId, info),
        cloud = true,
        provider = PROVIDER_LX,
        lxPlatform = platform,
        lxRemoteId = remoteId,
    )
}

/** Builds the musicInfo object expected by LX scripts from an AuraPlayer song. */
internal fun LxMusicInfo(
    platform: String,
    remoteId: String,
    song: Song,
): JSONObject = JSONObject()
    .put("id", if (platform == LxPlatforms.NETEASE || platform == LxPlatforms.KUWO) {
        remoteId.toLongOrNull() ?: song.id
    } else song.id)
    .put("songId", remoteId.toLongOrNull() ?: song.id)
    .put("songmid", remoteId)
    .put("strMediaMid", remoteId)
    .put("hash", remoteId)
    .put("copyrightId", remoteId)
    .put("name", song.title)
    .put("singer", song.artist)
    .put("album", song.album)
    .put("albumId", song.albumId)
    .put("artistId", song.artistId)
    .put("duration", song.duration)
    .put("interval", formatLxInterval(song.duration))
    .put("rid", remoteId)
    .put("songname", song.title)
    .put("albumName", song.album)

private fun formatLxInterval(durationMs: Long): String {
    if (durationMs <= 0L) return "00:00"
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    return "%02d:%02d".format(Locale.ROOT, totalSeconds / 60L, totalSeconds % 60L)
}
