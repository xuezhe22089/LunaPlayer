// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import btm.m.auraplayer.data.ArchiveAlbumStat
import btm.m.auraplayer.data.ArchiveSongStat
import btm.m.auraplayer.data.HomeSidebarConfig
import btm.m.auraplayer.data.ListenTimeSlot
import btm.m.auraplayer.data.ListeningArchiveSnapshot
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.list.MochiListRow
import kotlin.math.min
import kotlin.math.roundToInt

private const val POSTER_VIRTUAL_WIDTH_DP = 360f
private const val POSTER_VIRTUAL_HEIGHT_DP = 640f

internal enum class SidebarPosterQuality(val width: Int, val height: Int) {
    VERY_LOW(360, 640),
    LOW(540, 960),
    STANDARD(1080, 1920),
    HIGH(1440, 2560),
    ULTRA(2160, 3840),
}

internal enum class SidebarPosterSection {
    USER_INFO,
    SCOPE_TAGS,
    DURATION,
    HEATMAP,
    TOP_SONGS,
    TOP_ALBUMS,
}

@Composable
private fun sidebarPosterSectionLabel(section: SidebarPosterSection): String = when (section) {
    SidebarPosterSection.USER_INFO -> tr("sidebar_poster_item_user", "头像与昵称")
    SidebarPosterSection.SCOPE_TAGS -> tr("sidebar_poster_item_scope", "周期与来源")
    SidebarPosterSection.DURATION -> tr("sidebar_listening_duration", "听歌时长")
    SidebarPosterSection.HEATMAP -> tr("sidebar_heatmap_title", "听歌热力图")
    SidebarPosterSection.TOP_SONGS -> tr("sidebar_top_songs", "常听单曲")
    SidebarPosterSection.TOP_ALBUMS -> tr("sidebar_top_albums", "常听专辑")
}

private fun defaultPosterSections(config: HomeSidebarConfig): Set<SidebarPosterSection> = buildSet {
    add(SidebarPosterSection.USER_INFO)
    add(SidebarPosterSection.SCOPE_TAGS)
    if (config.showDurationCard) add(SidebarPosterSection.DURATION)
    if (config.showHeatmap) add(SidebarPosterSection.HEATMAP)
    if (config.showTopSongs) add(SidebarPosterSection.TOP_SONGS)
    if (config.showTopAlbums) add(SidebarPosterSection.TOP_ALBUMS)
}

@Composable
private fun sidebarPosterQualityLabel(quality: SidebarPosterQuality): String = when (quality) {
    SidebarPosterQuality.VERY_LOW -> tr("share_quality_very_low", "极低")
    SidebarPosterQuality.LOW -> tr("share_quality_low", "低")
    SidebarPosterQuality.STANDARD -> tr("sidebar_poster_quality_standard", "标准")
    SidebarPosterQuality.HIGH -> tr("share_quality_high", "高")
    SidebarPosterQuality.ULTRA -> tr("share_quality_ultra", "极高")
}

private data class SidebarPosterPalette(
    val isDark: Boolean,
    val advancedMaterial: Boolean,
    val showBorder: Boolean,
    val cardCorner: Dp,
    val bgTop: Color,
    val bgBottom: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val glowTertiary: Color,
    val cardBg: Color,
    val cardBgElevated: Color,
    val cardBorder: Color,
    val divider: Color,
    val titleColor: Color,
    val bodyColor: Color,
    val mutedColor: Color,
    val accent: Color,
    val pillBg: Color,
    val pillText: Color,
    val heatmapBase: Color,
)

