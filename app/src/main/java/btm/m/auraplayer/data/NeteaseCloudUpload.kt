package btm.m.auraplayer.data

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

internal class NeteaseCloudUpload(
    private val context: Context,
    private val endpoint: String,
    private val cookie: String,
    apiClient: OkHttpClient,
) {
    private val resolver = context.contentResolver
    private val official = OfficialNeteaseClient({ cookie }, apiClient)
    private val client = apiClient.newBuilder()
        .retryOnConnectionFailure(false)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    suspend fun upload(uri: Uri, song: Song?) {
        val file = withContext(Dispatchers.IO) { readFileInfo(uri, song) }
        if (endpoint.isBlank()) uploadOfficial(file) else uploadWithService(file)
    }

    private suspend fun readFileInfo(uri: Uri, song: Song?): AudioFile {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT || uri.scheme == ContentResolver.SCHEME_FILE)
        val attributes = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val size = cursor.getColumnIndex(OpenableColumns.SIZE)
                        (if (name >= 0) cursor.getString(name) else null) to
                            (if (size >= 0 && !cursor.isNull(size)) cursor.getLong(size) else -1L)
                    } else null
                }
        } else null
        val name = song?.fileName?.takeIf(String::isNotBlank)
            ?: attributes?.first?.takeIf(String::isNotBlank)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
            ?: throw IOException("MISSING_FILENAME")
        val mime = resolver.getType(uri)?.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
        val open: () -> InputStream = { resolver.openInputStream(uri) ?: throw IOException("UNREADABLE_AUDIO") }
        var size = attributes?.second ?: -1L
        var md5 = ""
        if (endpoint.isBlank()) {
            val digest = MessageDigest.getInstance("MD5")
            size = 0
            open().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                    size += read
                }
            }
            if (size == 0L) throw IOException("EMPTY_AUDIO")
            md5 = digest.digest().joinToString("") { "%02x".format(it) }
        }
        val tags = if (song == null && endpoint.isBlank()) {
            try {
                MediaMetadataRetriever().use {
                    it.setDataSource(context, uri)
                    listOf(
                        it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty(),
                        it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                        it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
                    )
                }
            } catch (_: RuntimeException) {
                emptyList()
            }
        } else emptyList()
        return AudioFile(
            name, size, mime, md5, open,
            song?.title ?: tags.getOrElse(0) { "" },
            song?.artist ?: tags.getOrElse(1) { "" },
            song?.album ?: tags.getOrElse(2) { "" },
        )
    }

    private suspend fun uploadWithService(file: AudioFile) {
        val url = (NeteaseApi.normalizeEndpoint(endpoint) + "/cloud").toHttpUrl()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("timestamp", System.currentTimeMillis().toString())
            .addFormDataPart("cookie", cookie)
            .addFormDataPart("songFile", file.name, file.body())
            .build()
        client.newCall(Request.Builder().url(url).post(body).build()).awaitUpload { it.readNeteaseJson() }
    }

    // NetEase upload protocol follows NeteaseCloudMusicApiEnhanced's cloud module and songUpload plugin.
    private suspend fun uploadOfficial(file: AudioFile) {
        val bitrate = "999000"
        val check = api("/api/cloud/upload/check", JSONObject()
            .put("bitrate", bitrate).put("ext", "").put("length", file.size)
            .put("md5", file.md5).put("songId", "0").put("version", 1))
        val songId = check.getString("songId")
        val filename = file.name.substringBeforeLast('.').filterNot(Char::isWhitespace).replace('.', '_')
        val ext = file.name.substringAfterLast('.', "").lowercase()
        val allocation = JSONObject().put("bucket", "").put("ext", ext).put("filename", filename)
            .put("local", false).put("nos_product", 3).put("type", "audio").put("md5", file.md5)
        val resource = api("/api/nos/token/alloc", allocation).getJSONObject("result").get("resourceId")
        if (check.getBoolean("needUpload")) {
            val token = api("/api/nos/token/alloc", allocation.put("bucket", UPLOAD_BUCKET), eapi = false)
                .getJSONObject("result")
            uploadToNos(file, token)
        }
        val info = api("/api/upload/cloud/info/v2", JSONObject()
            .put("md5", file.md5).put("songid", songId).put("filename", file.name)
            .put("song", file.title.ifBlank { file.name.substringBeforeLast('.') })
            .put("album", file.album).put("artist", file.artist)
            .put("bitrate", bitrate).put("resourceId", resource))
        api("/api/cloud/pub/v2", JSONObject().put("songid", info.get("songId")))
    }

    private suspend fun api(path: String, data: JSONObject, eapi: Boolean = true): JSONObject =
        client.newCall(official.buildCloudUploadRequest(path, data, eapi)).awaitUpload { it.readNeteaseJson() }

    private suspend fun uploadToNos(file: AudioFile, token: JSONObject) {
        val lookup = "https://wanproxy.127.net/lbs".toHttpUrl().newBuilder()
            .addQueryParameter("version", "1.0").addQueryParameter("bucketname", UPLOAD_BUCKET).build()
        val hosts = client.newCall(Request.Builder().url(lookup).build())
            .awaitUpload { it.readNeteaseJson().getJSONArray("upload") }
        val server = (0 until hosts.length()).firstNotNullOfOrNull { index ->
            hosts.optString(index).toHttpUrlOrNull()?.takeIf { it.host.endsWith(".127.net") }
        } ?: throw IOException("INVALID_NOS_HOST")
        val url = server.newBuilder().scheme("https")
            .addPathSegment(UPLOAD_BUCKET).addPathSegment(token.getString("objectKey"))
            .addQueryParameter("offset", "0").addQueryParameter("complete", "true")
            .addQueryParameter("version", "1.0").build()
        val request = Request.Builder().url(url)
            .header("x-nos-token", token.getString("token"))
            .header("Content-MD5", file.md5)
            .post(file.body()).build()
        client.newCall(request).awaitUpload {
            if (!it.isSuccessful) throw CloudApiException(it.code, "HTTP ${it.code}")
        }
    }

    private data class AudioFile(
        val name: String,
        val size: Long,
        val mime: MediaType,
        val md5: String,
        val open: () -> InputStream,
        val title: String,
        val artist: String,
        val album: String,
    ) {
        fun body(): RequestBody = object : RequestBody() {
            override fun contentType() = mime
            override fun contentLength() = size
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                open().source().use { sink.writeAll(it) }
            }
        }
    }

    private companion object {
        const val UPLOAD_BUCKET = "jd-musicrep-privatecloud-audio-public"
    }
}

private suspend fun <T> Call.awaitUpload(read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) {
            continuation.resumeWith(runCatching { response.use(read) })
        }
    })
}
