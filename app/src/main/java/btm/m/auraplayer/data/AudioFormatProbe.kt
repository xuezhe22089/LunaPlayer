// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 播放前读取文件头做实际音质校验。
 *
 * 服务端标称的无损、Hi-Res 不一定可信，脚本也可能返回试听片段或错误页面。
 * 这里只取文件开头一小段字节，按魔数识别容器与关键参数，得出实际档位；
 * 探测超时或网络异常返回 uncertain，不拦截正常播放。
 */
data class AudioProbeResult(
    val valid: Boolean,
    val container: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val bits: Int = 0,
    val contentLength: Long = 0L,
    val isTrial: Boolean = false,
    val level: String = "",
    val uncertain: Boolean = false,
    val error: String = "",
    val elapsedMs: Long = 0L,
)

internal data class ProbeParseResult(
    val container: String,
    val codec: String,
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val bits: Int = 0,
    val level: String = "",
    val trial: Boolean = false,
    val error: String = "",
) {
    val valid: Boolean get() = error.isEmpty()
}

object AudioFormatProbe {
    private const val PROBE_BYTES = 65_536
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val TRIAL_LOSSY_BITRATE = 96_000
    private const val TRIAL_AAC_BITRATE = 48_000
    private val aacContainers = setOf("m4a", "mp4", "aac")

    private data class Cached(val result: AudioProbeResult, val expiresAtMs: Long)
    private data class RangeChunk(
        val bytes: ByteArray,
        val status: Int,
        val totalLength: Long,
        val error: String = "",
    )

    private val cache = ConcurrentHashMap<String, Cached>()

    fun clearCache() {
        cache.clear()
    }

    fun cached(url: String): AudioProbeResult? {
        val entry = cache[url] ?: return null
        if (entry.expiresAtMs <= System.currentTimeMillis()) {
            cache.remove(url)
            return null
        }
        return entry.result
    }

    fun probe(
        url: String,
        headers: Map<String, String> = emptyMap(),
        claimedLevel: String = "",
        durationMs: Long = 0L,
        timeoutMs: Long = 2_500L,
    ): AudioProbeResult {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return AudioProbeResult(valid = false, error = "非 HTTP 地址", elapsedMs = 0)
        }
        cached(url)?.let { cachedResult ->
            val adjusted = applyClaim(cachedResult, claimedLevel)
            return adjusted
        }
        val startNs = System.nanoTime()
        fun elapsed(): Long = (System.nanoTime() - startNs) / 1_000_000L

        val first = fetchRange(url, headers, 0L, PROBE_BYTES - 1L, timeoutMs)
        if (first.error.isNotBlank()) {
            val uncertain = first.error.contains("timeout", true) || first.error.contains("超时") ||
                first.error.contains("Failed to connect", true) || first.error.contains("unable to resolve", true) ||
                first.error.contains("Socket", true) || first.error.contains("EOF", true)
            return AudioProbeResult(
                valid = uncertain,
                uncertain = uncertain,
                error = first.error,
                elapsedMs = elapsed(),
            )
        }
        if (first.status != 200 && first.status != 206) {
            return AudioProbeResult(
                valid = false,
                uncertain = first.status >= 500,
                error = "HTTP ${first.status}",
                elapsedMs = elapsed(),
            )
        }
        var bytes = first.bytes
        var totalLength = first.totalLength
        if (bytes.isEmpty()) {
            return AudioProbeResult(valid = false, error = "响应为空", elapsedMs = elapsed())
        }

        // 跳过 ID3v2：标签较大时再补取一段音频数据。
        var audioOffset = 0
        if (bytes.size >= 10 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
            val tagSize = ((bytes[6].toInt() and 0x7F) shl 21) or
                ((bytes[7].toInt() and 0x7F) shl 14) or
                ((bytes[8].toInt() and 0x7F) shl 7) or
                (bytes[9].toInt() and 0x7F)
            audioOffset = 10 + tagSize
            if (audioOffset >= bytes.size && (totalLength == 0L || audioOffset < totalLength)) {
                val second = fetchRange(url, headers, audioOffset.toLong(), audioOffset + PROBE_BYTES - 1L, timeoutMs)
                if (second.error.isBlank() && (second.status == 200 || second.status == 206) && second.bytes.isNotEmpty()) {
                    bytes = second.bytes
                    if (second.totalLength > 0L) totalLength = second.totalLength
                } else {
                    return AudioProbeResult(valid = true, uncertain = true, error = "ID3 标签过大，无法读取音频头", elapsedMs = elapsed())
                }
            } else if (audioOffset < bytes.size) {
                bytes = bytes.copyOfRange(audioOffset, bytes.size)
            }
        }