@Composable
private fun rememberSidebarPosterPalette(
    config: HomeSidebarConfig,
): SidebarPosterPalette {
    val uiStyle = LocalAppUiStyle.current
    val colorStyle = LocalAuraColorStyle.current
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    val miuixScheme = MiuixTheme.colorScheme
    val isDark = miuixScheme.surface.luminance() < 0.5f

    return when (uiStyle) {
        AppUiStyle.MATERIAL -> {
            val exp = rememberActiveExpressiveScheme()
            val bgTop = if (advancedMaterial) {
                lerp(exp.surface, exp.primaryContainer, if (isDark) 0.18f else 0.14f)
            } else {
                exp.surface
            }
            val bgBottom = if (advancedMaterial) {
                lerp(exp.surfaceContainerLowest, exp.tertiaryContainer, if (isDark) 0.14f else 0.12f)
            } else {
                exp.surfaceContainerLow
            }
            SidebarPosterPalette(
                isDark = isDark,
                advancedMaterial = advancedMaterial,
                showBorder = config.showBorder,
                cardCorner = 22.dp,
                bgTop = bgTop,
                bgBottom = bgBottom,
                glowPrimary = exp.primary.copy(alpha = if (isDark) 0.24f else 0.18f),
                glowSecondary = exp.tertiary.copy(alpha = if (isDark) 0.18f else 0.14f),
                glowTertiary = exp.secondary.copy(alpha = if (isDark) 0.16f else 0.12f),
                cardBg = exp.surfaceContainer.copy(alpha = if (advancedMaterial) (if (isDark) 0.72f else 0.80f) else 1f),
                cardBgElevated = exp.surfaceContainerHigh.copy(alpha = if (advancedMaterial) (if (isDark) 0.82f else 0.88f) else 1f),
                cardBorder = exp.outlineVariant.copy(alpha = if (isDark) 0.34f else 0.24f),
                divider = exp.outlineVariant.copy(alpha = if (isDark) 0.28f else 0.22f),
                titleColor = exp.onSurface,
                bodyColor = exp.onSurface,
                mutedColor = exp.onSurfaceVariant,
                accent = exp.primary,
                pillBg = exp.secondaryContainer.copy(alpha = if (advancedMaterial) 0.85f else 1f),
                pillText = exp.onSecondaryContainer,
                heatmapBase = exp.surfaceContainerHighest.copy(alpha = if (isDark) 0.88f else 0.92f),
            )
        }
        AppUiStyle.ONE -> {
            val one = rememberActiveOneUiPalette()
            val bg = Color(one.background)
            val card = Color(one.card)
            val cardAlt = Color(one.cardAlt)
            val accent = Color(one.accent)
            val accentDeep = Color(one.accentDeep)
            val bgTop = if (advancedMaterial) lerp(bg, accent, if (isDark) 0.12f else 0.08f) else bg
            val bgBottom = if (advancedMaterial) lerp(bg, accentDeep, if (isDark) 0.08f else 0.05f) else bg
            SidebarPosterPalette(
                isDark = isDark,
                advancedMaterial = advancedMaterial,
                showBorder = config.showBorder,
                cardCorner = 24.dp,
                bgTop = bgTop,
                bgBottom = bgBottom,
                glowPrimary = accent.copy(alpha = if (isDark) 0.22f else 0.15f),
                glowSecondary = accentDeep.copy(alpha = if (isDark) 0.16f else 0.11f),
                glowTertiary = Color(one.chip).copy(alpha = if (isDark) 0.20f else 0.16f),
                cardBg = card.copy(alpha = if (advancedMaterial) (if (isDark) 0.76f else 0.86f) else 1f),
                cardBgElevated = cardAlt.copy(alpha = if (advancedMaterial) (if (isDark) 0.86f else 0.92f) else 1f),
                cardBorder = Color(one.divider).copy(alpha = if (isDark) 0.48f else 0.36f),
                divider = Color(one.divider).copy(alpha = 0.55f),
                titleColor = Color(one.text),
                bodyColor = Color(one.text),
                mutedColor = Color(one.subText),
                accent = accentDeep,
                pillBg = Color(one.chip).copy(alpha = if (advancedMaterial) 0.88f else 1f),
                pillText = Color(one.onChip),
                heatmapBase = cardAlt,
            )
        }
        AppUiStyle.HYPER -> {
            val neutralHyper = !colorStyle.isDynamicEnabled
            val baseSurface = if (isDark) miuixScheme.surfaceContainer else miuixScheme.surface
            val accent = miuixScheme.primary
            val secondaryAccent = if (neutralHyper) {
                if (isDark) Color(0xFF7B8596) else Color(0xFF8E99AB)
            } else {
                miuixScheme.secondaryContainer
            }
            val bgTop = if (advancedMaterial) {
                lerp(baseSurface, accent, if (neutralHyper) (if (isDark) 0.08f else 0.05f) else (if (isDark) 0.18f else 0.12f))
            } else {
                baseSurface
            }
            val bgBottom = if (advancedMaterial) {
                lerp(
                    if (isDark) Color(0xFF0D0E12) else Color(0xFFF3F5F8),
                    accent,
                    if (neutralHyper) (if (isDark) 0.04f else 0.03f) else (if (isDark) 0.10f else 0.06f),
                )
            } else {
                if (isDark) miuixScheme.surface else miuixScheme.surfaceContainer
            }
            val cardCorner = if (config.followScreenCorner) 20.dp else config.cornerRadiusDp.coerceIn(14, 26).dp
            SidebarPosterPalette(
                isDark = isDark,
                advancedMaterial = advancedMaterial,
                showBorder = config.showBorder,
                cardCorner = cardCorner,
                bgTop = bgTop,
                bgBottom = bgBottom,
                glowPrimary = accent.copy(alpha = if (neutralHyper) (if (isDark) 0.14f else 0.10f) else (if (isDark) 0.28f else 0.20f)),
                glowSecondary = secondaryAccent.copy(alpha = if (isDark) 0.20f else 0.16f),
                glowTertiary = lerp(accent, Color.White, 0.35f).copy(alpha = if (isDark) 0.12f else 0.16f),
                cardBg = miuixScheme.surfaceContainer.copy(alpha = if (advancedMaterial) (if (isDark) 0.62f else 0.78f) else 0.98f),
                cardBgElevated = miuixScheme.surfaceContainerHigh.copy(alpha = if (advancedMaterial) (if (isDark) 0.78f else 0.88f) else 1f),
                cardBorder = miuixScheme.outline.copy(alpha = if (isDark) 0.28f else 0.16f),
                divider = miuixScheme.outline.copy(alpha = if (isDark) 0.20f else 0.12f),
                titleColor = miuixScheme.onSurface,
                bodyColor = miuixScheme.onSurface,
                mutedColor = miuixScheme.onSurfaceVariantSummary,
                accent = accent,
                pillBg = when {
                    neutralHyper -> miuixScheme.onSurface.copy(alpha = if (isDark) 0.12f else 0.08f)
                    isDark -> miuixScheme.secondaryContainer.copy(alpha = 0.86f)
                    else -> accent.copy(alpha = 0.14f)
                },
                pillText = when {
                    neutralHyper -> miuixScheme.onSurface
                    isDark -> miuixScheme.onSecondaryContainer
                    else -> accent
                },
                heatmapBase = miuixScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.85f else 0.90f),
            )
        }
    }
}

