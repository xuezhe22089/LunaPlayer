package btm.m.auraplayer.data

import android.content.Context
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.QuickJsInterruptedException
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 落雪自定义音源脚本引擎抽象，便于在 JVM 单元测试中替换为轻量桩件。
 */
internal interface LxScriptEngine {
    val console: LxConsole
    val lastPlatforms: List<LxPlatformInfo>
    fun load(source: LxSource)
    fun call(source: String, action: String, info: JSONObject, timeoutMs: Long = 30_000): String?
    fun close()
}

/**
 * 落雪自定义音源运行时，基于 quickjs-kt（dokar3）。
 *
 * 兼容加固项：
 * 1. 支持 `setTimeout` / `clearTimeout` / `setInterval` / `clearInterval`，并在 `inited` 或
 *    `request` Promise 结算后立即释放悬挂定时器，避免 `Promise.race` 超时分支拖慢返回；
 * 2. 支持 `btoa` / `atob`、`URL` / `URLSearchParams`、`window` / `self` 全局别名；
 * 3. 支持 `lx.request` 二参数重载与 `cancel()` 中止底层 OkHttp 请求；
 * 4. 完整实现 `lx.utils.zlib.inflate` / `deflate` 以及字符串/Buffer 双兼容的 `aesEncrypt` / `rsaEncrypt`。
 */
internal class LxRuntime(context: Context?) : LxScriptEngine {
    private val appContext = context?.applicationContext
    override val console = LxConsole()

    private var js: QuickJs? = null
    private var inited: String? = null

    /**
     * 正在执行脚本初始化。部分聚合源在 send(inited) 之后还会注册 60 秒级心跳定时器，
     * 阻塞式 sleep 会把初始化拖到 40 秒求值超时，这里在初始化阶段放弃长定时器。
     */
    @Volatile
    private var loading = false
    private val httpClient: OkHttpClient = CloudHttpClient.media

    private val deadHosts = ConcurrentHashMap<String, Long>()
    private val healthPrefs by lazy {
        appContext?.getSharedPreferences("aura.lx_health", Context.MODE_PRIVATE)
    }

    private val activeTimers = ConcurrentHashMap<Int, CompletableDeferred<Boolean>>()
    private val activeCalls = ConcurrentHashMap<Int, Call>()
    private val callSeq = AtomicInteger(1)

    private fun isDeadHost(host: String): Boolean {
        if (host.isBlank()) return false
        val now = System.currentTimeMillis()
        val expire = deadHosts[host] ?: healthPrefs?.getLong(host, 0L) ?: 0L
        if (expire > now) {
            deadHosts[host] = expire
            return true
        }
        if (expire != 0L) {
            deadHosts.remove(host)
            healthPrefs?.edit()?.remove(host)?.apply()
        }
        return false
    }

    private fun markDeadHost(host: String) {
        if (host.isBlank()) return
        val expire = System.currentTimeMillis() + DEAD_HOST_TTL_MS
        deadHosts[host] = expire
        healthPrefs?.edit()?.putLong(host, expire)?.apply()
    }

    @Volatile
    override var lastPlatforms: List<LxPlatformInfo> = emptyList()
        private set

    override fun load(source: LxSource) {
        synchronized(this) {
            close()
            inited = null
            val instance = createRuntime()
            js = instance
            val scriptBody = source.script
            val info = JSONObject()
                .put("name", source.name)
                .put("description", source.description)
                .put("version", source.version)
                .put("author", source.author)
                .put("homepage", source.homepage)
                .put("rawScript", scriptBody)
            try {
                loading = true
                runBlocking {
                    instance.evaluate<Any?>(HOST_JS, "lx_host.js")
                    instance.evaluate<Any?>("__auraSetScriptInfo(${quote(info.toString())});", "lx_info.js")
                    instance.evaluate<Any?>(scriptBody, "lx_source.js")
                }
            } catch (e: QuickJsInterruptedException) {
                close()
                throw LxException("${source.name} 初始化超时", source.name)
            } catch (t: Throwable) {
                console.append("${source.name}: 载入失败 ${t.message}")
                close()
                throw LxException(t.message ?: "${source.name} 载入失败", source.name)
            } finally {
                loading = false
                cancelAllTimers()
            }
            val raw = inited
            if (raw == null) {
                close()
                throw LxException("${source.name} 没有返回初始化数据", source.name)
            }
            val json = runCatching { JSONObject(raw) }.getOrElse {
                close()
                throw LxException("${source.name} 返回了无效的初始化数据", source.name)
            }
            if (json.optString("key") == "error") {
                val message = json.optString("message")
                close()
                throw LxException(message, source.name)
            }
            val declared = json.optJSONObject("sources")
                ?: json.optJSONObject("data")?.optJSONObject("sources")
            lastPlatforms = declared?.let { platforms ->
                val names = platforms.names() ?: return@let emptyList()
                (0 until names.length()).mapNotNull { index ->
                    val key = names.optString(index)
                    val definition = platforms.optJSONObject(key) ?: return@mapNotNull null
                    LxPlatformInfo(
                        key = key,
                        name = definition.optString("name"),
                        actions = definition.stringList("actions").ifEmpty { listOf("musicUrl") },
                        qualitys = definition.stringList("qualitys"),
                    )
                }
            }.orEmpty()
            console.append("[${source.name}] inited，支持平台: ${lastPlatforms.joinToString { it.key }}")
        }
    }