        val parsed = parseAudioHeader(bytes, totalLength, durationMs)
        val elapsedMs = elapsed()
        val result = AudioProbeResult(
            valid = parsed.valid,
            container = parsed.container,
            codec = parsed.codec,
            bitrate = parsed.bitrate,
            sampleRate = parsed.sampleRate,
            bits = parsed.bits,
            contentLength = totalLength,
            isTrial = parsed.trial,
            level = parsed.level,
            error = parsed.error,
            elapsedMs = elapsedMs,
        )
        if (result.valid || result.error.startsWith("HTTP")) {
            if (cache.size > 128) {
                val now = System.currentTimeMillis()
                cache.entries.removeAll { it.value.expiresAtMs <= now }
            }
            cache[url] = Cached(result, System.currentTimeMillis() + CACHE_TTL_MS)
        }
        return applyClaim(result, claimedLevel)
    }

    /** 按声明档位修正试听判断：声明无损但实际是有损时按实际档位记录，不额外报错。 */
    private fun applyClaim(result: AudioProbeResult, claimedLevel: String): AudioProbeResult {
        if (!result.valid || claimedLevel.isBlank()) return result
        val claimedRank = AudioSourceRoutingEngine.qualityRankOf(claimedLevel)
        val actualRank = AudioSourceRoutingEngine.qualityRankOf(result.level)
        // 官方空间音频、全景声等探针无法识别，只对不高于 Hi-Res 的声明做降级/升级修正。
        if (claimedRank < 0 || claimedRank > btm.m.auraplayer.playback.StreamQuality.HIRES.ordinal) return result
        if (result.level.isBlank()) return result
        val trial = result.isTrial || isTrialBitrate(result.bitrate, result.container)
        if (actualRank != claimedRank || trial != result.isTrial) {
            return result.copy(isTrial = trial)
        }
        return result
    }

    private fun isTrialBitrate(bitrate: Int, container: String): Boolean {
        if (bitrate <= 0) return false
        val threshold = if (container in aacContainers) TRIAL_AAC_BITRATE else TRIAL_LOSSY_BITRATE
        return bitrate < threshold
    }

    private fun fetchRange(
        url: String,
        headers: Map<String, String>,
        start: Long,
        end: Long,
        timeoutMs: Long,
    ): RangeChunk {
        return try {
            val builder = Request.Builder().url(url)
                .header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity")
            headers.forEach { (key, value) ->
                if (!key.equals("Range", ignoreCase = true) && !key.equals("Accept-Encoding", ignoreCase = true)) {
                    runCatching { builder.header(key, value) }
                }
            }
            val client = CloudHttpClient.media.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
            client.newCall(builder.build()).execute().use { response ->
                val total = parseTotalLength(response.header("Content-Range")) ?: response.header("Content-Length")?.toLongOrNull() ?: 0L
                val sink = java.io.ByteArrayOutputStream()
                response.body?.byteStream()?.use { input ->
                    val buffer = ByteArray(8_192)
                    var remaining = PROBE_BYTES
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        remaining -= read
                    }
                }
                RangeChunk(sink.toByteArray(), response.code, total)
            }
        } catch (e: IOException) {
            val message = e.message.takeIf { !it.isNullOrBlank() } ?: e.javaClass.simpleName
            RangeChunk(ByteArray(0), 0, 0L, message)
        } catch (e: RuntimeException) {
            RangeChunk(ByteArray(0), 0, 0L, e.message.takeIf { !it.isNullOrBlank() } ?: "探测失败")
        }
    }

    private fun parseTotalLength(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        return contentRange.substringAfterLast('/', "").trim().toLongOrNull()
    }

    /** 纯函数解析，方便单元测试直接喂字节。 */
    internal fun parseAudioHeader(bytes: ByteArray, totalLength: Long = 0L, durationMs: Long = 0L): ProbeParseResult {
        if (bytes.isEmpty()) return ProbeParseResult("", "", error = "没有音频数据")
        ascii(bytes, 0, 4).let { magic ->
            when (magic) {
                "fLaC" -> return parseFlac(bytes, totalLength)
                "OggS" -> return parseOgg(bytes, totalLength, durationMs)
                "RIFF" -> if (ascii(bytes, 8, 4) == "WAVE") return parseWav(bytes)
            }
        }
        if (bytes.size >= 8 && ascii(bytes, 4, 4) == "ftyp") {
            return parseM4a(bytes, totalLength, durationMs)
        }
        parseMp3(bytes, totalLength, durationMs)?.let { return it }
        return ProbeParseResult("", "", error = "响应不是可识别的音频")
    }

    private fun parseFlac(bytes: ByteArray, totalLength: Long): ProbeParseResult {
        // 4 字节 "fLaC" + 4 字节 metadata block header + 18 字节 STREAMINFO 固定字段（含 8 字节打包字段）。
        if (bytes.size < 26) return ProbeParseResult("flac", "FLAC", error = "FLAC 头不完整")
        // 第一个 metadata block 必须是 STREAMINFO。
        val blockType = bytes[4].toInt() and 0x7F
        if (blockType != 0) return ProbeParseResult("flac", "FLAC", error = "FLAC 缺少 STREAMINFO")
        // STREAMINFO 数据区从绝对偏移 8 开始：min/max block size 共 4 字节（8..11），
        // min/max frame size 共 6 字节（12..17），采样率、声道、位深与总采样数的打包字段从绝对偏移 18 开始。
        val packed = 18
        if (packed + 8 > bytes.size) return ProbeParseResult("flac", "FLAC", error = "FLAC STREAMINFO 不完整")
        val b0 = bytes[packed].toInt() and 0xFF
        val b1 = bytes[packed + 1].toInt() and 0xFF
        val b2 = bytes[packed + 2].toInt() and 0xFF
        val b3 = bytes[packed + 3].toInt() and 0xFF
        val sampleRate = (b0 shl 12) or (b1 shl 4) or (b2 ushr 4)
        val bits = (((b2 and 0x01) shl 4) or (b3 ushr 4)) + 1
        var totalSamples = (b3 and 0x0F).toLong()
        for (i in 4..7) {
            totalSamples = (totalSamples shl 8) or (bytes[packed + i].toLong() and 0xFF)
        }
        val durationSec = if (sampleRate > 0 && totalSamples > 0) totalSamples.toDouble() / sampleRate else 0.0
        val bitrate = if (durationSec > 0.0 && totalLength > 0) ((totalLength * 8.0) / durationSec).toInt() else 0
        val level = if (bits >= 24 || sampleRate > 48_000) "hires" else "lossless"
        return ProbeParseResult(
            container = "flac",
            codec = "FLAC",
            bitrate = bitrate,
            sampleRate = sampleRate,
            bits = bits,
            level = level,
        )
    }

    private fun parseMp3(bytes: ByteArray, totalLength: Long, durationMs: Long): ProbeParseResult? {
        val limit = minOf(bytes.size - 4, 4096)
        var frameIndex = -1
        for (i in 0..limit) {
            if ((bytes[i].toInt() and 0xFF) == 0xFF && (bytes[i + 1].toInt() and 0xE0) == 0xE0) {
                val layer = (bytes[i + 1].toInt() ushr 1) and 0x03
                val bitrateIndex = (bytes[i + 2].toInt() ushr 4) and 0x0F
                val sampleRateIndex = (bytes[i + 2].toInt() ushr 2) and 0x03
                if (layer != 0 && bitrateIndex in 1..14 && sampleRateIndex != 3) {
                    frameIndex = i
                    break
                }
            }
        }
        if (frameIndex < 0) return null
        val b1 = bytes[frameIndex + 1].toInt() and 0xFF
        val b2 = bytes[frameIndex + 2].toInt() and 0xFF
        val versionBits = (b1 ushr 3) and 0x03 // 3=MPEG1, 2=MPEG2, 0=MPEG2.5
        val layerBits = (b1 ushr 1) and 0x03 // 1=Layer III
        val bitrateIndex = (b2 ushr 4) and 0x0F
        val sampleRateIndex = (b2 ushr 2) and 0x03
        val mpeg1 = versionBits == 3
        val layer3BitratesMpeg1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
        val layer3BitratesMpeg2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
        val layer1Bitrates = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448, 0)
        val bitrateKbps = when {
            layerBits == 3 -> layer1Bitrates[bitrateIndex]
            mpeg1 -> layer3BitratesMpeg1[bitrateIndex]
            else -> layer3BitratesMpeg2[bitrateIndex]
        }
        val baseRates = intArrayOf(44_100, 48_000, 32_000)
        var sampleRate = baseRates[sampleRateIndex]
        if (!mpeg1) sampleRate = if (versionBits == 2) sampleRate / 2 else sampleRate / 4
        val frameBitrate = bitrateKbps * 1000
        val durationSec = durationMs / 1000.0
        val sizeBitrate = if (totalLength > 0 && durationSec > 0) (totalLength * 8.0 / durationSec).toInt() else 0
        // 用文件大小估算更能识别试听片段，固定帧码率作为后备。
        val bitrate = if (sizeBitrate > 0) sizeBitrate else frameBitrate
        val level = when {
            bitrate >= 256_000 -> "exhigh"
            bitrate >= 160_000 -> "higher"
            else -> "standard"
        }
        val trial = bitrate > 0 && bitrate < TRIAL_LOSSY_BITRATE
        return ProbeParseResult("mp3", "MP3", bitrate = bitrate, sampleRate = sampleRate, bits = 0, level = level, trial = trial)
    }

    private fun parseM4a(bytes: ByteArray, totalLength: Long, durationMs: Long): ProbeParseResult {
        val brand = ascii(bytes, 8, 4).lowercase(Locale.ROOT)
        val durationSec = durationMs / 1000.0
        val bitrate = if (totalLength > 0 && durationSec > 0) (totalLength * 8.0 / durationSec).toInt() else 0
        val trial = bitrate > 0 && bitrate < TRIAL_AAC_BITRATE
        val level = when {
            bitrate >= 256_000 -> "exhigh"
            bitrate >= 160_000 -> "higher"
            else -> "standard"
        }
        return ProbeParseResult(
            container = if (brand == "m4a " || brand == "m4b ") "m4a" else "mp4",
            codec = "AAC",
            bitrate = bitrate,
            level = level,
            trial = trial,
        )
    }

    private fun parseOgg(bytes: ByteArray, totalLength: Long, durationMs: Long): ProbeParseResult {
        val header = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
        val isOpus = header.contains("OpusHead")
        val codec = if (isOpus) "OPUS" else if (header.contains("vorbis")) "VORBIS" else "OGG"
        val durationSec = durationMs / 1000.0
        val bitrate = if (totalLength > 0 && durationSec > 0) (totalLength * 8.0 / durationSec).toInt() else 0
        val trial = bitrate > 0 && bitrate < TRIAL_LOSSY_BITRATE
        val level = when {
            bitrate >= 256_000 -> "exhigh"
            bitrate >= 160_000 -> "higher"
            else -> "standard"
        }
        return ProbeParseResult(
            "ogg", codec,
            bitrate = bitrate,
            sampleRate = if (isOpus) 48_000 else 0,
            level = level,
            trial = trial,
        )
    }

    private fun parseWav(bytes: ByteArray): ProbeParseResult {
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val id = ascii(bytes, offset, 4)
            val size = (bytes[offset + 4].toInt() and 0xFF) or
                ((bytes[offset + 5].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 6].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 7].toInt() and 0xFF) shl 24)
            if (id == "fmt " && offset + 8 + 16 <= bytes.size) {
                val base = offset + 8
                val channels = (bytes[base + 2].toInt() and 0xFF) or ((bytes[base + 3].toInt() and 0xFF) shl 8)
                val sampleRate = (bytes[base + 4].toInt() and 0xFF) or
                    ((bytes[base + 5].toInt() and 0xFF) shl 8) or
                    ((bytes[base + 6].toInt() and 0xFF) shl 16) or
                    ((bytes[base + 7].toInt() and 0xFF) shl 24)
                val bits = (bytes[base + 14].toInt() and 0xFF) or ((bytes[base + 15].toInt() and 0xFF) shl 8)
                val bitrate = sampleRate * channels * bits
                return ProbeParseResult("wav", "PCM", bitrate = bitrate, sampleRate = sampleRate, bits = bits, level = "lossless")
            }
            offset += 8 + size + (size and 1)
        }
        return ProbeParseResult("wav", "PCM", level = "lossless")
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > bytes.size) return ""
        return String(bytes, offset, length, Charsets.ISO_8859_1)
    }
}