// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import btm.m.auraplayer.BuildConfig
import btm.m.auraplayer.playback.PlaybackAudioCache
import btm.m.auraplayer.rear.RearPrivilegeState
import btm.m.auraplayer.rear.RearScreenPrivilegeManager
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

data class PerformanceSnapshot(
    val fps: Float = 0f,
    val frameTimeMs: Float = 0f,
    val refreshRateHz: Float = 60f,
    val jankFrames: Int = 0,
    val totalFrames: Int = 0,
    val jvmUsedBytes: Long = 0L,
    val jvmTotalBytes: Long = 0L,
    val jvmMaxBytes: Long = 0L,
    val nativeAllocatedBytes: Long = 0L,
    val nativeHeapBytes: Long = 0L,
    val sysAvailMemBytes: Long = 0L,
    val sysTotalMemBytes: Long = 0L,
    val sysLowMemory: Boolean = false,
    val coilMemBytes: Long = 0L,
    val coilMemMaxBytes: Long = 0L,
    val processCpuPercent: Float = 0f,
    val cpuCores: Int = 1,
    val threadCount: Int = 0,
    val batteryPercent: Int = -1,
    val batteryCharging: Boolean = false,
    val batteryTempC: Float? = null,
    val batteryCurrentMa: Int? = null,
    val thermalStatus: Int = PowerManager.THERMAL_STATUS_NONE,
    val activeOutputDeviceType: Int = AudioDeviceInfo.TYPE_UNKNOWN,
    val activeOutputDeviceName: String = "",
    val timestampMs: Long = 0L,
)

data class DiskCacheSnapshot(
    val artworkCacheBytes: Long = 0L,
    val audioCacheBytes: Long = 0L,
    val metadataCacheBytes: Long = 0L,
) {
    val totalBytes: Long
        get() = artworkCacheBytes + audioCacheBytes + metadataCacheBytes
}

data class PrivilegedPerformanceSnapshot(
    val cpuFreqSummary: String = "",
    val loadAverage: String = "",
    val socTempC: Float? = null,
    val pssTotalKb: Long? = null,
    val rssTotalKb: Long? = null,
    val gfxTotalFrames: Int? = null,
    val gfxJankyFrames: Int? = null,
    val gfxJankyPercent: String = "",
    val gfxPercentileSummary: String = "",
    val audioFlingerSummary: String = "",
    val updatedAtMs: Long = 0L,
)

class ProcessCpuSampler {
    private var lastCpuMs: Long = -1L
    private var lastWallMs: Long = -1L

    fun samplePercent(cpuCores: Int): Float {
        val nowCpu = Process.getElapsedCpuTime()
        val nowWall = SystemClock.elapsedRealtime()
        val prevCpu = lastCpuMs
        val prevWall = lastWallMs
        lastCpuMs = nowCpu
        lastWallMs = nowWall
        if (prevCpu < 0L || prevWall < 0L) return 0f
        val wallDelta = (nowWall - prevWall).coerceAtLeast(1L)
        val cpuDelta = (nowCpu - prevCpu).coerceAtLeast(0L)
        val cores = cpuCores.coerceAtLeast(1)
        return ((cpuDelta.toFloat() / (wallDelta.toFloat() * cores)) * 100f).coerceIn(0f, 100f)
    }

    fun reset() {
        lastCpuMs = -1L
        lastWallMs = -1L
    }
}

object PerformanceMonitorCollector {
    private const val PREFS_NAME = "aura.performance_monitor"
    private const val KEY_REFRESH_INTERVAL_MS = "refresh_interval_ms"
    private const val KEY_PRIVILEGED_ENABLED = "privileged_enabled"