    override fun call(source: String, action: String, info: JSONObject, timeoutMs: Long): String? {
        synchronized(this) {
            val instance = js ?: throw LxException("私有音源未载入")
            val payload = JSONObject().put("source", source).put("action", action).put("info", info).toString()
            val previous = instance.evaluationTimeoutMillis
            instance.evaluationTimeoutMillis = timeoutMs
            try {
                val output = runBlocking {
                    instance.evaluate<Any?>("__auraCall(${quote(payload)});", "lx_call.js")
                    val error = instance.evaluate<Any?>("globalThis.__auraLastError")?.toString()
                    if (!error.isNullOrBlank() && error != "null") {
                        JSONObject().put("key", "error").put("message", error).toString()
                    } else {
                        instance.evaluate<Any?>("globalThis.__auraLastResult")?.toString()
                    }
                }
                console.append("$source/$action → ${output?.take(160)}")
                return output
            } catch (e: QuickJsInterruptedException) {
                console.append("$source/$action: 超时（${timeoutMs}ms）")
                throw LxException("落雪脚本执行超时：$action")
            } catch (t: Throwable) {
                console.append("$source/$action: ${t.message}")
                throw LxException(t.message ?: "脚本执行失败：$action")
            } finally {
                cancelAllTimers()
                abortAllCalls()
                runCatching { instance.evaluationTimeoutMillis = previous }
            }
        }
    }

    override fun close() {
        cancelAllTimers()
        abortAllCalls()
        runCatching { js?.close() }
        js = null
    }

    private fun cancelAllTimers() {
        val keys = activeTimers.keys.toList()
        for (key in keys) {
            activeTimers.remove(key)?.complete(false)
        }
    }

    private fun abortAllCalls() {
        val keys = activeCalls.keys.toList()
        for (key in keys) {
            runCatching { activeCalls.remove(key)?.cancel() }
        }
    }

    // ---------- 运行时与绑定 ----------

    private fun createRuntime(): QuickJs {
        val instance = QuickJs.create(Dispatchers.Default)
        instance.evaluationTimeoutMillis = 40_000
        instance.define("AuraLxNative") {
            function("onInited") { args ->
                inited = args.getOrNull(0)?.toString()
                // 初始化完成后立即释放后台心跳/测速悬挂定时器，防止阻塞 load 返回。
                cancelAllTimers()
                null
            }
            function("onInitError") { args ->
                val message = args.getOrNull(0)?.toString().orEmpty()
                console.append("脚本异常：$message")
                inited = JSONObject().put("key", "error").put("message", message).toString()
                cancelAllTimers()
                null
            }
            function("log") { args ->
                console.append(args.joinToString(" ") { it?.toString().orEmpty() })
                null
            }
            function("nextRequestId") { callSeq.getAndIncrement() }
            function("abortRequest") { args ->
                val id = args.getOrNull(0)?.toString()?.toIntOrNull() ?: return@function null
                runCatching { activeCalls.remove(id)?.cancel() }
                null
            }
            asyncFunction("httpRequest") { args ->
                val reqId = args.getOrNull(0)?.toString()?.toIntOrNull() ?: 0
                val url = args.getOrNull(1)?.toString().orEmpty()
                val options = args.getOrNull(2)?.toString().orEmpty()
                console.append("HTTP → ${url.take(90)}")
                val json = httpJson(reqId, url, options)
                val code = runCatching { JSONObject(json).optInt("statusCode") }.getOrDefault(0)
                if (code > 0) {
                    console.append("HTTP ← $code")
                } else {
                    val message = runCatching { JSONObject(json).optString("message") }.getOrDefault("")
                    console.append("HTTP ✗ ${url.take(60)} → ${message.take(60)}")
                }
                json
            }
            asyncFunction("sleep") { args ->
                val timerId = args.getOrNull(0)?.toString()?.toIntOrNull() ?: 0
                val delayMs = (args.getOrNull(1)?.toString()?.toDoubleOrNull()?.toLong() ?: 0L)
                    .coerceIn(0L, MAX_TIMER_DELAY_MS)
                if (delayMs <= 0L) return@asyncFunction true
                // 初始化阶段：已经拿到 inited，或定时器本身是长周期心跳，都不再阻塞脚本求值。
                if (loading && (inited != null || delayMs > 5_000L)) return@asyncFunction false
                val gate = CompletableDeferred<Boolean>()
                activeTimers[timerId] = gate
                try {
                    val cancelled = withTimeoutOrNull(delayMs) { gate.await() }
                    cancelled ?: true
                } finally {
                    activeTimers.remove(timerId)
                }
            }
            function("cancelTimer") { args ->
                val timerId = args.getOrNull(0)?.toString()?.toIntOrNull() ?: return@function null
                activeTimers.remove(timerId)?.complete(false)
                null
            }
            function("cancelAllTimers") {
                cancelAllTimers()
                null
            }
            function("md5") { args -> md5(args.getOrNull(0)?.toString().orEmpty()) }
            function("md5Bytes") { args -> md5Bytes(args.getOrNull(0)?.toString().orEmpty()) }
            function("randomBytes") { args ->
                randomBytes(args.getOrNull(0)?.toString()?.toIntOrNull() ?: 0)
            }
            function("bytesToBase64") { args -> bytesToBase64(args.getOrNull(0)?.toString().orEmpty()) }
            function("base64ToBytes") { args -> base64ToBytes(args.getOrNull(0)?.toString().orEmpty()) }
            function("utf8ToBase64") { args -> utf8ToBase64(args.getOrNull(0)?.toString().orEmpty()) }
            function("base64ToUtf8") { args -> base64ToUtf8(args.getOrNull(0)?.toString().orEmpty()) }
            function("aesEncrypt") { args -> aesEncryptCsv(args.getOrNull(0)?.toString().orEmpty()) }
            function("rsaEncrypt") { args -> rsaEncryptCsv(args.getOrNull(0)?.toString().orEmpty()) }
            function("zlibInflate") { args -> zlibInflateCsv(args.getOrNull(0)?.toString().orEmpty()) }
            function("zlibDeflate") { args -> zlibDeflateCsv(args.getOrNull(0)?.toString().orEmpty()) }
        }
        return instance
    }

