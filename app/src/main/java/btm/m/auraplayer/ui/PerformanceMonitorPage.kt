// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.media.AudioDeviceInfo
import android.os.PowerManager
import android.view.Choreographer
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.audio.AudioDecoderMode
import btm.m.auraplayer.audio.SoundStyle
import btm.m.auraplayer.data.DiskCacheSnapshot
import btm.m.auraplayer.data.PerformanceMonitorCollector
import btm.m.auraplayer.data.PerformanceSnapshot
import btm.m.auraplayer.data.PrivilegedPerformanceSnapshot
import btm.m.auraplayer.data.ProcessCpuSampler
import btm.m.auraplayer.rear.RearPrivilegeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

private const val HISTORY_CAPACITY = 30
private const val INTERVAL_FAST_MS = 500L
private const val INTERVAL_NORMAL_MS = 1000L
private const val INTERVAL_SLOW_MS = 2000L
private const val INTERVAL_PAUSED_MS = 0L

@Composable
fun PerformanceMonitorPage(
    model: AuraViewModel,
    padding: PaddingValues,
) {
    val context = LocalContext.current
    val app = model.app
    val scope = rememberCoroutineScope()
    val backdrop = LocalToolbarBackdrop.current
    val privilegeManager = app.rearPrivilege
    val privilege by privilegeManager.state.collectAsState()
    val privilegeChecking by privilegeManager.checking.collectAsState()
    val effectsState by app.effects.state.collectAsState()
    val settings = model.settings.value
    val uiStyle = LocalAppUiStyle.current
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    val runtimeShaderSupported = remember { isRuntimeShaderSupported() }

    var refreshIntervalMs by remember {
        mutableLongStateOf(PerformanceMonitorCollector.loadRefreshIntervalMs(context))
    }
    var privilegedEnabled by remember {
        mutableStateOf(PerformanceMonitorCollector.loadPrivilegedEnabled(context))
    }

    val cpuSampler = remember { ProcessCpuSampler() }
    val fpsHistory = remember { mutableStateListOf<Float>() }
    val memHistory = remember { mutableStateListOf<Float>() }

    var liveFps by remember { mutableFloatStateOf(0f) }
    var liveFrameTimeMs by remember { mutableFloatStateOf(0f) }
    var jankFrames by remember { mutableIntStateOf(0) }
    var totalFrames by remember { mutableIntStateOf(0) }

    val displayRefreshRateHz = remember(context) {
        runCatching { context.display?.refreshRate ?: 60f }.getOrDefault(60f).coerceIn(30f, 240f)
    }

    var snapshot by remember {
        mutableStateOf(
            PerformanceMonitorCollector.collectStandard(
                context = context,
                fps = 0f,
                frameTimeMs = 0f,
                refreshRateHz = displayRefreshRateHz,
                jankFrames = 0,
                totalFrames = 0,
                cpuSampler = cpuSampler,
            ),
        )
    }
    var diskCache by remember { mutableStateOf(DiskCacheSnapshot()) }
    var privilegedSnapshot by remember { mutableStateOf<PrivilegedPerformanceSnapshot?>(null) }
    var privilegedRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        privilegeManager.refresh(forceRootProbe = true)
    }

    // Live UI frame rate & frame-interval jank tracking via Choreographer.
    DisposableEffect(refreshIntervalMs, displayRefreshRateHz) {
        if (refreshIntervalMs == INTERVAL_PAUSED_MS) {
            return@DisposableEffect onDispose {}
        }
        val choreographer = Choreographer.getInstance()
        val frameBudgetNs = (1_000_000_000.0 / displayRefreshRateHz).toLong()
        val jankThresholdNs = (frameBudgetNs * 1.5).toLong()
        var lastFrameNs = 0L
        var windowStartNs = 0L
        var windowFrames = 0
        var windowDurationNs = 0L
        var disposed = false

        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (disposed) return
                if (lastFrameNs != 0L) {
                    val deltaNs = (frameTimeNanos - lastFrameNs).coerceAtLeast(0L)
                    if (deltaNs in 1L..500_000_000L) {
                        windowFrames++
                        windowDurationNs += deltaNs
                        totalFrames++
                        if (deltaNs > jankThresholdNs) {
                            jankFrames++
                        }
                    }
                } else {
                    windowStartNs = frameTimeNanos
                }
                lastFrameNs = frameTimeNanos
                val elapsedWindowNs = frameTimeNanos - windowStartNs
                if (elapsedWindowNs >= 450_000_000L && windowFrames > 0) {
                    val fps = (windowFrames * 1_000_000_000.0 / elapsedWindowNs).toFloat()
                        .coerceIn(0f, displayRefreshRateHz + 2f)
                    val avgMs = (windowDurationNs.toFloat() / windowFrames) / 1_000_000f
                    liveFps = fps
                    liveFrameTimeMs = avgMs
                    windowStartNs = frameTimeNanos
                    windowFrames = 0
                    windowDurationNs = 0L
                }
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(callback)
        onDispose {
            disposed = true
            choreographer.removeFrameCallback(callback)
        }
    }

    // Periodic standard telemetry sampling.
    LaunchedEffect(refreshIntervalMs) {
        if (refreshIntervalMs == INTERVAL_PAUSED_MS) return@LaunchedEffect
        cpuSampler.reset()
        while (true) {
            val next = withContext(Dispatchers.Default) {
                PerformanceMonitorCollector.collectStandard(
                    context = context,
                    fps = liveFps,
                    frameTimeMs = liveFrameTimeMs,
                    refreshRateHz = displayRefreshRateHz,
                    jankFrames = jankFrames,
                    totalFrames = totalFrames,
                    cpuSampler = cpuSampler,
                )
            }
            snapshot = next
            if (next.fps > 0f) {
                fpsHistory.add(next.fps)
                while (fpsHistory.size > HISTORY_CAPACITY) fpsHistory.removeAt(0)
            }
            val memPercent = ((next.jvmUsedBytes.toFloat() / next.jvmMaxBytes.coerceAtLeast(1L)) * 100f)
                .coerceIn(0f, 100f)
            memHistory.add(memPercent)
            while (memHistory.size > HISTORY_CAPACITY) memHistory.removeAt(0)
            delay(refreshIntervalMs)
        }
    }

    // Disk cache scan (infrequent to avoid unnecessary I/O).
    LaunchedEffect(Unit) {
        diskCache = PerformanceMonitorCollector.collectDiskCache(context)
    }

    // Privileged system telemetry polling (Root / Shizuku).
    LaunchedEffect(privilege, privilegedEnabled, refreshIntervalMs) {
        if (!privilege.isAuthorized || !privilegedEnabled || refreshIntervalMs == INTERVAL_PAUSED_MS) {
            if (!privilege.isAuthorized || !privilegedEnabled) {
                privilegedSnapshot = null
            }
            return@LaunchedEffect
        }
        val pollMs = refreshIntervalMs.coerceAtLeast(2000L)
        while (true) {
            privilegedRefreshing = true
            val result = PerformanceMonitorCollector.collectPrivileged(
                privilegeManager = privilegeManager,
                packageName = context.packageName,
            )
            if (result != null) {
                privilegedSnapshot = result
            }
            privilegedRefreshing = false
            delay(pollMs)
        }
    }

    val isAuthorized = privilege.isAuthorized
    val privilegeSummary = when {
        privilegeChecking -> tr("perf_perm_checking", "正在检测权限状态…")
        privilege == RearPrivilegeState.ROOT -> tr("rear_screen_perm_root", "已授予超级用户权限")
        privilege == RearPrivilegeState.SHIZUKU -> tr("rear_screen_perm_shizuku", "已连接到 Shizuku")
        else -> tr("perf_perm_unauthorized_summary", "未授权，点击获取 Root 或 Shizuku 权限以解锁系统级监控")
    }

    val activeAudioDetails = remember(model.current, model.localAudioDetails, model.streamInfo, model.audioFormat) {
        val currentSong = model.current
        when {
            currentSong == null -> null
            !currentSong.cloud -> model.localAudioDetails
            model.streamInfo != null -> {
                val info = model.streamInfo!!
                btm.m.auraplayer.playback.AudioDetails(
                    codec = info.codec,
                    sampleRate = info.sampleRate,
                    bits = info.bits,
                    bitrate = info.bitrate,
                )
            }
            model.audioFormat != null -> btm.m.auraplayer.playback.AudioDetails().withFormat(model.audioFormat)
            else -> null
        }
    }

    val playbackBadgeText = remember(model.current, model.playing, activeAudioDetails) {
        when {
            model.current == null -> tr("perf_audio_idle", "待机")
            !model.playing -> tr("perf_audio_paused", "已暂停")
            else -> {
                val parts = buildList {
                    activeAudioDetails?.codec?.takeIf { it.isNotBlank() }?.let { add(it) }
                    activeAudioDetails?.sampleRate?.takeIf { it > 0 }?.let {
                        add(String.format(Locale.US, "%.1fkHz", it / 1000f))
                    }
                }
                if (parts.isEmpty()) tr("perf_audio_playing", "播放中") else parts.joinToString(" ")
            }
        }
    }

    val decoderModeLabel = when (effectsState.decoderMode) {
        AudioDecoderMode.FFMPEG_FIRST -> tr("decoder_ffmpeg_first", "优先 FFmpeg")
        AudioDecoderMode.SYSTEM_FIRST -> tr("decoder_system_first", "优先系统解码")
        AudioDecoderMode.SYSTEM_ONLY -> tr("decoder_system_only", "仅系统解码")
    }

    val dspStatusLabel = remember(effectsState) {
        val presetName = effectsState.current.name.ifBlank { effectsState.selected }
        val mode = if (effectsState.config.bypass && effectsState.style == SoundStyle.ORIGINAL) {
            tr("perf_dsp_bypass", "直通")
        } else {
            tr("perf_dsp_active", "运行中")
        }
        val antiClip = if (effectsState.antiClipping) {
            " · ${tr("perf_anti_clipping_on", "防削波开")}"
        } else ""
        "$mode · $presetName$antiClip"
    }

    val outputDeviceLabel = remember(snapshot.activeOutputDeviceType, snapshot.activeOutputDeviceName, effectsState.usbExclusive, effectsState.usbBufferMs) {
        if (effectsState.usbExclusive) {
            "${tr("perf_usb_exclusive_on", "USB 独占输出")} (${effectsState.usbBufferMs} ms)"
        } else {
            val typeLabel = when (snapshot.activeOutputDeviceType) {
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> tr("perf_out_usb", "USB 音频设备")
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET -> tr("perf_out_bluetooth", "蓝牙音频")
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> tr("perf_out_wired", "有线耳机")
                AudioDeviceInfo.TYPE_HDMI -> "HDMI"
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> tr("perf_out_speaker", "扬声器")
                else -> tr("perf_out_system", "系统默认输出")
            }
            if (snapshot.activeOutputDeviceName.isNotBlank()) "$typeLabel · ${snapshot.activeOutputDeviceName}" else typeLabel
        }
    }

    val thermalLabel = when (snapshot.thermalStatus) {
        PowerManager.THERMAL_STATUS_NONE -> tr("perf_thermal_normal", "正常")
        PowerManager.THERMAL_STATUS_LIGHT -> tr("perf_thermal_light", "轻度温热")
        PowerManager.THERMAL_STATUS_MODERATE -> tr("perf_thermal_moderate", "中度发热")
        PowerManager.THERMAL_STATUS_SEVERE -> tr("perf_thermal_severe", "严重发热")
        PowerManager.THERMAL_STATUS_CRITICAL,
        PowerManager.THERMAL_STATUS_EMERGENCY,
        PowerManager.THERMAL_STATUS_SHUTDOWN,
        -> tr("perf_thermal_critical", "过热限频")
        else -> tr("perf_thermal_normal", "正常")
    }

    val uiStyleLabel = when (uiStyle) {
        AppUiStyle.HYPER -> tr("style_hyper", "Hyper")
        AppUiStyle.MATERIAL -> tr("style_material", "Material")
        AppUiStyle.ONE -> tr("style_one", "One")
    }
    val glassMaterialLabel = settings.appGlassMaterial.label()
    val uiSummaryText = buildString {
        append("$uiStyleLabel · $glassMaterialLabel · ")
        append(
            if (advancedMaterial) tr("perf_material_advanced_on", "高级材质开")
            else tr("perf_material_advanced_off", "纯色回退"),
        )
        if (runtimeShaderSupported) {
            append(" · AGSL")
        }
    }

    val intervalValues = listOf(INTERVAL_FAST_MS, INTERVAL_NORMAL_MS, INTERVAL_SLOW_MS, INTERVAL_PAUSED_MS)
    val intervalLabels = listOf(
        tr("perf_interval_500ms", "0.5 秒（高频）"),
        tr("perf_interval_1000ms", "1 秒（标准）"),
        tr("perf_interval_2000ms", "2 秒（省电）"),
        tr("perf_interval_paused", "已暂停"),
    )

    LazyColumn(
        pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Card 1: Real-time Overview Dashboard
        item {
            PerformanceOverviewCard(
                snapshot = snapshot,
                privileged = privilegedSnapshot,
                playbackBadgeText = playbackBadgeText,
                fpsHistory = fpsHistory,
                memHistory = memHistory,
                paused = refreshIntervalMs == INTERVAL_PAUSED_MS,
            )
        }

        // Card 2: Privilege & Extended System Telemetry
        item {
            Group(tr("perf_privilege_group", "权限与系统级监控")) {
                Preference(
                    title = tr("rear_screen_permission_status", "权限连接状态"),
                    summary = privilegeSummary,
                ) {
                    scope.launch {
                        val outcome = privilegeManager.requestOrRefresh()
                        if (!outcome.state.isAuthorized && !outcome.requestedShizukuDialog) {
                            Toast.makeText(
                                context,
                                tr("rear_screen_perm_guide", "请授予 Root 权限，或先启动并连接 Shizuku 后点击重试"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                SwitchPreference(
                    title = tr("perf_privileged_toggle", "启用系统级深度监控"),
                    summary = tr(
                        "perf_privileged_toggle_summary",
                        "通过 Root 或 Shizuku 读取 CPU 频率、SoC 温度、PSS 内存、GFX 掉帧分布与 AudioFlinger 硬件延迟",
                    ),
                    checked = privilegedEnabled && isAuthorized,
                    enabled = isAuthorized,
                    onCheckedChange = { checked ->
                        privilegedEnabled = checked
                        PerformanceMonitorCollector.savePrivilegedEnabled(context, checked)
                    },
                )
                BlurAnimatedVisibility(
                    visible = isAuthorized && privilegedEnabled,
                    label = "perf-reset-gfx",
                ) {
                    Preference(
                        title = tr("perf_reset_gfxinfo", "重置系统帧率统计"),
                        summary = if (privilegedRefreshing) {
                            tr("perf_privileged_sampling", "正在采集系统指标…")
                        } else {
                            tr("perf_reset_gfxinfo_summary", "清空系统 gfxinfo 累计帧计数以便重新测量当前页面流畅度")
                        },
                        enabled = isAuthorized,
                    ) {
                        scope.launch {
                            val ok = PerformanceMonitorCollector.resetGfxInfo(privilegeManager, context.packageName)
                            jankFrames = 0
                            totalFrames = 0
                            Toast.makeText(
                                context,
                                if (ok) tr("perf_reset_gfxinfo_done", "已重置帧率统计")
                                else tr("perf_reset_gfxinfo_failed", "重置失败，请检查权限连接"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
        }

        // Card 3: Rendering & UI Performance
        item {
            Group(tr("perf_render_group", "渲染与界面性能")) {
                val fpsValueText = if (snapshot.fps > 0f) {
                    String.format(
                        Locale.US,
                        "%.1f FPS / %.0f Hz · %.1f ms",
                        snapshot.fps,
                        snapshot.refreshRateHz,
                        snapshot.frameTimeMs,
                    )
                } else {
                    tr("perf_collecting", "采集中…")
                }
                PerformanceInfoRow(
                    title = tr("perf_render_fps", "实时帧率与帧耗时"),
                    summary = fpsValueText,
                )
                val appJankRate = if (snapshot.totalFrames > 0) {
                    (snapshot.jankFrames * 100f) / snapshot.totalFrames
                } else 0f
                PerformanceInfoRow(
                    title = tr("perf_render_jank", "页面卡顿帧统计"),
                    summary = String.format(
                        Locale.US,
                        "%d / %d (%.1f%%)",
                        snapshot.jankFrames,
                        snapshot.totalFrames,
                        appJankRate,
                    ),
                )
                BlurAnimatedVisibility(
                    visible = privilegedSnapshot?.gfxTotalFrames != null,
                    label = "perf-gfxinfo-row",
                ) {
                    val gfx = privilegedSnapshot
                    Column {
                        PerformanceInfoRow(
                            title = tr("perf_gfx_jank_system", "系统 GFX 掉帧统计"),
                            summary = buildString {
                                append("${gfx?.gfxJankyFrames ?: 0} / ${gfx?.gfxTotalFrames ?: 0}")
                                if (!gfx?.gfxJankyPercent.isNullOrBlank()) {
                                    append(" (${gfx?.gfxJankyPercent})")
                                }
                            },
                        )
                        if (!gfx?.gfxPercentileSummary.isNullOrBlank()) {
                            PerformanceInfoRow(
                                title = tr("perf_gfx_percentiles", "帧耗时百分位"),
                                summary = gfx?.gfxPercentileSummary.orEmpty(),
                            )
                        }
                    }
                }
                PerformanceInfoRow(
                    title = tr("perf_render_pipeline", "界面风格与材质管线"),
                    summary = uiSummaryText,
                )
            }
        }

        // Card 4: Memory & Cache
        item {
            Group(tr("perf_memory_group", "内存与缓存")) {
                val jvmPct = ((snapshot.jvmUsedBytes.toFloat() / snapshot.jvmMaxBytes.coerceAtLeast(1L)) * 100f)
                    .roundToInt().coerceIn(0, 100)
                PerformanceInfoRow(
                    title = tr("perf_mem_jvm", "JVM 堆内存"),
                    summary = "${PerformanceMonitorCollector.formatBytes(snapshot.jvmUsedBytes)} / " +
                        "${PerformanceMonitorCollector.formatBytes(snapshot.jvmMaxBytes)} ($jvmPct%)",
                )
                PerformanceInfoRow(
                    title = tr("perf_mem_native", "Native 堆内存"),
                    summary = "${PerformanceMonitorCollector.formatBytes(snapshot.nativeAllocatedBytes)} / " +
                        PerformanceMonitorCollector.formatBytes(snapshot.nativeHeapBytes),
                )
                BlurAnimatedVisibility(
                    visible = privilegedSnapshot?.pssTotalKb != null,
                    label = "perf-pss-row",
                ) {
                    val pssText = privilegedSnapshot?.pssTotalKb?.let {
                        PerformanceMonitorCollector.formatBytes(it * 1024L)
                    } ?: "-"
                    val rssText = privilegedSnapshot?.rssTotalKb?.let {
                        PerformanceMonitorCollector.formatBytes(it * 1024L)
                    } ?: "-"
                    PerformanceInfoRow(
                        title = tr("perf_mem_pss_rss", "进程实际内存 (PSS / RSS)"),
                        summary = "PSS $pssText · RSS $rssText",
                    )
                }
                PerformanceInfoRow(
                    title = tr("perf_mem_system", "系统可用内存"),
                    summary = buildString {
                        append(
                            "${PerformanceMonitorCollector.formatBytes(snapshot.sysAvailMemBytes)} / " +
                                PerformanceMonitorCollector.formatBytes(snapshot.sysTotalMemBytes),
                        )
                        if (snapshot.sysLowMemory) {
                            append(" · ${tr("perf_mem_low", "低内存警告")}")
                        }
                    },
                )
                PerformanceInfoRow(
                    title = tr("perf_mem_coil", "图片内存缓存 (Coil)"),
                    summary = "${PerformanceMonitorCollector.formatBytes(snapshot.coilMemBytes)} / " +
                        PerformanceMonitorCollector.formatBytes(snapshot.coilMemMaxBytes),
                )
                PerformanceInfoRow(
                    title = tr("perf_disk_cache", "磁盘缓存占用"),
                    summary = "${PerformanceMonitorCollector.formatBytes(diskCache.totalBytes)} " +
                        "(${tr("perf_cache_artwork", "封面")} ${PerformanceMonitorCollector.formatBytes(diskCache.artworkCacheBytes)} · " +
                        "${tr("perf_cache_audio", "音频")} ${PerformanceMonitorCollector.formatBytes(diskCache.audioCacheBytes)})",
                )
                Preference(
                    title = tr("perf_trigger_gc", "触发内存回收 (GC)"),
                    summary = tr("perf_trigger_gc_summary", "请求 JVM 执行垃圾回收并刷新内存与缓存统计"),
                ) {
                    scope.launch {
                        withContext(Dispatchers.Default) {
                            Runtime.getRuntime().gc()
                        }
                        diskCache = PerformanceMonitorCollector.collectDiskCache(context)
                        snapshot = withContext(Dispatchers.Default) {
                            PerformanceMonitorCollector.collectStandard(
                                context = context,
                                fps = liveFps,
                                frameTimeMs = liveFrameTimeMs,
                                refreshRateHz = displayRefreshRateHz,
                                jankFrames = jankFrames,
                                totalFrames = totalFrames,
                                cpuSampler = cpuSampler,
                            )
                        }
                        Toast.makeText(
                            context,
                            tr("perf_trigger_gc_done", "已请求内存回收并刷新数据"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }

        // Card 5: CPU, Power & Thermal
        item {
            Group(tr("perf_cpu_power_group", "处理器、功耗与温控")) {
                PerformanceInfoRow(
                    title = tr("perf_cpu_process", "应用进程 CPU 与线程"),
                    summary = String.format(
                        Locale.US,
                        "%.1f%% · %d %s · %d %s",
                        snapshot.processCpuPercent,
                        snapshot.cpuCores,
                        tr("perf_cores_unit", "核心"),
                        snapshot.threadCount,
                        tr("perf_threads_unit", "活跃线程"),
                    ),
                )
                BlurAnimatedVisibility(
                    visible = !privilegedSnapshot?.cpuFreqSummary.isNullOrBlank() ||
                        !privilegedSnapshot?.loadAverage.isNullOrBlank(),
                    label = "perf-cpu-freq-row",
                ) {
                    Column {
                        if (!privilegedSnapshot?.cpuFreqSummary.isNullOrBlank()) {
                            PerformanceInfoRow(
                                title = tr("perf_cpu_freq", "CPU 实时频率"),
                                summary = privilegedSnapshot?.cpuFreqSummary.orEmpty(),
                            )
                        }
                        if (!privilegedSnapshot?.loadAverage.isNullOrBlank()) {
                            PerformanceInfoRow(
                                title = tr("perf_sys_load", "系统平均负载 (1/5/15m)"),
                                summary = privilegedSnapshot?.loadAverage.orEmpty(),
                            )
                        }
                    }
                }
                val batterySummary = buildList {
                    if (snapshot.batteryPercent >= 0) {
                        val chargeText = if (snapshot.batteryCharging) {
                            tr("perf_battery_charging", "充电中")
                        } else {
                            tr("perf_battery_discharging", "放电中")
                        }
                        add("${snapshot.batteryPercent}% ($chargeText)")
                    }
                    snapshot.batteryTempC?.let { add(String.format(Locale.US, "%.1f°C", it)) }
                    snapshot.batteryCurrentMa?.let { add("${it} mA") }
                }.joinToString(" · ").ifBlank { tr("not_detected", "未检测到") }
                PerformanceInfoRow(
                    title = tr("perf_battery_power", "电池与实时电流"),
                    summary = batterySummary,
                )
                val thermalSummary = buildString {
                    append(thermalLabel)
                    privilegedSnapshot?.socTempC?.let {
                        append(String.format(Locale.US, " · SoC %.1f°C", it))
                    }
                }
                PerformanceInfoRow(
                    title = tr("perf_thermal_state", "温控状态"),
                    summary = thermalSummary,
                )
            }
        }

        // Card 6: Audio & Playback Pipeline
        item {
            Group(tr("perf_audio_group", "音频与播放管线")) {
                val trackSummary = buildString {
                    val song = model.current
                    if (song == null) {
                        append(tr("perf_audio_no_track", "当前无正在播放的曲目"))
                    } else {
                        append(if (model.playing) tr("perf_audio_playing", "播放中") else tr("perf_audio_paused", "已暂停"))
                        val spec = buildList {
                            activeAudioDetails?.codec?.takeIf { it.isNotBlank() }?.let { add(it) }
                            activeAudioDetails?.sampleRate?.takeIf { it > 0 }?.let {
                                add(String.format(Locale.US, "%.1f kHz", it / 1000f))
                            }
                            activeAudioDetails?.bits?.takeIf { it > 0 }?.let { add("${it}-bit") }
                            activeAudioDetails?.bitrate?.takeIf { it > 0 }?.let { add("${it / 1000} kbps") }
                        }
                        if (spec.isNotEmpty()) {
                            append(" · ")
                            append(spec.joinToString(" / "))
                        }
                    }
                }
                PerformanceInfoRow(
                    title = tr("perf_audio_stream", "音频流状态"),
                    summary = trackSummary,
                )
                PerformanceInfoRow(
                    title = tr("perf_audio_decoder", "解码器策略"),
                    summary = decoderModeLabel,
                )
                PerformanceInfoRow(
                    title = tr("perf_audio_dsp", "DSP 音效引擎"),
                    summary = dspStatusLabel,
                )
                PerformanceInfoRow(
                    title = tr("perf_audio_output", "输出设备与模式"),
                    summary = outputDeviceLabel,
                )
                BlurAnimatedVisibility(
                    visible = !privilegedSnapshot?.audioFlingerSummary.isNullOrBlank(),
                    label = "perf-audioflinger-row",
                ) {
                    PerformanceInfoRow(
                        title = tr("perf_audio_flinger", "AudioFlinger 硬件输出"),
                        summary = privilegedSnapshot?.audioFlingerSummary.orEmpty(),
                    )
                }
            }
        }

        // Card 7: Sampling & Diagnostics
        item {
            Group(tr("perf_diagnostics_group", "采样与诊断")) {
                GlassDropdownPreference(
                    title = tr("perf_refresh_interval", "监控刷新频率"),
                    items = intervalLabels,
                    selectedIndex = intervalValues.indexOf(refreshIntervalMs).coerceAtLeast(1),
                    backdrop = backdrop,
                ) { index ->
                    val next = intervalValues[index]
                    refreshIntervalMs = next
                    PerformanceMonitorCollector.saveRefreshIntervalMs(context, next)
                }
                Preference(
                    title = tr("perf_copy_snapshot", "复制性能诊断快照"),
                    summary = tr("perf_copy_snapshot_summary", "将当前性能指标与音频管线状态复制为文本，便于反馈问题"),
                ) {
                    val report = PerformanceMonitorCollector.buildDiagnosticReport(
                        snapshot = snapshot,
                        diskCache = diskCache,
                        privileged = privilegedSnapshot,
                        privilegeState = privilege,
                        audioPipelineSummary = "$playbackBadgeText | $decoderModeLabel | $dspStatusLabel | $outputDeviceLabel",
                        uiSummary = uiSummaryText,
                    )
                    copyToClipboard(context, "Aura Performance Snapshot", report)
                    Toast.makeText(
                        context,
                        tr("perf_copy_snapshot_done", "性能诊断快照已复制到剪贴板"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }
}

@Composable
private fun PerformanceOverviewCard(
    snapshot: PerformanceSnapshot,
    privileged: PrivilegedPerformanceSnapshot?,
    playbackBadgeText: String,
    fpsHistory: List<Float>,
    memHistory: List<Float>,
    paused: Boolean,
) {
    val primary = MiuixTheme.colorScheme.primary
    val secondaryText = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val surfaceVariant = MiuixTheme.colorScheme.surfaceVariant

    val memDisplay = privileged?.pssTotalKb?.let {
        PerformanceMonitorCollector.formatBytes(it * 1024L)
    } ?: PerformanceMonitorCollector.formatBytes(snapshot.jvmUsedBytes)
    val memSub = if (privileged?.pssTotalKb != null) {
        "PSS"
    } else {
        "JVM ${((snapshot.jvmUsedBytes.toFloat() / snapshot.jvmMaxBytes.coerceAtLeast(1L)) * 100f).roundToInt()}%"
    }

    val fpsDisplay = if (snapshot.fps > 0f) String.format(Locale.US, "%.0f", snapshot.fps) else "--"
    val fpsSub = if (snapshot.frameTimeMs > 0f) {
        String.format(Locale.US, "%.1f ms / %.0f Hz", snapshot.frameTimeMs, snapshot.refreshRateHz)
    } else {
        String.format(Locale.US, "%.0f Hz", snapshot.refreshRateHz)
    }

    val cpuDisplay = String.format(Locale.US, "%.1f%%", snapshot.processCpuPercent)
    val cpuSub = "${snapshot.threadCount} ${tr("perf_threads_unit", "活跃线程")}"

    SeamlessCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (paused) secondaryText.copy(alpha = 0.45f) else primary),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (paused) tr("perf_status_paused", "实时监控已暂停")
                    else tr("perf_status_live", "实时性能概览"),
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = playbackBadgeText,
                style = MiuixTheme.textStyles.footnote1,
                color = primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricTile(
                modifier = Modifier.weight(1f),
                label = tr("perf_metric_fps", "帧率"),
                value = "$fpsDisplay FPS",
                sub = fpsSub,
                accent = primary,
                containerColor = surfaceVariant.copy(alpha = 0.45f),
            )
            MetricTile(
                modifier = Modifier.weight(1f),
                label = tr("perf_metric_memory", "内存"),
                value = memDisplay,
                sub = memSub,
                accent = primary,
                containerColor = surfaceVariant.copy(alpha = 0.45f),
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricTile(
                modifier = Modifier.weight(1f),
                label = tr("perf_metric_cpu", "进程 CPU"),
                value = cpuDisplay,
                sub = cpuSub,
                accent = primary,
                containerColor = surfaceVariant.copy(alpha = 0.45f),
            )
            val tempValue = privileged?.socTempC?.let { String.format(Locale.US, "%.1f°C", it) }
                ?: snapshot.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) }
                ?: "--"
            val tempSub = if (privileged?.socTempC != null) {
                tr("perf_metric_temp_soc", "SoC 温度")
            } else {
                tr("perf_metric_temp_battery", "电池温度")
            }
            MetricTile(
                modifier = Modifier.weight(1f),
                label = tr("perf_metric_temp", "温度"),
                value = tempValue,
                sub = tempSub,
                accent = primary,
                containerColor = surfaceVariant.copy(alpha = 0.45f),
            )
        }

        Spacer(Modifier.height(14.dp))

        // Live FPS & JVM Memory sparkline
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = tr("perf_trend_fps", "帧率趋势"),
                style = MiuixTheme.textStyles.footnote1,
                color = secondaryText,
            )
            Text(
                text = tr("perf_trend_mem", "堆内存占比趋势"),
                style = MiuixTheme.textStyles.footnote1,
                color = secondaryText.copy(alpha = 0.75f),
            )
        }
        Spacer(Modifier.height(6.dp))
        PerformanceSparkline(
            fpsSamples = fpsHistory,
            fpsMax = snapshot.refreshRateHz.coerceAtLeast(60f),
            memSamples = memHistory,
            primaryColor = primary,
            secondaryColor = secondaryText,
            trackColor = surfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
        )
    }
}

@Composable
private fun MetricTile(
    modifier: Modifier,
    label: String,
    value: String,
    sub: String,
    accent: Color,
    containerColor: Color,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MiuixTheme.textStyles.title4,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = sub,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PerformanceSparkline(
    fpsSamples: List<Float>,
    fpsMax: Float,
    memSamples: List<Float>,
    primaryColor: Color,
    secondaryColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(trackColor),
    ) {
        val w = size.width
        val h = size.height
        val padY = 6.dp.toPx()
        val usableH = (h - padY * 2f).coerceAtLeast(1f)

        // Subtle horizontal mid-line
        drawLine(
            color = secondaryColor.copy(alpha = 0.14f),
            start = Offset(0f, h * 0.5f),
            end = Offset(w, h * 0.5f),
            strokeWidth = 1.dp.toPx(),
        )

        fun drawSeries(values: List<Float>, maxVal: Float, strokeColor: Color, fill: Boolean) {
            if (values.size < 2) return
            val stepX = w / (HISTORY_CAPACITY - 1).coerceAtLeast(1)
            val startIndex = HISTORY_CAPACITY - values.size
            val linePath = Path()
            val fillPath = Path()
            values.forEachIndexed { idx, v ->
                val x = (startIndex + idx) * stepX
                val ratio = (v / maxVal).coerceIn(0f, 1f)
                val y = h - padY - ratio * usableH
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    if (fill) {
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    }
                } else {
                    linePath.lineTo(x, y)
                    if (fill) fillPath.lineTo(x, y)
                }
                if (fill && idx == values.lastIndex) {
                    fillPath.lineTo(x, h)
                    fillPath.close()
                }
            }
            if (fill) {
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(strokeColor.copy(alpha = 0.24f), Color.Transparent),
                        startY = 0f,
                        endY = h,
                    ),
                )
            }
            drawPath(
                path = linePath,
                color = strokeColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        drawSeries(memSamples, 100f, secondaryColor.copy(alpha = 0.55f), fill = false)
        drawSeries(fpsSamples, fpsMax, primaryColor, fill = true)
    }
}

@Composable
private fun PerformanceInfoRow(
    title: String,
    summary: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
        )
        Text(
            text = summary,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