    fun loadRefreshIntervalMs(context: Context): Long =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_REFRESH_INTERVAL_MS, 1000L)

    fun saveRefreshIntervalMs(context: Context, intervalMs: Long) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_REFRESH_INTERVAL_MS, intervalMs)
            .apply()
    }

    fun loadPrivilegedEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PRIVILEGED_ENABLED, true)

    fun savePrivilegedEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PRIVILEGED_ENABLED, enabled)
            .apply()
    }

    fun collectStandard(
        context: Context,
        fps: Float,
        frameTimeMs: Float,
        refreshRateHz: Float,
        jankFrames: Int,
        totalFrames: Int,
        cpuSampler: ProcessCpuSampler,
    ): PerformanceSnapshot {
        val appContext = context.applicationContext
        val runtime = Runtime.getRuntime()
        val jvmTotal = runtime.totalMemory()
        val jvmUsed = (jvmTotal - runtime.freeMemory()).coerceAtLeast(0L)
        val jvmMax = runtime.maxMemory().coerceAtLeast(1L)

        val nativeAllocated = Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L)
        val nativeHeap = Debug.getNativeHeapSize().coerceAtLeast(0L)

        val memInfo = ActivityManager.MemoryInfo()
        runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getMemoryInfo(memInfo)
        }

        val coilCache = runCatching { SingletonImageLoader.get(appContext).memoryCache }.getOrNull()
        val coilUsed = coilCache?.size?.coerceAtLeast(0L) ?: 0L
        val coilMax = coilCache?.maxSize?.coerceAtLeast(0L) ?: 0L

        val cores = runtime.availableProcessors().coerceAtLeast(1)
        val cpuPercent = cpuSampler.samplePercent(cores)
        val threads = Thread.activeCount().coerceAtLeast(1)

        val batteryIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPercent = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val batteryTempC = if (tempTenths != Int.MIN_VALUE && tempTenths > -500 && tempTenths < 1500) tempTenths / 10f else null

        val batteryCurrentMa = runCatching {
            val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val raw = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
            if (raw == Int.MIN_VALUE || raw == 0) null
            else if (abs(raw) > 10_000) raw / 1000 else raw
        }.getOrNull()

        val thermalStatus = runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)

        val (outType, outName) = resolveAudioOutputDevice(appContext)

        return PerformanceSnapshot(
            fps = fps,
            frameTimeMs = frameTimeMs,
            refreshRateHz = refreshRateHz,
            jankFrames = jankFrames,
            totalFrames = totalFrames,
            jvmUsedBytes = jvmUsed,
            jvmTotalBytes = jvmTotal,
            jvmMaxBytes = jvmMax,
            nativeAllocatedBytes = nativeAllocated,
            nativeHeapBytes = nativeHeap,
            sysAvailMemBytes = memInfo.availMem.coerceAtLeast(0L),
            sysTotalMemBytes = memInfo.totalMem.coerceAtLeast(0L),
            sysLowMemory = memInfo.lowMemory,
            coilMemBytes = coilUsed,
            coilMemMaxBytes = coilMax,
            processCpuPercent = cpuPercent,
            cpuCores = cores,
            threadCount = threads,
            batteryPercent = batteryPercent,
            batteryCharging = charging,
            batteryTempC = batteryTempC,
            batteryCurrentMa = batteryCurrentMa,
            thermalStatus = thermalStatus,
            activeOutputDeviceType = outType,
            activeOutputDeviceName = outName,
            timestampMs = System.currentTimeMillis(),
        )
    }

    suspend fun collectDiskCache(context: Context): DiskCacheSnapshot = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val artwork = directorySize(appContext.cacheDir.resolve("artwork")) +
            directorySize(appContext.noBackupFilesDir.resolve(LocalArtworkThumbnail.CACHE_DIRECTORY))
        val audio = runCatching { PlaybackAudioCache.size(appContext) }.getOrDefault(0L)
        val metadata = directorySize(appContext.cacheDir.resolve("cloud-metadata"))
        DiskCacheSnapshot(
            artworkCacheBytes = artwork,
            audioCacheBytes = audio,
            metadataCacheBytes = metadata,
        )
    }

    private fun directorySize(dir: File): Long {
        if (!dir.isDirectory) return 0L
        return runCatching {
            dir.walkTopDown().filter(File::isFile).sumOf(File::length)
        }.getOrDefault(0L)
    }

    private fun resolveAudioOutputDevice(context: Context): Pair<Int, String> = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return@runCatching AudioDeviceInfo.TYPE_UNKNOWN to ""
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val priority = listOf(
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
        val chosen = priority.firstNotNullOfOrNull { target ->
            outputs.firstOrNull { it.type == target }
        } ?: outputs.firstOrNull()
        if (chosen != null) {
            chosen.type to chosen.productName?.toString().orEmpty().trim()
        } else {
            AudioDeviceInfo.TYPE_UNKNOWN to ""
        }
    }.getOrDefault(AudioDeviceInfo.TYPE_UNKNOWN to "")

    suspend fun collectPrivileged(
        privilegeManager: RearScreenPrivilegeManager,
        packageName: String,
    ): PrivilegedPerformanceSnapshot? {
        if (!privilegeManager.state.value.isAuthorized) return null
        val safePkg = packageName.filter { it.isLetterOrDigit() || it == '.' || it == '_' }
        if (safePkg.isEmpty()) return null
        val command = buildString {
            append("echo '===LOAD==='; ")
            append("cat /proc/loadavg 2>/dev/null; ")
            append("echo '===FREQ==='; ")
            append("cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq 2>/dev/null; ")
            append("echo '===TEMP==='; ")
            append("for z in /sys/class/thermal/thermal_zone*; do ")
            append("t=$(cat \"\$z/type\" 2>/dev/null); ")
            append("case \"\$t\" in *cpu*|*CPU*|*soc*|*SoC*|*tsens*|*ap*) ")
            append("v=$(cat \"\$z/temp\" 2>/dev/null); ")
            append("[ -n \"\$v\" ] && echo \"\$t:\$v\" && break ;; ")
            append("esac; done; ")
            append("echo '===MEM==='; ")
            append("dumpsys meminfo --short '$safePkg' 2>/dev/null | grep -E 'TOTAL PSS|TOTAL RSS|TOTAL:' | head -n 4; ")
            append("echo '===GFX==='; ")
            append("dumpsys gfxinfo '$safePkg' 2>/dev/null | grep -E 'Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile' | head -n 8; ")
            append("echo '===AF==='; ")
            append("dumpsys media.audio_flinger 2>/dev/null | grep -E 'Sample rate|HAL frame count|Standby:|Output thread' | head -n 8")
        }
        val result = privilegeManager.executeCommand(command)
        if (result.output.isBlank()) return null
        return parsePrivilegedOutput(result.output)
    }

    suspend fun resetGfxInfo(
        privilegeManager: RearScreenPrivilegeManager,
        packageName: String,
    ): Boolean {
        if (!privilegeManager.state.value.isAuthorized) return false
        val safePkg = packageName.filter { it.isLetterOrDigit() || it == '.' || it == '_' }
        if (safePkg.isEmpty()) return false
        return privilegeManager.executeCommand("dumpsys gfxinfo '$safePkg' reset").isSuccess
    }

    internal fun parsePrivilegedOutput(raw: String): PrivilegedPerformanceSnapshot {
        val sections = mutableMapOf<String, MutableList<String>>()
        var current = ""
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("===") && trimmed.endsWith("===")) {
                current = trimmed.removeSurrounding("===")
            } else if (current.isNotEmpty() && trimmed.isNotEmpty()) {
                sections.getOrPut(current) { mutableListOf() }.add(trimmed)
            }
        }

        val loadAvg = sections["LOAD"]?.firstOrNull()?.split(Regex("\\s+"))
            ?.take(3)
            ?.takeIf { it.size == 3 }
            ?.joinToString(" / ")
            .orEmpty()

        val freqsMhz = sections["FREQ"]
            ?.mapNotNull { it.toLongOrNull()?.let { khz -> (khz / 1000L).toInt() } }
            ?.filter { it in 100..6000 }
            .orEmpty()
        val cpuFreqSummary = when {
            freqsMhz.isEmpty() -> ""
            freqsMhz.min() == freqsMhz.max() -> "${freqsMhz.max()} MHz"
            else -> "${freqsMhz.min()}–${freqsMhz.max()} MHz (${freqsMhz.distinct().sorted().takeLast(3).joinToString("/")})"
        }

        val socTempC = sections["TEMP"]?.firstOrNull()?.substringAfter(':', "")?.trim()?.toFloatOrNull()?.let { rawTemp ->
            when {
                rawTemp > 1000f -> rawTemp / 1000f
                rawTemp > 150f -> rawTemp / 10f
                rawTemp in 5f..130f -> rawTemp
                else -> null
            }
        }

        var pssKb: Long? = null
        var rssKb: Long? = null
        sections["MEM"]?.forEach { line ->
            Regex("TOTAL PSS:\\s*([0-9,]+)").find(line)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()?.let { pssKb = it }
            Regex("TOTAL RSS:\\s*([0-9,]+)").find(line)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()?.let { rssKb = it }
            if (pssKb == null && line.startsWith("TOTAL:")) {
                val nums = Regex("\\d+").findAll(line).mapNotNull { it.value.toLongOrNull() }.toList()
                if (nums.isNotEmpty()) pssKb = nums[0]
                if (nums.size >= 2 && rssKb == null) rssKb = nums[1]
            }
        }

        var gfxTotal: Int? = null
        var gfxJanky: Int? = null
        var gfxJankyPct = ""
        val percentiles = mutableListOf<String>()
        sections["GFX"]?.forEach { line ->
            Regex("Total frames rendered:\\s*(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull()?.let { gfxTotal = it }
            Regex("Janky frames:\\s*(\\d+)\\s*\\(([^)]+)\\)").find(line)?.let { match ->
                gfxJanky = match.groupValues[1].toIntOrNull()
                gfxJankyPct = match.groupValues[2].trim()
            }
            Regex("(50|90|95|99)th percentile:\\s*(\\S+)").find(line)?.let { match ->
                percentiles.add("P${match.groupValues[1]} ${match.groupValues[2]}")
            }
        }

        val afLines = sections["AF"].orEmpty()
        val afRate = afLines.firstNotNullOfOrNull { Regex("Sample rate:\\s*(\\d+\\s*Hz)").find(it)?.groupValues?.get(1) }
        val afHalFrames = afLines.firstNotNullOfOrNull { Regex("HAL frame count:\\s*(\\d+)").find(it)?.groupValues?.get(1) }
        val afStandby = afLines.firstNotNullOfOrNull { Regex("Standby:\\s*(\\S+)").find(it)?.groupValues?.get(1) }
        val audioFlingerSummary = buildList {
            if (!afRate.isNullOrBlank()) add(afRate)
            if (!afHalFrames.isNullOrBlank()) add("$afHalFrames frames")
            if (!afStandby.isNullOrBlank()) add(if (afStandby.equals("yes", ignoreCase = true)) "Standby" else "Active")
        }.joinToString(" · ")

        return PrivilegedPerformanceSnapshot(
            cpuFreqSummary = cpuFreqSummary,
            loadAverage = loadAvg,
            socTempC = socTempC,
            pssTotalKb = pssKb,
            rssTotalKb = rssKb,
            gfxTotalFrames = gfxTotal,
            gfxJankyFrames = gfxJanky,
            gfxJankyPercent = gfxJankyPct,
            gfxPercentileSummary = percentiles.joinToString(" · "),
            audioFlingerSummary = audioFlingerSummary,
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }

    fun buildDiagnosticReport(
        snapshot: PerformanceSnapshot,
        diskCache: DiskCacheSnapshot,
        privileged: PrivilegedPerformanceSnapshot?,
        privilegeState: RearPrivilegeState,
        audioPipelineSummary: String,
        uiSummary: String,
    ): String = buildString {
        appendLine("Aura Player Performance Snapshot")
        appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.BUILD_DATE}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Privilege: ${privilegeState.name}")
        appendLine("UI: $uiSummary")
        appendLine(
            String.format(
                Locale.US,
                "Render: %.1f FPS / %.0f Hz · %.1f ms · Jank %d/%d",
                snapshot.fps,
                snapshot.refreshRateHz,
                snapshot.frameTimeMs,
                snapshot.jankFrames,
                snapshot.totalFrames,
            ),
        )
        appendLine(
            "Memory: JVM ${formatBytes(snapshot.jvmUsedBytes)} / ${formatBytes(snapshot.jvmMaxBytes)} · " +
                "Native ${formatBytes(snapshot.nativeAllocatedBytes)} · " +
                "Coil ${formatBytes(snapshot.coilMemBytes)} / ${formatBytes(snapshot.coilMemMaxBytes)} · " +
                "System Avail ${formatBytes(snapshot.sysAvailMemBytes)} / ${formatBytes(snapshot.sysTotalMemBytes)}",
        )
        appendLine(
            "Disk Cache: Total ${formatBytes(diskCache.totalBytes)} " +
                "(Artwork ${formatBytes(diskCache.artworkCacheBytes)}, Audio ${formatBytes(diskCache.audioCacheBytes)}, Meta ${formatBytes(diskCache.metadataCacheBytes)})",
        )
        appendLine(
            String.format(
                Locale.US,
                "CPU & Power: App %.1f%% (%d cores, %d threads) · Battery %d%%%s%s",
                snapshot.processCpuPercent,
                snapshot.cpuCores,
                snapshot.threadCount,
                snapshot.batteryPercent,
                snapshot.batteryTempC?.let { String.format(Locale.US, " · %.1f°C", it) }.orEmpty(),
                snapshot.batteryCurrentMa?.let { " · ${it} mA" }.orEmpty(),
            ),
        )
        appendLine("Audio: $audioPipelineSummary")
        if (privileged != null) {
            if (privileged.cpuFreqSummary.isNotBlank()) appendLine("CPU Freq: ${privileged.cpuFreqSummary}")
            if (privileged.loadAverage.isNotBlank()) appendLine("Load Avg: ${privileged.loadAverage}")
            privileged.socTempC?.let { appendLine(String.format(Locale.US, "SoC Temp: %.1f°C", it)) }
            if (privileged.pssTotalKb != null || privileged.rssTotalKb != null) {
                appendLine(
                    "Process Mem: PSS ${privileged.pssTotalKb?.let { formatBytes(it * 1024L) } ?: "-"} · " +
                        "RSS ${privileged.rssTotalKb?.let { formatBytes(it * 1024L) } ?: "-"}",
                )
            }
            if (privileged.gfxTotalFrames != null) {
                appendLine(
                    "GfxInfo: ${privileged.gfxJankyFrames ?: 0}/${privileged.gfxTotalFrames} " +
                        "(${privileged.gfxJankyPercent.ifBlank { "-" }}) · ${privileged.gfxPercentileSummary}",
                )
            }
            if (privileged.audioFlingerSummary.isNotBlank()) {
                appendLine("AudioFlinger: ${privileged.audioFlingerSummary}")
            }
        }
    }.trimEnd()
}