    private suspend fun httpJson(reqId: Int, url: String, options: String): String = withContext(Dispatchers.IO) {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        if (isDeadHost(host)) {
            return@withContext errorJson("$host 近期多次失败，本次直接跳过")
        }
        val optsJson = runCatching { JSONObject(options.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val call = try {
            buildRequest(url, optsJson)
        } catch (t: Throwable) {
            return@withContext errorJson(t.message ?: "请求参数错误")
        }
        if (reqId > 0) activeCalls[reqId] = call
        try {
            call.execute().use { response ->
                val body = response.body
                val type = body?.contentType()?.toString().orEmpty()
                val finalUrl = response.request.url.toString()
                val headers = JSONObject()
                response.headers.forEach { (name, value) ->
                    val lower = name.lowercase(Locale.ROOT)
                    headers.put(lower, value)
                    if (lower != name) headers.put(name, value)
                }
                val isMedia = type.startsWith("audio/", ignoreCase = true) ||
                    type.startsWith("video/", ignoreCase = true) ||
                    type.startsWith("application/octet-stream", ignoreCase = true)
                val declared = body?.contentLength() ?: -1L
                if (isMedia || declared > MAX_BODY_BYTES) {
                    JSONObject()
                        .put("statusCode", response.code)
                        .put("statusMessage", response.message)
                        .put("url", finalUrl)
                        .put("headers", headers)
                        .put("body", "")
                        .put("raw", "")
                        .toString()
                } else {
                    val bytes = body?.bytes() ?: ByteArray(0)
                    val text = String(bytes, Charsets.UTF_8)
                    val forceJson = optsJson.optBoolean("json", false) || type.contains("json", ignoreCase = true)
                    val parsed: Any = if (forceJson || (text.startsWith("{") && text.endsWith("}")) || (text.startsWith("[") && text.endsWith("]"))) {
                        runCatching { JSONObject(text) }.getOrElse {
                            runCatching { JSONArray(text) }.getOrDefault(text)
                        }
                    } else {
                        text
                    }
                    JSONObject()
                        .put("statusCode", response.code)
                        .put("statusMessage", response.message)
                        .put("url", finalUrl)
                        .put("headers", headers)
                        .put("body", parsed)
                        .put("raw", Base64.getEncoder().encodeToString(bytes))
                        .toString()
                }
            }
        } catch (t: Throwable) {
            if (call.isCanceled()) {
                return@withContext errorJson("请求已取消")
            }
            if (t is java.io.IOException) {
                markDeadHost(host)
                console.append("$host 连不上，10 分钟内跳过")
            }
            errorJson("${t.javaClass.simpleName}: ${t.message ?: "网络请求失败"}")
        } finally {
            if (reqId > 0) activeCalls.remove(reqId)
        }
    }

    private fun errorJson(message: String): String =
        JSONObject().put("key", "error").put("message", message).toString()

    private fun quote(value: String): String = JSONObject.quote(value)

    private fun buildRequest(url: String, options: JSONObject): Call {
        val method = options.optString("method", "GET").uppercase(Locale.ROOT)
        val builder = Request.Builder().url(url)
        var hasContentType = false
        var contentTypeValue = "application/json; charset=utf-8"
        var hasUserAgent = false
        options.optJSONObject("headers")?.let { headers ->
            headers.names()?.let { names ->
                for (i in 0 until names.length()) {
                    val name = names.optString(i)
                    val value = headers.optString(name)
                    if (name.equals("Content-Type", ignoreCase = true)) {
                        hasContentType = true
                        if (value.isNotBlank()) contentTypeValue = value
                    }
                    if (name.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
                    builder.header(name, value)
                }
            }
        }
        if (!hasUserAgent) {
            builder.header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
        }
        val body: RequestBody? = when {
            options.has("form") || options.has("formData") -> {
                val form = options.optJSONObject("form") ?: options.optJSONObject("formData") ?: JSONObject()
                FormBody.Builder().apply {
                    form.names()?.let { names ->
                        for (i in 0 until names.length()) {
                            val key = names.optString(i)
                            add(key, form.optString(key))
                        }
                    }
                }.build()
            }
            options.has("body") && options.opt("body") != JSONObject.NULL -> {
                val raw = options.opt("body")
                val text = when (raw) {
                    is String -> raw
                    null -> ""
                    else -> raw.toString()
                }
                if (!hasContentType) builder.header("Content-Type", contentTypeValue)
                val mediaType = runCatching { contentTypeValue.toMediaType() }
                    .getOrElse { "application/json; charset=utf-8".toMediaType() }
                text.toRequestBody(mediaType)
            }
            method in setOf("POST", "PUT", "PATCH") -> "".toRequestBody("application/json".toMediaType())
            else -> null
        }
        builder.method(method, body)
        val followRedirects = options.optInt("follow_max", 5) > 0
        val timeout = options.optLong("timeout", 5_000L).coerceIn(1_000L, 12_000L)
        return httpClient.newBuilder()
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .callTimeout(timeout, TimeUnit.MILLISECONDS)
            .build()
            .newCall(builder.build())
    }

    // ---------- 加密 / 编码 / Zlib ----------

    private fun md5(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun md5Bytes(base64: String): String = MessageDigest.getInstance("MD5")
        .digest(runCatching { Base64.getDecoder().decode(base64) }.getOrDefault(ByteArray(0)))
        .joinToString("") { "%02x".format(it) }

    private fun randomBytes(size: Int): String {
        val bytes = ByteArray(size.coerceIn(0, 4096))
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun csvToBytes(csv: String): ByteArray {
        if (csv.isBlank()) return ByteArray(0)
        val parts = csv.split(',')
        val out = ByteArray(parts.size)
        for (i in parts.indices) out[i] = (parts[i].trim().toIntOrNull() ?: 0).toByte()
        return out
    }

    private fun bytesToCsv(bytes: ByteArray): String =
        if (bytes.isEmpty()) "" else bytes.joinToString(",") { (it.toInt() and 0xFF).toString() }

    private fun bytesToBase64(csv: String): String =
        Base64.getEncoder().encodeToString(csvToBytes(csv))

    private fun base64ToBytes(base64: String): String =
        runCatching { bytesToCsv(Base64.getMimeDecoder().decode(base64)) }.getOrDefault("")

    private fun utf8ToBase64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun base64ToUtf8(base64: String): String =
        runCatching { String(Base64.getMimeDecoder().decode(base64), Charsets.UTF_8) }.getOrDefault("")

    private fun aesEncryptCsv(json: String): String = runCatching {
        val o = JSONObject(json)
        val data = Base64.getDecoder().decode(o.optString("data"))
        val mode = o.optString("mode", "cbc").lowercase(Locale.ROOT)
        val key = csvToBytes(o.optString("key"))
        val iv = csvToBytes(o.optString("iv")).let { if (it.size >= 16) it.copyOf(16) else ByteArray(16) }
        val transformation = when {
            mode.contains("ecb") -> if (mode.contains("nopadding")) "AES/ECB/NoPadding" else "AES/ECB/PKCS5Padding"
            else -> if (mode.contains("nopadding")) "AES/CBC/NoPadding" else "AES/CBC/PKCS5Padding"
        }
        val cipher = Cipher.getInstance(transformation)
        val keySpec = SecretKeySpec(key, "AES")
        if (transformation.startsWith("AES/CBC")) {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv))
        } else {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec)
        }
        Base64.getEncoder().encodeToString(cipher.doFinal(data))
    }.getOrDefault("")

    private fun rsaEncryptCsv(json: String): String = runCatching {
        val o = JSONObject(json)
        val data = Base64.getDecoder().decode(o.optString("data"))
        val padding = o.optString("padding", "pkcs1").lowercase(Locale.ROOT)
        val pem = o.optString("key")
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s"), "")
        val spec = X509EncodedKeySpec(Base64.getDecoder().decode(pem))
        val transformation = when {
            padding.contains("nopadding") || padding == "none" -> "RSA/ECB/NoPadding"
            padding.contains("oaep") -> "RSA/ECB/OAEPWithSHA-1AndMGF1Padding"
            else -> "RSA/ECB/PKCS1Padding"
        }
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(spec))
        Base64.getEncoder().encodeToString(cipher.doFinal(data))
    }.getOrDefault("")

    private fun zlibInflateCsv(csv: String): String = runCatching {
        val input = csvToBytes(csv)
        if (input.isEmpty()) return@runCatching ""
        // 自动识别 GZIP (1F 8B)、标准 Zlib 头或裸 Deflate 数据流
        val bytes = if (input.size >= 2 && (input[0].toInt() and 0xFF) == 0x1F && (input[1].toInt() and 0xFF) == 0x8B) {
            GZIPInputStream(input.inputStream()).use { it.readBytes() }
        } else {
            inflateBytes(input, nowrap = false) ?: inflateBytes(input, nowrap = true) ?: ByteArray(0)
        }
        bytesToCsv(bytes)
    }.getOrDefault("")

    private fun inflateBytes(input: ByteArray, nowrap: Boolean): ByteArray? = runCatching {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(input.size * 2)
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count > 0) {
                    out.write(buf, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }.getOrNull()

    private fun zlibDeflateCsv(csv: String): String = runCatching {
        val input = csvToBytes(csv)
        if (input.isEmpty()) return@runCatching ""
        val deflater = Deflater()
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count <= 0) break
                out.write(buf, 0, count)
            }
            bytesToCsv(out.toByteArray())
        } finally {
            deflater.end()
        }
    }.getOrDefault("")

    companion object {
        private const val MAX_BODY_BYTES = 2L * 1024 * 1024
        private const val DEAD_HOST_TTL_MS = 10 * 60 * 1000L
        private const val MAX_TIMER_DELAY_MS = 15_000L

        private val HOST_JS = """
(function () {
  var handlers = {};
  globalThis.window = globalThis;
  globalThis.self = globalThis;

  // ---------- btoa / atob (Web Binary Latin-1 标准实现) ----------
  var B64_CHARS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=';
  if (typeof globalThis.btoa !== 'function') {
    globalThis.btoa = function (input) {
      var str = String(input);
      var output = '';
      for (var block = 0, charCode, i = 0, map = B64_CHARS;
           str.charAt(i | 0) || (map = '=', i % 1);
           output += map.charAt(63 & block >> 8 - i % 1 * 8)) {
        charCode = str.charCodeAt(i += 3 / 4);
        if (charCode > 0xFF) throw new Error('InvalidCharacterError: btoa Latin1 out of range');
        block = block << 8 | charCode;
      }
      return output;
    };
  }
  if (typeof globalThis.atob !== 'function') {
    globalThis.atob = function (input) {
      var str = String(input).replace(/=+$/, '').replace(/[\t\n\f\r ]+/g, '');
      if (str.length % 4 === 1) throw new Error('InvalidCharacterError: malformed base64');
      var output = '';
      for (var bc = 0, bs = 0, buffer, i = 0;
           buffer = str.charAt(i++);
           ~buffer && (bs = bc % 4 ? bs * 64 + buffer : buffer, bc++ % 4)
             ? output += String.fromCharCode(255 & bs >> (-2 * bc & 6)) : 0) {
        buffer = B64_CHARS.indexOf(buffer);
      }
      return output;
    };
  }

  // ---------- setTimeout / clearTimeout / setInterval / clearInterval ----------
  var __nextTimerId = 1;
  var __clearedTimers = {};
  globalThis.setTimeout = function (fn, delay) {
    var id = __nextTimerId++;
    var extraArgs = Array.prototype.slice.call(arguments, 2);
    var ms = Math.max(0, Number(delay) || 0);
    AuraLxNative.sleep(id, ms).then(function (fired) {
      if (!fired || __clearedTimers[id]) {
        delete __clearedTimers[id];
        return;
      }
      delete __clearedTimers[id];
      if (typeof fn === 'function') fn.apply(globalThis, extraArgs);
    });
    return id;
  };
  globalThis.clearTimeout = function (id) {
    var numId = Number(id) || 0;
    if (!numId) return;
    __clearedTimers[numId] = true;
    AuraLxNative.cancelTimer(numId);
  };
  globalThis.setInterval = function (fn, delay) {
    var id = __nextTimerId++;
    var extraArgs = Array.prototype.slice.call(arguments, 2);
    var ms = Math.max(10, Number(delay) || 10);
    function step() {
      if (__clearedTimers[id]) { delete __clearedTimers[id]; return; }
      AuraLxNative.sleep(id, ms).then(function (fired) {
        if (!fired || __clearedTimers[id]) { delete __clearedTimers[id]; return; }
        if (typeof fn === 'function') fn.apply(globalThis, extraArgs);
        step();
      });
    }
    step();
    return id;
  };
  globalThis.clearInterval = globalThis.clearTimeout;

  // ---------- URL & URLSearchParams 轻量标准实现 ----------
  if (typeof globalThis.URLSearchParams !== 'function') {
    function URLSearchParams(init) {
      this._pairs = [];
      if (!init) return;
      if (typeof init === 'string') {
        var q = init.charAt(0) === '?' ? init.slice(1) : init;
        if (!q) return;
        var parts = q.split('&');
        for (var i = 0; i < parts.length; i++) {
          if (!parts[i]) continue;
          var eq = parts[i].indexOf('=');
          var k = eq < 0 ? parts[i] : parts[i].slice(0, eq);
          var v = eq < 0 ? '' : parts[i].slice(eq + 1);
          this._pairs.push([
            decodeURIComponent(k.replace(/\+/g, ' ')),
            decodeURIComponent(v.replace(/\+/g, ' '))
          ]);
        }
      } else if (Array.isArray(init)) {
        for (var j = 0; j < init.length; j++) {
          if (init[j] && init[j].length >= 2) this.append(init[j][0], init[j][1]);
        }
      } else if (typeof init === 'object') {
        var keys = Object.keys(init);
        for (var m = 0; m < keys.length; m++) this.append(keys[m], init[keys[m]]);
      }
    }
    URLSearchParams.prototype.append = function (k, v) { this._pairs.push([String(k), String(v)]); };
    URLSearchParams.prototype.set = function (k, v) {
      var key = String(k), val = String(v), replaced = false, next = [];
      for (var i = 0; i < this._pairs.length; i++) {
        if (this._pairs[i][0] === key) {
          if (!replaced) { next.push([key, val]); replaced = true; }
        } else next.push(this._pairs[i]);
      }
      if (!replaced) next.push([key, val]);
      this._pairs = next;
    };
    URLSearchParams.prototype.get = function (k) {
      var key = String(k);
      for (var i = 0; i < this._pairs.length; i++) if (this._pairs[i][0] === key) return this._pairs[i][1];
      return null;
    };
    URLSearchParams.prototype.getAll = function (k) {
      var key = String(k), out = [];
      for (var i = 0; i < this._pairs.length; i++) if (this._pairs[i][0] === key) out.push(this._pairs[i][1]);
      return out;
    };
    URLSearchParams.prototype.has = function (k) { return this.get(k) !== null; };
    URLSearchParams.prototype.delete = function (k) {
      var key = String(k);
      this._pairs = this._pairs.filter(function (p) { return p[0] !== key; });
    };
    URLSearchParams.prototype.forEach = function (cb, thisArg) {
      for (var i = 0; i < this._pairs.length; i++) cb.call(thisArg, this._pairs[i][1], this._pairs[i][0], this);
    };
    URLSearchParams.prototype.toString = function () {
      return this._pairs.map(function (p) {
        return encodeURIComponent(p[0]).replace(/%20/g, '+') + '=' + encodeURIComponent(p[1]).replace(/%20/g, '+');
      }).join('&');
    };
    globalThis.URLSearchParams = URLSearchParams;
  }

  if (typeof globalThis.URL !== 'function') {
    function URL(input, base) {
      var raw = String(input || '').trim();
      if (base && !/^[a-zA-Z][a-zA-Z0-9+.-]*:\/\//.test(raw)) {
        var b = new URL(base);
        if (raw.indexOf('//') === 0) {
          raw = b.protocol + raw;
        } else if (raw.charAt(0) === '/') {
          raw = b.origin + raw;
        } else if (raw.charAt(0) === '?') {
          raw = b.origin + b.pathname + raw;
        } else if (raw.charAt(0) === '#') {
          raw = b.origin + b.pathname + b.search + raw;
        } else {
          var dir = b.pathname.slice(0, b.pathname.lastIndexOf('/') + 1);
          raw = b.origin + dir + raw;
        }
      }
      var match = /^([a-zA-Z][a-zA-Z0-9+.-]*:)\/\/([^/?#]+)(\/[^?#]*)?(\?[^#]*)?(#.*)?$/.exec(raw);
      if (!match) throw new TypeError('Invalid URL: ' + raw);
      this.protocol = match[1].toLowerCase();
      this.host = match[2];
      var colon = this.host.lastIndexOf(':');
      if (colon > 0 && this.host.indexOf(']') < colon) {
        this.hostname = this.host.slice(0, colon);
        this.port = this.host.slice(colon + 1);
      } else {
        this.hostname = this.host;
        this.port = '';
      }
      this.pathname = match[3] || '/';
      this._rawSearch = match[4] || '';
      this.hash = match[5] || '';
      this.origin = this.protocol + '//' + this.host;
      this.searchParams = new globalThis.URLSearchParams(this._rawSearch);
      var selfUrl = this;
      Object.defineProperty(this, 'search', {
        get: function () {
          var s = selfUrl.searchParams.toString();
          return s ? '?' + s : (selfUrl._rawSearch === '?' ? '' : selfUrl._rawSearch);
        },
        set: function (v) {
          selfUrl._rawSearch = v ? (String(v).charAt(0) === '?' ? String(v) : '?' + String(v)) : '';
          selfUrl.searchParams = new globalThis.URLSearchParams(selfUrl._rawSearch);
        }
      });
      Object.defineProperty(this, 'href', {
        get: function () { return selfUrl.origin + selfUrl.pathname + selfUrl.search + selfUrl.hash; }
      });
    }
    URL.prototype.toString = function () { return this.href; };
    URL.prototype.toJSON = function () { return this.href; };
    globalThis.URL = URL;
  }

  // ---------- LxBuffer / crypto / zlib ----------
  function LxBuffer(csv) {
    this.__csv = csv || '';
    this.length = this.__csv ? this.__csv.split(',').length : 0;
  }
  LxBuffer.prototype.toString = function (encoding) {
    var enc = String(encoding || 'utf8').toLowerCase();
    if (enc === 'base64') return AuraLxNative.bytesToBase64(this.__csv);
    if (enc === 'hex') {
      var out = '', parts = this.__csv ? this.__csv.split(',') : [];
      for (var i = 0; i < parts.length; i++) out += ('0' + (Number(parts[i]) & 255).toString(16)).slice(-2);
      return out;
    }
    return AuraLxNative.base64ToUtf8(AuraLxNative.bytesToBase64(this.__csv));
  };

  var buffer = {
    from: function (value, encoding) {
      var enc = String(encoding || 'utf8').toLowerCase();
      if (value instanceof LxBuffer) return new LxBuffer(value.__csv);
      if (typeof value === 'string') {
        if (enc === 'base64') return new LxBuffer(AuraLxNative.base64ToBytes(value));
        if (enc === 'hex') {
          var parts = [];
          for (var i = 0; i + 1 < value.length; i += 2) parts.push(parseInt(value.substr(i, 2), 16));
          return new LxBuffer(parts.join(','));
        }
        return new LxBuffer(AuraLxNative.base64ToBytes(AuraLxNative.utf8ToBase64(value)));
      }
      if (typeof value === 'number') {
        var zeros = [];
        for (var n = 0; n < value; n++) zeros.push(0);
        return new LxBuffer(zeros.join(','));
      }
      if (value && value.length !== undefined) return new LxBuffer(Array.prototype.join.call(value, ','));
      return new LxBuffer('');
    },
    alloc: function (size) { return buffer.from(Number(size) || 0); },
    concat: function (list) {
      if (!Array.isArray(list) || !list.length) return new LxBuffer('');
      var csvParts = [];
      for (var i = 0; i < list.length; i++) {
        var b = list[i] instanceof LxBuffer ? list[i] : buffer.from(list[i]);
        if (b.__csv) csvParts.push(b.__csv);
      }
      return new LxBuffer(csvParts.join(','));
    },
    bufToString: function (value, encoding) {
      if (typeof value === 'string') return value;
      return new LxBuffer(value && value.__csv ? value.__csv : '').toString(encoding);
    }
  };

  function toBuffer(v) {
    if (v === undefined || v === null || v === '') return new LxBuffer('');
    return v instanceof LxBuffer ? v : buffer.from(v);
  }

  var crypto = {
    md5: function (value) {
      if (value instanceof LxBuffer) return AuraLxNative.md5Bytes(AuraLxNative.bytesToBase64(value.__csv));
      return AuraLxNative.md5(String(value));
    },
    randomBytes: function (size) {
      return new LxBuffer(AuraLxNative.base64ToBytes(AuraLxNative.randomBytes(Number(size) || 0)));
    },
    aesEncrypt: function (data, mode, key, iv) {
      var dataBuf = toBuffer(data);
      var keyBuf = toBuffer(key);
      var ivBuf = toBuffer(iv);
      var payload = JSON.stringify({
        data: AuraLxNative.bytesToBase64(dataBuf.__csv),
        mode: String(mode || 'cbc'),
        key: keyBuf.__csv,
        iv: ivBuf.__csv
      });
      return new LxBuffer(AuraLxNative.base64ToBytes(AuraLxNative.aesEncrypt(payload)));
    },
    rsaEncrypt: function (data, key, padding) {
      var dataBuf = toBuffer(data);
      var payload = JSON.stringify({
        data: AuraLxNative.bytesToBase64(dataBuf.__csv),
        key: key instanceof LxBuffer ? key.toString('utf8') : String(key),
        padding: String(padding || 'pkcs1')
      });
      return new LxBuffer(AuraLxNative.base64ToBytes(AuraLxNative.rsaEncrypt(payload)));
    }
  };

  var zlib = {
    inflate: function (data) {
      return new Promise(function (resolve, reject) {
        try {
          var buf = toBuffer(data);
          var outCsv = AuraLxNative.zlibInflate(buf.__csv);
          resolve(new LxBuffer(outCsv));
        } catch (e) {
          reject(e);
        }
      });
    },
    deflate: function (data) {
      return new Promise(function (resolve, reject) {
        try {
          var buf = toBuffer(data);
          var outCsv = AuraLxNative.zlibDeflate(buf.__csv);
          resolve(new LxBuffer(outCsv));
        } catch (e) {
          reject(e);
        }
      });
    }
  };

  globalThis.console = {
    log: function () { AuraLxNative.log(Array.prototype.join.call(arguments, ' ')); },
    info: function () { AuraLxNative.log(Array.prototype.join.call(arguments, ' ')); },
    warn: function () { AuraLxNative.log(Array.prototype.join.call(arguments, ' ')); },
    error: function () { AuraLxNative.log(Array.prototype.join.call(arguments, ' ')); }
  };

  globalThis.lx = {
    version: '2.0.0',
    env: 'mobile',
    currentScriptInfo: {},
    EVENT_NAMES: { inited: 'inited', request: 'request', updateAlert: 'updateAlert' },
    on: function (name, handler) { handlers[name] = handler; },
    send: function (name, data) {
      if (name === 'inited') {
        AuraLxNative.onInited(JSON.stringify(data || {}));
      } else if (name === 'updateAlert' && data) {
        AuraLxNative.log('[updateAlert] ' + (data.log || JSON.stringify(data)));
      }
      return Promise.resolve();
    },
    request: function (url, options, callback) {
      var opts = options;
      var cb = callback;
      if (typeof opts === 'function') {
        cb = opts;
        opts = {};
      }
      opts = opts || {};
      var reqId = AuraLxNative.nextRequestId();
      var aborted = false;
      AuraLxNative.httpRequest(reqId, String(url), JSON.stringify(opts)).then(function (raw) {
        if (aborted || typeof cb !== 'function') return;
        var data;
        try { data = JSON.parse(raw); } catch (e) { data = { key: 'error', message: '响应不是 JSON' }; }
        if (data && data.key === 'error') {
          cb(new Error(data.message || '请求失败'), null, null);
        } else {
          if (data && typeof data.raw === 'string' && data.raw.length > 0) {
            data.raw = new LxBuffer(AuraLxNative.base64ToBytes(data.raw));
          }
          cb(null, data, data && data.body);
        }
      }, function (error) {
        if (aborted || typeof cb !== 'function') return;
        cb(new Error(String((error && error.message) || error)), null, null);
      });
      var cancel = function () {
        if (aborted) return;
        aborted = true;
        AuraLxNative.abortRequest(reqId);
      };
      cancel.abort = cancel;
      return cancel;
    },
    utils: {
      buffer: buffer,
      crypto: crypto,
      zlib: zlib
    }
  };

  globalThis.__auraSetScriptInfo = function (raw) { lx.currentScriptInfo = JSON.parse(raw); };

  globalThis.__auraLastResult = null;
  globalThis.__auraLastError = null;
  globalThis.__auraCall = function (payloadRaw) {
    __auraLastResult = null;
    __auraLastError = null;
    var handler = handlers.request;
    if (typeof handler !== 'function') {
      __auraLastError = '音源没有注册 request 处理器';
      return;
    }
    var started;
    try {
      started = handler(JSON.parse(payloadRaw));
    } catch (e) {
      __auraLastError = String((e && e.message) || e);
      AuraLxNative.cancelAllTimers();
      return;
    }
    Promise.resolve(started).then(function (result) {
      try { __auraLastResult = JSON.stringify(result === undefined ? null : result); }
      catch (e) { __auraLastResult = 'null'; }
      AuraLxNative.cancelAllTimers();
    }, function (error) {
      __auraLastError = String((error && error.message) || error);
      AuraLxNative.cancelAllTimers();
    });
  };
})();
        """.trimIndent()
    }
}
