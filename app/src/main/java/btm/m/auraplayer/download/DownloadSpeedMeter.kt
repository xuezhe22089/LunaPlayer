package btm.m.auraplayer.download

/**
 * 下载速度与剩余时间估算。
 *
 * 用最近 [windowMs] 的采样做滑动平均，避免单次读取抖动让 UI 跳变。
 * 所有方法都在同一个下载协程里调用，不做额外同步。
 */
internal class DownloadSpeedMeter(private val windowMs: Long = 3_000L) {
    private data class Sample(val bytes: Long, val atMs: Long)

    private val samples = ArrayDeque<Sample>()
    private var lastBytes = 0L
    private var lastAtMs = 0L
    private var smoothedBytesPerSecond = 0.0

    fun reset() {
        samples.clear()
        lastBytes = 0L
        lastAtMs = 0L
        smoothedBytesPerSecond = 0.0
    }

    /**
     * 传入累计写入字节数，返回平滑后的速度（byte/s）。
     * 首次调用或采样间隔不足 250ms 时沿用上一次结果。
     */
    fun update(bytes: Long, nowMs: Long = System.currentTimeMillis()): Long {
        if (bytes < lastBytes) {
            reset()
        }
        if (lastAtMs == 0L) {
            lastBytes = bytes
            lastAtMs = nowMs
            return 0L
        }
        val elapsed = nowMs - lastAtMs
        if (elapsed < MIN_SAMPLE_INTERVAL_MS) return smoothedBytesPerSecond.toLong()
        val instant = (bytes - lastBytes).toDouble() * 1000.0 / elapsed
        lastBytes = bytes
        lastAtMs = nowMs
        samples.addLast(Sample(bytes, nowMs))
        while (samples.size > 2 && nowMs - samples.first().atMs > windowMs) {
            samples.removeFirst()
        }
        smoothedBytesPerSecond = if (samples.size < 2) {
            instant.coerceAtLeast(0.0)
        } else {
            val first = samples.first()
            val last = samples.last()
            val span = (last.atMs - first.atMs).coerceAtLeast(1L)
            ((last.bytes - first.bytes).toDouble() * 1000.0 / span).coerceAtLeast(0.0)
        }
        return smoothedBytesPerSecond.toLong()
    }

    /** 剩余字节按当前速度估算的秒数；速度未知或已下完时返回 0。 */
    fun etaSeconds(remainingBytes: Long): Long {
        if (remainingBytes <= 0L || smoothedBytesPerSecond < 1.0) return 0L
        return (remainingBytes / smoothedBytesPerSecond).toLong().coerceIn(0L, MAX_ETA_SECONDS)
    }

    private companion object {
        const val MIN_SAMPLE_INTERVAL_MS = 250L
        const val MAX_ETA_SECONDS = 7L * 24 * 60 * 60
    }
}