private fun sanitizePosterUserName(rawName: String): String {
    val trimmed = rawName.trim()
    if (trimmed.isBlank()) return ""
    if (trimmed.contains("aura player", ignoreCase = true) || trimmed.equals("aura", ignoreCase = true)) {
        return ""
    }
    return trimmed
}

private fun posterTimeSlotLabel(slot: ListenTimeSlot): String = when (slot) {
    ListenTimeSlot.MORNING -> tr("slot_morning", "清晨")
    ListenTimeSlot.AFTERNOON -> tr("slot_afternoon", "午后")
    ListenTimeSlot.EVENING -> tr("slot_evening", "傍晚")
    ListenTimeSlot.LATE_NIGHT -> tr("slot_late_night", "深夜")
    ListenTimeSlot.NONE -> "—"
}

@Composable
internal fun HomeSidebarPosterSheet(
    show: Boolean,
    snapshot: ListeningArchiveSnapshot,
    config: HomeSidebarConfig,
    cloudDisabled: Boolean,
    avatarUri: String,
    rawDisplayName: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val posterLayer = rememberGraphicsLayer()

    var selectedQuality by remember { mutableStateOf(SidebarPosterQuality.STANDARD) }
    var selectedSections by remember(config) { mutableStateOf(defaultPosterSections(config)) }
    var busy by remember { mutableStateOf(false) }

    val expressive = if (LocalAppUiStyle.current == AppUiStyle.MATERIAL) rememberActiveExpressiveScheme() else null
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f

    val safeDisplayName = remember(rawDisplayName) { sanitizePosterUserName(rawDisplayName) }
    val sourcesSummary = remember(snapshot.sources, cloudDisabled) {
        formatListeningSourcesSummary(snapshot.sources, cloudDisabled)
    }
    val periodLabel = archivePeriodLabel(snapshot.period)

    // Preload avatar + song/album artwork as software ImageBitmaps for reliable GraphicsLayer capture.
    val artworkUrls = remember(avatarUri, snapshot.topSongs, snapshot.topAlbums) {
        buildList {
            if (avatarUri.isNotBlank()) add(avatarUri)
            snapshot.topSongs.take(5).forEach { if (it.song.artwork.isNotBlank()) add(it.song.artwork) }
            snapshot.topAlbums.take(4).forEach { if (it.artwork.isNotBlank()) add(it.artwork) }
        }.distinct()
    }
    var loadedImages by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }

    LaunchedEffect(show, artworkUrls) {
        if (!show || artworkUrls.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        val decoded = withContext(Dispatchers.IO) {
            val resultMap = LinkedHashMap<String, ImageBitmap>(artworkUrls.size)
            for (url in artworkUrls) {
                val bmp = runCatching {
                    val req = ImageRequest.Builder(context)
                        .data(url)
                        .size(320)
                        .allowHardware(false)
                        .build()
                    (loader.execute(req) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
                }.getOrNull()
                if (bmp != null) resultMap[url] = bmp
            }
            resultMap
        }
        loadedImages = decoded
    }

    suspend fun captureScaledPoster(quality: SidebarPosterQuality): Bitmap {
        val raw = posterLayer.toImageBitmap().asAndroidBitmap()
        return withContext(Dispatchers.Default) {
            val software = if (raw.config == Bitmap.Config.HARDWARE) {
                raw.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                raw
            }
            if (software.width == quality.width && software.height == quality.height) {
                software
            } else {
                Bitmap.createScaledBitmap(software, quality.width, quality.height, true)
            }
        }
    }

    fun performAction(share: Boolean) {
        if (busy || posterLayer.size.width <= 0 || posterLayer.size.height <= 0) return
        scope.launch {
            busy = true
            try {
                val bitmap = captureScaledPoster(selectedQuality)
                if (share) {
                    val result = runCatching { shareSidebarPosterBitmap(context, bitmap) }
                    if (result.isFailure) {
                        Toast.makeText(
                            context,
                            tr("sidebar_poster_share_failed", "无法打开分享面板，请重试"),
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        onDismiss()
                    }
                } else {
                    val saved = saveSidebarPosterToGallery(context, bitmap)
                    Toast.makeText(
                        context,
                        if (saved) tr("sidebar_poster_saved", "海报已保存到相册")
                        else tr("sidebar_poster_save_failed", "保存海报失败，请重试"),
                        Toast.LENGTH_LONG,
                    ).show()
                    if (saved) onDismiss()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(
                    context,
                    if (share) tr("sidebar_poster_share_failed", "无法打开分享面板，请重试")
                    else tr("sidebar_poster_save_failed", "保存海报失败，请重试"),
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                busy = false
            }
        }
    }

    AuraActionSheet(
        show = show,
        onDismissRequest = { if (!busy) onDismiss() },
        title = tr("sidebar_generate_poster", "生成海报"),
        containerColor = expressive?.surfaceContainerLow ?: Color.Unspecified,
        dismissEnabled = !busy,
        enableDropdownNavigation = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 9:16 Poster Preview Frame
            val previewFrameBorder = expressive?.outlineVariant
                ?: MiuixTheme.colorScheme.outline.copy(alpha = if (isDark) 0.30f else 0.16f)
            Box(
                modifier = Modifier
                    .height(352.dp)
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.dp, previewFrameBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                PosterVirtualPreviewHost(
                    posterLayer = posterLayer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    ListeningArchivePosterCanvas(
                        snapshot = snapshot,
                        config = config,
                        selectedSections = selectedSections,
                        periodLabel = periodLabel,
                        sourcesSummary = sourcesSummary,
                        avatarBitmap = loadedImages[avatarUri],
                        displayName = safeDisplayName,
                        artworkMap = loadedImages,
                    )
                }
            }

            // Display items + Resolution dropdowns
            val allSections = SidebarPosterSection.entries
            val sectionsSummary = if (selectedSections.size == allSections.size) {
                tr("sidebar_poster_sections_all", "全部显示")
            } else {
                tr("sidebar_poster_sections_count", "已选 %d 项").format(selectedSections.size)
            }
            val qualities = SidebarPosterQuality.entries
            val qualityLabels = qualities.map { sidebarPosterQualityLabel(it) }
            AuraSheetListCard {
                MochiSheetDropdown(
                    items = allSections.map { section ->
                        val selected = section in selectedSections
                        DropdownItem(
                            text = sidebarPosterSectionLabel(section),
                            selected = selected,
                            enabled = !selected || selectedSections.size > 1,
                            onClick = {
                                selectedSections = if (selected) selectedSections - section else selectedSections + section
                            },
                        )
                    },
                    title = tr("sidebar_poster_sections", "显示项目"),
                    enabled = !busy,
                    dismissOnSelection = false,
                ) { toggle, available ->
                    MochiSheetListRow(
                        title = tr("sidebar_poster_sections", "显示项目"),
                        value = sectionsSummary,
                        chevron = true,
                        enabled = available,
                        onClick = toggle,
                    )
                }
                MochiSheetChoice(
                    title = tr("sidebar_poster_quality", "清晰度"),
                    items = qualityLabels,
                    selectedIndex = qualities.indexOf(selectedQuality).coerceAtLeast(0),
                    enabled = !busy,
                ) { index ->
                    selectedQuality = qualities[index]
                }
            }

            // [分享]  [保存]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiButton(
                    onClick = { performAction(share = true) },
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    style = MochiButtonStyle.Tonal,
                ) {
                    MochiText(tr("share", "分享"))
                }
                MochiButton(
                    onClick = { performAction(share = false) },
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                ) {
                    MochiText(tr("save", "保存"))
                }
            }

            // [全宽按钮 取消]
            MochiButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                style = MochiButtonStyle.Tonal,
            ) {
                MochiText(tr("cancel", "取消"))
            }
        }
    }
}

