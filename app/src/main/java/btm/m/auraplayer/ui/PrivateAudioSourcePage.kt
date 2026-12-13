// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.AudioSourceRoutingMode
import btm.m.auraplayer.data.LxPlatforms
import btm.m.auraplayer.data.LxQualities
import btm.m.auraplayer.data.LxSource
import btm.m.auraplayer.data.LxSpeedTestState
import btm.m.auraplayer.data.MAX_LX_SCRIPT_BYTES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text as MochiText

internal fun audioSourceRoutingModeLabel(mode: AudioSourceRoutingMode): String = when (mode) {
    AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE ->
        tr("routing_official_first", "官方优先，失败回退私有音源")
    AudioSourceRoutingMode.OFFICIAL_ONLY ->
        tr("routing_official_only", "仅官方音源")
    AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL ->
        tr("routing_private_first", "私有音源优先，失败回退官方")
    AudioSourceRoutingMode.PRIVATE_ONLY ->
        tr("routing_private_only", "仅私有音源")
}

/**
 * 参考图 1：音源调度策略毛玻璃下拉选择器 + 私有音源管理 (.js) 入口行。
 */
@Composable
internal fun AudioSourceRoutingGroup(
    model: AuraViewModel,
    open: (String) -> Unit,
    /** 覆盖「私有音源管理」的跳转：云端设置里改为切到对应 tab，而不是另开一页。 */
    onManageSources: (() -> Unit)? = null,
) {
    val settings = model.settings.value
    val sources by model.app.lxSources.state.collectAsState()
    val modes = AudioSourceRoutingMode.entries
    val modeLabels = modes.map { audioSourceRoutingModeLabel(it) }
    val primarySource = remember(sources) { sources.firstOrNull { it.enabled } }
    val privateSummary = when {
        primarySource != null -> primarySource.name
        sources.isNotEmpty() -> tr("private_source_disabled", "未启用")
        else -> tr("private_source_unconfigured", "未配置")
    }
    val accentColor = if (settings.dynamicColorEnabled) MiuixTheme.colorScheme.primary else CoralAccent

    Group(tr("audio_source_routing_group", "音源与调度策略")) {
        SettingsHighlightItem("audio_source_routing_mode") {
            GlassDropdownPreference(
                title = tr("audio_source_routing_strategy", "音源调度策略"),
                items = modeLabels,
                selectedIndex = modes.indexOf(settings.audioSourceRoutingMode).coerceAtLeast(0),
                backdrop = LocalToolbarBackdrop.current,
            ) { index ->
                model.setAudioSourceRoutingMode(modes[index])
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp),
            thickness = 0.5.dp,
            color = MiuixTheme.colorScheme.outline.copy(alpha = 0.16f),
        )
        SettingsHighlightItem("private_audio_sources") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onManageSources?.invoke() ?: open("private_sources") }
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = CodeTagIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = accentColor,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = tr("private_audio_source_entry", "私有音源管理 (.js)"),
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = privateSummary,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 4.dp),
                )
                Icon(
                    imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }
    }
}

