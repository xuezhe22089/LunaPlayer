package btm.m.auraplayer.data

import btm.m.auraplayer.playback.StreamQuality

/**
 * 落雪脚本声明的音质档位。
 *
 * 脚本只给一个字符串（`128k` / `flac24bit` / `atmos`…），没有码率等参数，所以这里是**标称值**：
 * 用于下拉里展示真实档位名与编码，而不是笼统的「标准 / 较高 / 无损」。
 */
data class LxQuality(
    /** 脚本原始档位，解析时原样回传给 `musicUrl`。 */
    val level: String,
    /** 展示名，如 FLAC 24bit、Atmos。 */
    val label: String,
    val codec: String,
    val bitrate: Int,
    val sampleRate: Int,
    val bits: Int,
    /** 映射到播放器使用的档位。 */
    val stream: StreamQuality,
) {
    /** 例："FLAC 24bit · FLAC · 96kHz" */
    val detail: String
        get() = buildList {
            add(label)
            if (codec.isNotBlank() && !label.contains(codec, ignoreCase = true)) add(codec)
            if (sampleRate > 0) add("${sampleRate / 1000}kHz")
            if (bitrate > 0) add("${bitrate / 1000}kbps")
        }.joinToString(" · ")
}

object LxQualities {
    private val known = listOf(
        LxQuality("128k", "128k", "MP3", 128_000, 44_100, 16, StreamQuality.STANDARD),
        LxQuality("192k", "192k", "MP3", 192_000, 44_100, 16, StreamQuality.HIGHER),
        LxQuality("320k", "320k", "MP3", 320_000, 44_100, 16, StreamQuality.HIGH),
        LxQuality("flac", "FLAC", "FLAC", 0, 44_100, 16, StreamQuality.LOSSLESS),
        LxQuality("flac24bit", "FLAC 24bit", "FLAC", 0, 96_000, 24, StreamQuality.HIRES),
        LxQuality("hires", "Hi-Res", "FLAC", 0, 96_000, 24, StreamQuality.HIRES),
        LxQuality("24bit", "24bit", "FLAC", 0, 96_000, 24, StreamQuality.HIRES),
        LxQuality("atmos", "Atmos", "E-AC3", 0, 48_000, 16, StreamQuality.SPATIAL),
        LxQuality("atmos_plus", "Atmos Plus", "E-AC3", 0, 48_000, 16, StreamQuality.SURROUND),
        LxQuality("master", "Master", "FLAC", 0, 192_000, 24, StreamQuality.MASTER),
        LxQuality("dolby", "Dolby", "E-AC3", 0, 48_000, 16, StreamQuality.DOLBY),
        LxQuality("sky", "沉浸声", "E-AC3", 0, 48_000, 16, StreamQuality.SURROUND),
        LxQuality("vivid", "臻音", "FLAC", 0, 96_000, 24, StreamQuality.VIVID),
        LxQuality("jyeffect", "空间音效", "E-AC3", 0, 48_000, 16, StreamQuality.SPATIAL),
        LxQuality("jymaster", "母带", "FLAC", 0, 192_000, 24, StreamQuality.MASTER),
    )

    /** 从低到高，用于降级时选「不高于目标档位」的最高一档。 */
    private val ladder = listOf(
        "128k", "192k", "320k", "flac", "flac24bit", "hires",
        "atmos", "atmos_plus", "dolby", "sky", "vivid", "master",
    )

    /** 已知档位名到档位的索引，供显示层把私有音源档位名换算成播放器档位。 */
    val knownLevels: Map<String, LxQuality> = known.associateBy { it.level }

    fun of(level: String): LxQuality = known.firstOrNull { it.level == level } ?: LxQuality(
        level = level,
        label = level,
        codec = if (level.contains("flac", true) || level.contains("bit", true)) "FLAC" else "MP3",
        bitrate = 0,
        sampleRate = 0,
        bits = 0,
        stream = StreamQuality.HIGH,
    )

    /** 播放器档位 → 首选落雪档位。 */
    fun preferredLevel(stream: StreamQuality): String = when (stream) {
        StreamQuality.STANDARD -> "128k"
        StreamQuality.HIGHER -> "192k"
        StreamQuality.HIGH -> "320k"
        StreamQuality.LOSSLESS -> "flac"
        StreamQuality.HIRES -> "flac24bit"
        StreamQuality.SPATIAL -> "atmos"
        StreamQuality.SURROUND -> "atmos_plus"
        StreamQuality.DOLBY -> "dolby"
        StreamQuality.VIVID -> "vivid"
        StreamQuality.MASTER -> "master"
    }

    /**
     * 目标档位不可用时向下回退：只在「不高于目标」的档位里挑最高的一档，
     * 绝不越级（避免选了 320k 却拿到 flac 造成流量意外）。
     */
    fun pick(available: List<String>, stream: StreamQuality): String {
        if (available.isEmpty()) return preferredLevel(stream)
        val target = preferredLevel(stream)
        if (target in available) return target
        val targetIndex = ladder.indexOf(target).takeIf { it >= 0 } ?: ladder.lastIndex
        return available.filter { ladder.indexOf(it) in 0..targetIndex }
            .maxByOrNull { ladder.indexOf(it) }
            ?: available.minByOrNull { ladder.indexOf(it).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
            ?: available.first()
    }
}