/**
 * Measures the poster content at a fixed 9:16 virtual canvas (360dp x 640dp), records it at full
 * native resolution into [posterLayer], and scales it visually to fit the sheet preview container.
 */
@Composable
private fun PosterVirtualPreviewHost(
    posterLayer: GraphicsLayer,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val virtualWidthPx = with(density) { POSTER_VIRTUAL_WIDTH_DP.dp.roundToPx() }.coerceAtLeast(1)
    val virtualHeightPx = with(density) { POSTER_VIRTUAL_HEIGHT_DP.dp.roundToPx() }.coerceAtLeast(1)

    Layout(
        modifier = modifier,
        content = {
            Box(
                modifier = Modifier
                    .size(POSTER_VIRTUAL_WIDTH_DP.dp, POSTER_VIRTUAL_HEIGHT_DP.dp)
                    .drawWithContent {
                        posterLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(posterLayer)
                    },
            ) {
                content()
            }
        },
    ) { measurables, constraints ->
        val placeable = measurables.first().measure(
            Constraints.fixed(virtualWidthPx, virtualHeightPx),
        )
        val outW = if (constraints.hasBoundedWidth) constraints.maxWidth else virtualWidthPx
        val outH = if (constraints.hasBoundedHeight) constraints.maxHeight else virtualHeightPx
        val scale = min(outW.toFloat() / virtualWidthPx.toFloat(), outH.toFloat() / virtualHeightPx.toFloat())
        val offsetX = ((outW - virtualWidthPx * scale) / 2f).roundToInt()
        val offsetY = ((outH - virtualHeightPx * scale) / 2f).roundToInt()
        layout(outW, outH) {
            placeable.placeRelativeWithLayer(offsetX, offsetY) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/**
 * Strictly 9:16 (360dp x 640dp) listening archive poster adapting to current UI theme, dynamic color,
 * material mode, selected period/sources, and visible sidebar sections. Contains zero app branding.
 */
@Composable
private fun ListeningArchivePosterCanvas(
    snapshot: ListeningArchiveSnapshot,
    config: HomeSidebarConfig,
    selectedSections: Set<SidebarPosterSection>,
    periodLabel: String,
    sourcesSummary: String,
    avatarBitmap: ImageBitmap?,
    displayName: String,
    artworkMap: Map<String, ImageBitmap>,
) {
    val palette = rememberSidebarPosterPalette(config)

    val showUserInfo = SidebarPosterSection.USER_INFO in selectedSections
    val showScopeTags = SidebarPosterSection.SCOPE_TAGS in selectedSections
    val showDuration = SidebarPosterSection.DURATION in selectedSections
    val showHeatmap = SidebarPosterSection.HEATMAP in selectedSections
    val showSongs = SidebarPosterSection.TOP_SONGS in selectedSections && snapshot.topSongs.isNotEmpty()
    val showAlbums = SidebarPosterSection.TOP_ALBUMS in selectedSections && snapshot.topAlbums.isNotEmpty()

    // Fit item counts gracefully into the fixed 9:16 canvas without clipping.
    val visibleSongLimit = when {
        !showSongs -> 0
        showDuration && showHeatmap && showAlbums -> 3
        showDuration && (showHeatmap || showAlbums) -> 4
        else -> 5
    }.coerceAtMost(config.topSongsLimit)
    val visibleAlbumLimit = when {
        !showAlbums -> 0
        else -> 3
    }.coerceAtMost(config.topAlbumsLimit)

    val displaySongs = snapshot.topSongs.take(visibleSongLimit)
    val displayAlbums = snapshot.topAlbums.take(visibleAlbumLimit)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to palette.bgTop,
                    1f to palette.bgBottom,
                ),
            ),
    ) {
        if (palette.advancedMaterial) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.glowPrimary, Color.Transparent),
                        center = Offset(size.width * 0.18f, size.height * 0.14f),
                        radius = size.width * 0.85f,
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.18f, size.height * 0.14f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.glowSecondary, Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.48f),
                        radius = size.width * 0.78f,
                    ),
                    radius = size.width * 0.78f,
                    center = Offset(size.width * 0.88f, size.height * 0.48f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.glowTertiary, Color.Transparent),
                        center = Offset(size.width * 0.30f, size.height * 0.88f),
                        radius = size.width * 0.72f,
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.30f, size.height * 0.88f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showUserInfo || showScopeTags) {
                PosterHeaderSection(
                    palette = palette,
                    showUserInfo = showUserInfo,
                    showScopeTags = showScopeTags,
                    avatarBitmap = avatarBitmap,
                    displayName = displayName,
                    periodLabel = periodLabel,
                    sourcesSummary = sourcesSummary,
                    dateLabel = snapshot.dateLabel,
                )
            }

            if (snapshot.isEmpty && !showDuration && !showHeatmap) {
                PosterEmptyCard(
                    palette = palette,
                    modifier = Modifier.weight(1f),
                )
            } else {
                if (showDuration) {
                    PosterDurationCard(
                        palette = palette,
                        snapshot = snapshot,
                    )
                }

                if (showHeatmap) {
                    PosterHeatmapCard(
                        palette = palette,
                        levels = snapshot.heatmapLevels,
                    )
                }

                if (displaySongs.isNotEmpty()) {
                    PosterTopSongsCard(
                        palette = palette,
                        songs = displaySongs,
                        artworkMap = artworkMap,
                    )
                } else if (SidebarPosterSection.TOP_SONGS in selectedSections && !showAlbums) {
                    PosterEmptyCard(palette = palette)
                }

                if (displayAlbums.isNotEmpty()) {
                    PosterTopAlbumsSection(
                        palette = palette,
                        albums = displayAlbums,
                        artworkMap = artworkMap,
                    )
                }
            }
        }
    }
}