/**
 * 参考图 2：私有音源管理独立页面。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PrivateAudioSourcePage(
    model: AuraViewModel,
    padding: PaddingValues,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = model.settings.value
    val sources by model.app.lxSources.state.collectAsState()
    val speedStates by model.app.lxSources.speedStates.collectAsState()
    val accentColor = if (settings.dynamicColorEnabled) MiuixTheme.colorScheme.primary else CoralAccent

    var urlSheetOpen by remember { mutableStateOf(false) }
    var urlInput by rememberSaveable { mutableStateOf("") }
    var urlImporting by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }

    var pasteSheetOpen by remember { mutableStateOf(false) }
    var pasteNameInput by rememberSaveable { mutableStateOf("") }
    var pasteCodeInput by rememberSaveable { mutableStateOf("") }
    var pasteImporting by remember { mutableStateOf(false) }
    var pasteError by remember { mutableStateOf<String?>(null) }

    var activeMenuSource by remember { mutableStateOf<LxSource?>(null) }
    var logDialogVisible by remember { mutableStateOf(false) }
    var qualitiesDialogSource by remember { mutableStateOf<LxSource?>(null) }
    var replaceUrlTarget by remember { mutableStateOf<LxSource?>(null) }
    var replaceUrlInput by rememberSaveable { mutableStateOf("") }
    var replaceBusy by remember { mutableStateOf(false) }
    var pendingDeleteSource by remember { mutableStateOf<LxSource?>(null) }

    val localFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = queryDocumentDisplayName(context, uri)
                        ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(MAX_LX_SCRIPT_BYTES + 1)
                        var total = 0
                        while (total < buffer.size) {
                            val read = input.read(buffer, total, buffer.size - total)
                            if (read <= 0) break
                            total += read
                        }
                        if (total > MAX_LX_SCRIPT_BYTES) {
                            error(tr("lx_file_too_large", "音源脚本超过 5 MB 上限"))
                        }
                        buffer.copyOf(total)
                    } ?: error(tr("lx_file_read_failed", "无法读取所选脚本文件"))
                    displayName.removeSuffix(".js").ifBlank { tr("lx_local_source_default", "本地音源") } to
                        String(bytes, Charsets.UTF_8)
                }
            }
            readResult.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: tr("lx_file_read_failed", "读取脚本文件失败"),
                    Toast.LENGTH_LONG,
                ).show()
            }.onSuccess { (fallbackName, scriptText) ->
                model.importLxScript(scriptText, fallbackName) { ok, importedName ->
                    val message = if (ok) {
                        tr("lx_import_success", "已导入音源：%s").format(importedName)
                    } else {
                        model.error ?: tr("lx_import_failed", "私有音源导入失败")
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LazyColumn(
        modifier = pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 分区 1：添加私有音源
        item(key = "add_private_source_section") {
            Column(Modifier.fillMaxWidth()) {
                SmallTitle(
                    text = tr("private_source_add_section", "添加私有音源"),
                    insideMargin = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 6.dp),
                )
                SeamlessCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 26.dp,
                    insideMargin = PaddingValues(0.dp),
                ) {
                    PrivateSourceActionRow(
                        icon = LinkPlusIcon,
                        label = tr("private_source_import_url", "通过在线链接 (URL) 导入"),
                        accent = accentColor,
                        onClick = {
                            urlError = null
                            urlSheetOpen = true
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        thickness = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.16f),
                    )
                    PrivateSourceActionRow(
                        icon = FilePlusIcon,
                        label = tr("private_source_import_file", "导入本地 .js 音源文件"),
                        accent = accentColor,
                        onClick = {
                            localFilePicker.launch(
                                arrayOf(
                                    "text/javascript",
                                    "application/javascript",
                                    "application/x-javascript",
                                    "text/plain",
                                    "*/*",
                                ),
                            )
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        thickness = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.16f),
                    )
                    PrivateSourceActionRow(
                        icon = PasteCodeIcon,
                        label = tr("private_source_import_paste", "粘贴脚本代码导入"),
                        accent = accentColor,
                        onClick = {
                            pasteError = null
                            pasteSheetOpen = true
                        },
                    )
                }
                Text(
                    text = tr(
                        "private_source_add_helper",
                        "支持在线 http/https 链接、本地 .js 文件与代码粘贴导入（上限 5 MB，持久化至 filesDir/custom_sources）。自动解析元信息与平台能力，并支持单源延迟测速。",
                    ),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp),
                )
            }
        }

        // 分区 2：已导入音源 (N)
        item(key = "imported_sources_header") {
            SmallTitle(
                text = tr("private_source_imported_header", "已导入音源 (%d)").format(sources.size),
                insideMargin = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 2.dp),
            )
        }

        if (sources.isEmpty()) {
            item(key = "imported_sources_empty") {
                SeamlessCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 26.dp,
                    insideMargin = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
                ) {
                    Text(
                        text = tr(
                            "private_source_empty",
                            "尚未导入私有音源。导入并启用兼容 LX 自定义源协议的 .js 脚本后，即可按四档调度策略自动参与播放与下载解析。",
                        ),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            val primaryEnabledId = sources.firstOrNull { it.enabled }?.id
            val enabledCount = sources.count { it.enabled }
            itemsIndexed(sources, key = { _, item -> item.id }) { index, source ->
                val speedState = speedStates[source.id] ?: LxSpeedTestState.Idle
                PrivateAudioSourceCard(
                    source = source,
                    isPrimaryEnabled = source.id == primaryEnabledId && enabledCount > 1,
                    priorityRank = index + 1,
                    speedState = speedState,
                    accentColor = accentColor,
                    onToggleEnabled = { checked -> model.setLxSourceEnabled(source.id, checked) },
                    onSpeedTest = { model.measureLxLatency(source.id) },
                    onOpenMenu = { activeMenuSource = source },
                )
            }
        }

        if (sources.isNotEmpty()) {
            item(key = "private_source_tools") {
                SeamlessCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 26.dp,
                    insideMargin = PaddingValues(0.dp),
                ) {
                    Preference(
                        title = tr("private_source_view_logs", "查看脚本运行日志"),
                        summary = tr("private_source_view_logs_summary", "查看 QuickJS 控制台输出、请求链路与四档路由命中记录"),
                    ) {
                        logDialogVisible = true
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        thickness = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.16f),
                    )
                    Preference(
                        title = tr("lx_clear_cache", "清除解析地址缓存"),
                        summary = tr("lx_clear_cache_summary", "强制下次播放重新向私有音源获取最新链接"),
                    ) {
                        model.app.lxSources.clearCache()
                        Toast.makeText(context, tr("lx_cache_cleared", "已清除解析缓存"), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // 1. 在线 URL 导入 Sheet
    AuraInputSheet(
        show = urlSheetOpen,
        title = tr("private_source_import_url", "通过在线链接 (URL) 导入"),
        summary = tr("private_source_url_hint", "请输入以 http:// 或 https:// 开头的 .js 音源直链（上限 5 MB），后续支持一键刷新更新。"),
        onDismissRequest = { if (!urlImporting) urlSheetOpen = false },
        confirmEnabled = !urlImporting && urlInput.isNotBlank(),
        dismissEnabled = !urlImporting,
        confirmLabel = if (urlImporting) tr("importing", "导入中…") else tr("import", "导入"),
        onConfirm = {
            val trimmed = urlInput.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                urlError = tr("invalid_http_url", "请输入有效的 http:// 或 https:// 链接")
                return@AuraInputSheet
            }
            urlError = null
            urlImporting = true
            model.importLxSource(trimmed) { ok, name ->
                urlImporting = false
                if (ok) {
                    urlInput = ""
                    urlSheetOpen = false
                    Toast.makeText(context, tr("lx_import_success", "已导入音源：%s").format(name), Toast.LENGTH_SHORT).show()
                } else {
                    urlError = model.error ?: tr("lx_import_failed", "私有音源导入失败")
                }
            }
        },
    ) {
        AuraTextField(
            value = urlInput,
            onValueChange = { urlInput = it; urlError = null },
            label = tr("source_url", "音源链接 (http/https)"),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        urlError?.let { msg ->
            Text(
                text = msg,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }

    // 2. 粘贴脚本代码导入 Sheet
    AuraInputSheet(
        show = pasteSheetOpen,
        title = tr("private_source_import_paste", "粘贴脚本代码导入"),
        summary = tr("private_source_paste_hint", "粘贴兼容 LX 自定义源协议的 JavaScript 源码。留空名称时将自动从头部 @name 注释识别。"),
        initiallyExpanded = true,
        onDismissRequest = { if (!pasteImporting) pasteSheetOpen = false },
        confirmEnabled = !pasteImporting && pasteCodeInput.isNotBlank(),
        dismissEnabled = !pasteImporting,
        confirmLabel = if (pasteImporting) tr("importing", "导入中…") else tr("import", "导入"),
        onConfirm = {
            val code = pasteCodeInput.trim()
            if (code.isEmpty()) {
                pasteError = tr("lx_script_empty", "请先粘贴脚本代码")
                return@AuraInputSheet
            }
            if (code.toByteArray(Charsets.UTF_8).size > MAX_LX_SCRIPT_BYTES) {
                pasteError = tr("lx_file_too_large", "音源脚本超过 5 MB 上限")
                return@AuraInputSheet
            }
            pasteError = null
            pasteImporting = true
            model.importLxScript(code, pasteNameInput.trim()) { ok, name ->
                pasteImporting = false
                if (ok) {
                    pasteNameInput = ""
                    pasteCodeInput = ""
                    pasteSheetOpen = false
                    Toast.makeText(context, tr("lx_import_success", "已导入音源：%s").format(name), Toast.LENGTH_SHORT).show()
                } else {
                    pasteError = model.error ?: tr("lx_import_failed", "脚本初始化失败，请检查代码完整性")
                }
            }
        },
    ) {
        AuraTextField(
            value = pasteNameInput,
            onValueChange = { pasteNameInput = it },
            label = tr("private_source_optional_name", "音源名称（可选，默认自动识别 @name）"),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        AuraTextField(
            value = pasteCodeInput,
            onValueChange = { pasteCodeInput = it; pasteError = null },
            label = tr("private_source_code_field", "粘贴 .js 脚本源码"),
            singleLine = false,
            modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp),
        )
        pasteError?.let { msg ->
            Text(
                text = msg,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }

    // 3. 单源管理操作菜单 Sheet
    val menuTarget = activeMenuSource
    AuraActionSheet(
        show = menuTarget != null,
        title = menuTarget?.name,
        summary = menuTarget?.let { src ->
            listOfNotNull(
                src.displayVersion.takeIf { it.isNotBlank() },
                src.author.takeIf { it.isNotBlank() },
                src.url.takeIf { it.isNotBlank() },
            ).joinToString(" · ").takeIf { it.isNotBlank() }
        },
        onDismissRequest = { activeMenuSource = null },
    ) {
        if (menuTarget != null) {
            val currentIndex = sources.indexOfFirst { it.id == menuTarget.id }
            AuraSheetListCard {
                MochiSheetListRow(
                    title = tr("private_source_speed_test", "立即延迟测速"),
                    onClick = {
                        activeMenuSource = null
                        model.measureLxLatency(menuTarget.id)
                    },
                )
                MochiSheetListRow(
                    title = tr("private_source_view_qualities", "查看支持平台与音质"),
                    onClick = {
                        activeMenuSource = null
                        qualitiesDialogSource = menuTarget
                    },
                )
                MochiSheetListRow(
                    title = tr("private_source_view_logs", "查看脚本日志"),
                    onClick = {
                        activeMenuSource = null
                        logDialogVisible = true
                    },
                )
                if (menuTarget.url.startsWith("http://", ignoreCase = true) ||
                    menuTarget.url.startsWith("https://", ignoreCase = true)
                ) {
                    MochiSheetListRow(
                        title = tr("private_source_refresh_online", "刷新在线脚本"),
                        subtitle = menuTarget.url,
                        onClick = {
                            activeMenuSource = null
                            model.refreshLxSource(menuTarget.id) { ok, info ->
                                Toast.makeText(
                                    context,
                                    if (ok) tr("private_source_refreshed", "已更新：%s").format(info) else info,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
                MochiSheetListRow(
                    title = tr("lx_replace_url", "更换在线链接"),
                    onClick = {
                        activeMenuSource = null
                        replaceUrlInput = menuTarget.url
                        replaceUrlTarget = menuTarget
                    },
                )
                if (currentIndex > 0) {
                    MochiSheetListRow(
                        title = tr("private_source_pin_top", "设为最高优先级（主源）"),
                        onClick = {
                            activeMenuSource = null
                            model.pinLxSourceToTop(menuTarget.id)
                        },
                    )
                    MochiSheetListRow(
                        title = tr("private_source_move_up", "上移优先级"),
                        onClick = {
                            activeMenuSource = null
                            model.moveLxSourceUp(menuTarget.id)
                        },
                    )
                }
                if (currentIndex in 0 until sources.lastIndex) {
                    MochiSheetListRow(
                        title = tr("private_source_move_down", "下移优先级"),
                        onClick = {
                            activeMenuSource = null
                            model.moveLxSourceDown(menuTarget.id)
                        },
                    )
                }
                MochiSheetListRow(
                    title = tr("lx_recheck", "重新初始化检查"),
                    onClick = {
                        activeMenuSource = null
                        model.recheckLxSource(menuTarget.id) { ok ->
                            Toast.makeText(
                                context,
                                if (ok) tr("lx_recheck_ok", "脚本校验通过")
                                else (model.error ?: tr("lx_check_failed", "脚本检查失败")),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
                MochiSheetListRow(
                    title = tr("delete_source", "删除音源"),
                    destructive = true,
                    onClick = {
                        activeMenuSource = null
                        pendingDeleteSource = menuTarget
                    },
                )
            }
        }
    }

    // 4. 脚本支持音质弹窗
    val qualSource = qualitiesDialogSource
    WindowDialog(
        show = qualSource != null,
        title = qualSource?.name.orEmpty(),
        summary = tr("private_source_qualities_summary", "以下为脚本初始化握手（inited）声明的平台能力与音质档位"),
        onDismissRequest = { qualitiesDialogSource = null },
    ) {
        if (qualSource != null) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (qualSource.platforms.isEmpty()) {
                    Text(
                        text = tr("lx_unknown_platforms", "未识别到平台声明"),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    qualSource.platforms.forEach { platform ->
                        val qualities = platform.qualitys.map { LxQualities.of(it).label }
                            .ifEmpty { listOf("默认") }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = LxPlatforms.label(platform.key),
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = qualities.joinToString(" · "),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
                GlassDialogButton(
                    onClick = { qualitiesDialogSource = null },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) {
                    Text(tr("ok", "确定"))
                }
            }
        }
    }

    // 5. 脚本日志查看 Sheet
    AuraActionSheet(
        show = logDialogVisible,
        title = tr("private_source_view_logs", "脚本运行日志"),
        initiallyExpanded = true,
        showCloseButton = true,
        onDismissRequest = { logDialogVisible = false },
    ) {
        val logs = remember(logDialogVisible) { model.app.lxSources.console.snapshot() }
        var logLines by remember(logDialogVisible) { mutableStateOf(logs) }
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MochiButton(
                onClick = {
                    val text = logLines.joinToString("\n")
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("AuraLxLogs", text))
                    Toast.makeText(context, tr("copied", "已复制日志"), Toast.LENGTH_SHORT).show()
                },
                enabled = logLines.isNotEmpty(),
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
            ) { MochiText(tr("copy", "复制")) }
            MochiButton(
                onClick = {
                    model.app.lxSources.console.clear()
                    logLines = emptyList()
                },
                enabled = logLines.isNotEmpty(),
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
            ) { MochiText(tr("clear", "清空")) }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 420.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(
                text = if (logLines.isEmpty()) tr("private_source_logs_empty", "暂无运行日志")
                else logLines.joinToString("\n"),
                style = MiuixTheme.textStyles.body2.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }

    // 6. 更换在线链接 Sheet
    val replacing = replaceUrlTarget
    AuraInputSheet(
        show = replacing != null,
        title = tr("lx_replace_url", "更换在线链接"),
        summary = tr("lx_replace_url_hint", "保留当前音源的启用状态与优先级；下载或初始化失败时旧脚本原样保留。"),
        onDismissRequest = { if (!replaceBusy) replaceUrlTarget = null },
        confirmEnabled = !replaceBusy && replaceUrlInput.isNotBlank(),
        dismissEnabled = !replaceBusy,
        confirmLabel = if (replaceBusy) tr("updating", "更新中…") else tr("confirm", "确定"),
        onConfirm = {
            val target = replacing ?: return@AuraInputSheet
            replaceBusy = true
            model.updateLxSourceUrl(target.id, replaceUrlInput.trim()) { ok, name ->
                replaceBusy = false
                if (ok) {
                    replaceUrlTarget = null
                    Toast.makeText(context, tr("private_source_refreshed", "已更新：%s").format(name), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, model.error ?: tr("lx_update_failed", "更新失败"), Toast.LENGTH_LONG).show()
                }
            }
        },
    ) {
        AuraTextField(
            value = replaceUrlInput,
            onValueChange = { replaceUrlInput = it },
            label = tr("source_url", "音源链接 (http/https)"),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // 7. 删除确认弹窗
    val deleting = pendingDeleteSource
    AuraConfirmationDialog(
        show = deleting != null,
        title = tr("delete_source", "删除音源"),
        summary = tr("delete_source_confirm_named", "确定删除「%s」并移除本地脚本文件？删除后需重新导入。")
            .format(deleting?.name.orEmpty()),
        confirmLabel = tr("delete", "删除"),
        destructive = true,
        onDismissRequest = { pendingDeleteSource = null },
        onConfirm = {
            deleting?.let { model.removeLxSource(it.id) }
            pendingDeleteSource = null
        },
    )
}

@Composable
private fun PrivateSourceActionRow(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = accent,
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MiuixTheme.textStyles.body1,
            color = accent,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun PrivateAudioSourceCard(
    source: LxSource,
    isPrimaryEnabled: Boolean,
    priorityRank: Int,
    speedState: LxSpeedTestState,
    accentColor: Color,
    onToggleEnabled: (Boolean) -> Unit,
    onSpeedTest: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val chipBg = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)
    val chipText = scheme.onSurface.copy(alpha = 0.88f)

    SeamlessCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onOpenMenu,
                    onLongClick = onOpenMenu,
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 标题行：名称 + 版本号 (+ 主源标记)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = source.name,
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (source.displayVersion.isNotBlank()) {
                        Text(
                            text = source.displayVersion,
                            style = MiuixTheme.textStyles.body2,
                            color = scheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                    }
                    if (isPrimaryEnabled) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = if (isDark) 0.24f else 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = tr("private_source_primary_badge", "主源"),
                                style = MiuixTheme.textStyles.footnote1,
                                color = accentColor,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    } else if (source.enabled && priorityRank > 1) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(chipBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "#$priorityRank",
                                style = MiuixTheme.textStyles.footnote1,
                                color = scheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }

                // 简介
                val subtitle = source.description.ifBlank {
                    source.author.ifBlank {
                        source.url.ifBlank { tr("private_source_local_desc", "本地持久化私有音源") }
                    }
                }
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = scheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (source.lastError.isNotBlank()) {
                    Text(
                        text = source.lastError,
                        style = MiuixTheme.textStyles.footnote1,
                        color = scheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 平台能力标签胶囊
                val platformLabels = source.platforms
                    .filter { it.supports("musicUrl") }
                    .map { LxPlatforms.shortLabel(it.key) }
                    .distinct()
                    .ifEmpty { listOf(tr("lx_unknown_platforms", "未识别")) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    platformLabels.forEach { label ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(chipBg)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = label,
                                style = MiuixTheme.textStyles.footnote1,
                                color = chipText,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // 右侧操作区：上方 Switch + 下方单源延迟测速胶囊按钮
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Switch(
                    checked = source.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.switchColors(
                        checkedTrackColor = accentColor,
                        checkedThumbColor = Color.White,
                    ),
                )
                SpeedTestCapsuleButton(
                    state = speedState,
                    accentColor = accentColor,
                    isDark = isDark,
                    onClick = onSpeedTest,
                )
            }
        }
    }
}

@Composable
private fun SpeedTestCapsuleButton(
    state: LxSpeedTestState,
    accentColor: Color,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val (tint, bgColor, labelText) = when (state) {
        LxSpeedTestState.Idle -> Triple(
            accentColor,
            accentColor.copy(alpha = if (isDark) 0.22f else 0.14f),
            null,
        )
        LxSpeedTestState.Testing -> Triple(
            accentColor,
            accentColor.copy(alpha = if (isDark) 0.28f else 0.18f),
            tr("speed_testing", "测速…"),
        )
        is LxSpeedTestState.Success -> {
            val color = when {
                state.latencyMs < 900L -> Color(0xFF34C759)
                state.latencyMs < 2200L -> Color(0xFFFF9F0A)
                else -> Color(0xFFFF453A)
            }
            Triple(color, color.copy(alpha = if (isDark) 0.22f else 0.14f), "${state.latencyMs} ms")
        }
        is LxSpeedTestState.Failed -> {
            val color = Color(0xFFFF453A)
            Triple(
                color,
                color.copy(alpha = if (isDark) 0.22f else 0.14f),
                if (state.timeout) tr("speed_timeout", "超时") else tr("speed_failed", "失败"),
            )
        }
    }

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .clickable(enabled = state !is LxSpeedTestState.Testing, onClick = onClick)
            .padding(
                horizontal = if (labelText == null) 18.dp else 10.dp,
                vertical = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = SpeedometerIcon,
            contentDescription = tr("private_source_speed_test", "单源延迟测速"),
            modifier = Modifier.size(16.dp),
            tint = tint,
        )
        if (labelText != null) {
            Text(
                text = labelText,
                style = MiuixTheme.textStyles.footnote1,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

private fun queryDocumentDisplayName(context: Context, uri: android.net.Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

// ---------- 参考图 1 / 图 2 专属矢量图标与配色 ----------

internal val CoralAccent = Color(0xFFE05246)

internal val CodeTagIcon: ImageVector by lazy {
    ImageVector.Builder("AuraCodeTag", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.1f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(8f, 7f); lineTo(3f, 12f); lineTo(8f, 17f)
            moveTo(16f, 7f); lineTo(21f, 12f); lineTo(16f, 17f)
            moveTo(13.8f, 5f); lineTo(10.2f, 19f)
        }
    }.build()
}

internal val LinkPlusIcon: ImageVector by lazy {
    ImageVector.Builder("AuraLinkPlus", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(10f, 13f)
            curveTo(10.8f, 13.8f, 12.1f, 14f, 13.2f, 13.4f)
            lineTo(17.4f, 9.2f)
            curveTo(18.8f, 7.8f, 18.8f, 5.5f, 17.4f, 4.1f)
            curveTo(16f, 2.7f, 13.7f, 2.7f, 12.3f, 4.1f)
            lineTo(10.4f, 6f)
            moveTo(11f, 15.6f)
            lineTo(9.1f, 17.5f)
            curveTo(7.7f, 18.9f, 5.4f, 18.9f, 4f, 17.5f)
            curveTo(2.6f, 16.1f, 2.6f, 13.8f, 4f, 12.4f)
            lineTo(8.2f, 8.2f)
            curveTo(9.3f, 7.6f, 10.6f, 7.8f, 11.4f, 8.6f)
            moveTo(17.5f, 14.5f); lineTo(17.5f, 20.5f)
            moveTo(14.5f, 17.5f); lineTo(20.5f, 17.5f)
        }
    }.build()
}

internal val FilePlusIcon: ImageVector by lazy {
    ImageVector.Builder("AuraFilePlus", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(14f, 3f); lineTo(7f, 3f)
            curveTo(5.9f, 3f, 5f, 3.9f, 5f, 5f); lineTo(5f, 13f)
            moveTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 19f)
            curveTo(19f, 20.1f, 18.1f, 21f, 17f, 21f); lineTo(11f, 21f)
            moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
            moveTo(7f, 15.5f); lineTo(7f, 21.5f)
            moveTo(4f, 18.5f); lineTo(10f, 18.5f)
        }
    }.build()
}

private val PasteCodeIcon: ImageVector by lazy {
    ImageVector.Builder("AuraPasteCode", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(9f, 5f); lineTo(17f, 5f)
            curveTo(18.1f, 5f, 19f, 5.9f, 19f, 7f); lineTo(19f, 17f)
            curveTo(19f, 18.1f, 18.1f, 19f, 17f, 19f); lineTo(9f, 19f)
            curveTo(7.9f, 19f, 7f, 18.1f, 7f, 17f); lineTo(7f, 7f)
            curveTo(7f, 5.9f, 7.9f, 5f, 9f, 5f); close()
            moveTo(15f, 5f); lineTo(15f, 4f)
            curveTo(15f, 3.4f, 14.6f, 3f, 14f, 3f); lineTo(6f, 3f)
            curveTo(4.9f, 3f, 4f, 3.9f, 4f, 5f); lineTo(4f, 15f)
            curveTo(4f, 15.6f, 4.4f, 16f, 5f, 16f); lineTo(7f, 16f)
        }
    }.build()
}

private val SpeedometerIcon: ImageVector by lazy {
    ImageVector.Builder("AuraSpeedometer", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(12f, 21f)
            curveTo(16.97f, 21f, 21f, 16.97f, 21f, 12f)
            curveTo(21f, 7.03f, 16.97f, 3f, 12f, 3f)
            curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f)
            curveTo(3f, 16.97f, 7.03f, 21f, 12f, 21f); close()
            moveTo(12f, 12f); lineTo(15.6f, 8.6f)
            moveTo(12f, 6.2f); lineTo(12f, 7.4f)
            moveTo(6.8f, 12f); lineTo(8f, 12f)
            moveTo(16f, 12f); lineTo(17.2f, 12f)
        }
    }.build()
}