private fun Modifier.posterCardSurface(palette: SidebarPosterPalette): Modifier {
    val shape = RoundedCornerShape(palette.cardCorner)
    val base = this
        .clip(shape)
        .background(palette.cardBg, shape)
    return if (palette.showBorder) {
        if (palette.advancedMaterial) {
            base.border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (palette.isDark) 0.22f else 0.72f),
                    0.5f to palette.cardBorder,
                    1f to palette.cardBorder.copy(alpha = palette.cardBorder.alpha * 0.7f),
                ),
                shape = shape,
            )
        } else {
            base.border(1.dp, palette.cardBorder, shape)
        }
    } else {
        base
    }
}

@Composable
private fun PosterHeaderSection(
    palette: SidebarPosterPalette,
    showUserInfo: Boolean,
    showScopeTags: Boolean,
    avatarBitmap: ImageBitmap?,
    displayName: String,
    periodLabel: String,
    sourcesSummary: String,
    dateLabel: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showUserInfo) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(palette.cardBgElevated)
                        .border(1.dp, palette.cardBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Image(
                            imageVector = MiuixIcons.Symbol.Music1.toImageVector(),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(palette.accent),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr("listening_archive", "听歌档案"),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = if (displayName.isNotBlank()) {
                        "$displayName · ${tr("sidebar_subtitle_personal", "个人聆听记录")}"
                    } else {
                        tr("sidebar_subtitle_personal", "个人聆听记录")
                    }
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        color = palette.mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (showScopeTags) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PosterTagPill(
                    text = periodLabel,
                    bg = palette.pillBg,
                    fg = palette.pillText,
                )
                PosterTagPill(
                    text = sourcesSummary,
                    bg = palette.cardBgElevated,
                    fg = palette.mutedColor,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = dateLabel,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.mutedColor,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PosterTagPill(
    text: String,
    bg: Color,
    fg: Color,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PosterDurationCard(
    palette: SidebarPosterPalette,
    snapshot: ListeningArchiveSnapshot,
) {
    val totalMinutes = (snapshot.totalDurationSec / 60L).toInt().coerceAtLeast(0)
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .posterCardSurface(palette)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(
            text = tr("sidebar_listening_duration", "听歌时长"),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.mutedColor,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (hours > 0) {
                Text(
                    text = hours.toString(),
                    style = TextStyle(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        color = palette.titleColor,
                        lineHeight = 30.sp,
                    ),
                )
                Text(
                    text = tr("sidebar_unit_hours", "小时"),
                    fontSize = 11.sp,
                    color = palette.mutedColor,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
            Text(
                text = if (hours == 0 && mins == 0 && snapshot.totalDurationSec > 0L) "<1" else mins.toString(),
                style = TextStyle(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    color = palette.titleColor,
                    lineHeight = 30.sp,
                ),
            )
            Text(
                text = tr("sidebar_unit_minutes", "分钟"),
                fontSize = 11.sp,
                color = palette.mutedColor,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.8.dp)
                .background(palette.divider),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PosterMetricItem(
                value = snapshot.totalPlayCount.toString(),
                label = tr("sidebar_metric_plays", "播放次数"),
                valueColor = palette.titleColor,
                labelColor = palette.mutedColor,
                modifier = Modifier.weight(1f),
            )
            PosterMetricItem(
                value = snapshot.uniqueTrackCount.toString(),
                label = tr("sidebar_metric_tracks", "收听曲目"),
                valueColor = palette.titleColor,
                labelColor = palette.mutedColor,
                modifier = Modifier.weight(1f),
            )
            PosterMetricItem(
                value = posterTimeSlotLabel(snapshot.peakTimeSlot),
                label = tr("sidebar_metric_peak_slot", "常听时段"),
                valueColor = palette.accent,
                labelColor = palette.mutedColor,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PosterMetricItem(
    value: String,
    label: String,
    valueColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = value,
            style = TextStyle(
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
                color = valueColor,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            fontSize = 10.sp,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PosterHeatmapCard(
    palette: SidebarPosterPalette,
    levels: List<Int>,
) {
    fun levelColor(level: Int): Color = when (level.coerceIn(0, 4)) {
        0 -> palette.heatmapBase
        1 -> lerp(palette.heatmapBase, palette.accent, 0.26f)
        2 -> lerp(palette.heatmapBase, palette.accent, 0.50f)
        3 -> lerp(palette.heatmapBase, palette.accent, 0.74f)
        else -> palette.accent
    }

    val normalized = if (levels.size >= 30) levels.takeLast(30) else List(30 - levels.size) { 0 } + levels

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .posterCardSurface(palette)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("sidebar_heatmap_title", "听歌热力图"),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.titleColor,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = tr("sidebar_heatmap_less", "少"),
                    fontSize = 9.5.sp,
                    color = palette.mutedColor,
                )
                for (lvl in 1..4) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(levelColor(lvl)),
                    )
                }
                Text(
                    text = tr("sidebar_heatmap_more", "多"),
                    fontSize = 9.5.sp,
                    color = palette.mutedColor,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in 0 until 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (col in 0 until 10) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(levelColor(normalized[row * 10 + col])),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterTopSongsCard(
    palette: SidebarPosterPalette,
    songs: List<ArchiveSongStat>,
    artworkMap: Map<String, ImageBitmap>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .posterCardSurface(palette)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = tr("sidebar_top_songs", "常听单曲"),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.titleColor,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        songs.forEachIndexed { index, stat ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text(
                    text = "${index + 1}",
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        color = if (index == 0) palette.accent else palette.mutedColor,
                    ),
                    modifier = Modifier.width(14.dp),
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.cardBgElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = artworkMap[stat.song.artwork]
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Image(
                            imageVector = MiuixIcons.Symbol.Music1.toImageVector(),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            colorFilter = ColorFilter.tint(palette.mutedColor),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stat.song.title.ifBlank { tr("unknown_song", "未知歌曲") },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.bodyColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stat.song.artist.isNotBlank()) {
                        Text(
                            text = stat.song.artist,
                            fontSize = 10.sp,
                            color = palette.mutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = tr("sidebar_play_count_times", "%d 次").format(stat.playCount),
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                        color = palette.mutedColor,
                    ),
                    maxLines = 1,
                )
            }
            if (index < songs.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 23.dp)
                        .height(0.6.dp)
                        .background(palette.divider),
                )
            }
        }
    }
}

@Composable
private fun PosterTopAlbumsSection(
    palette: SidebarPosterPalette,
    albums: List<ArchiveAlbumStat>,
    artworkMap: Map<String, ImageBitmap>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .posterCardSurface(palette)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = tr("sidebar_top_albums", "常听专辑"),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.titleColor,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            albums.forEach { album ->
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.cardBgElevated),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = artworkMap[album.artwork]
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Image(
                                imageVector = MiuixIcons.Symbol.Album1.toImageVector(),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                colorFilter = ColorFilter.tint(palette.mutedColor),
                            )
                        }
                    }
                    Text(
                        text = album.title,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.bodyColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tr("sidebar_play_count_times", "%d 次").format(album.playCount),
                        style = TextStyle(
                            fontSize = 9.5.sp,
                            fontFeatureSettings = "tnum",
                            color = palette.mutedColor,
                        ),
                        maxLines = 1,
                    )
                }
            }
            repeat((3 - albums.size).coerceAtLeast(0)) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PosterEmptyCard(
    palette: SidebarPosterPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .posterCardSurface(palette)
            .padding(horizontal = 16.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = tr("sidebar_empty_period", "当前时段暂无听歌记录，开始播放后将自动统计"),
            fontSize = 11.5.sp,
            color = palette.mutedColor,
            textAlign = TextAlign.Center,
        )
    }
}

private suspend fun saveSidebarPosterToGallery(context: Context, bitmap: Bitmap): Boolean =
    withContext(Dispatchers.IO) {
        val fileName = "ListeningArchive_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        try {
            resolver.openOutputStream(uri)?.use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            } ?: error("Null output stream")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

private suspend fun shareSidebarPosterBitmap(context: Context, bitmap: Bitmap) {
    val file = withContext(Dispatchers.IO) {
        val dir = context.cacheDir.resolve("poster-share").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 7L * 86400000 }?.forEach { it.delete() }
        dir.resolve("ListeningArchive_${System.currentTimeMillis()}.png").apply {
            outputStream().use { out -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.preset-files", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newRawUri("Listening Archive", uri)
    }
    context.startActivity(Intent.createChooser(intent, tr("sidebar_poster_share_title", "分享听歌海报")))
}
