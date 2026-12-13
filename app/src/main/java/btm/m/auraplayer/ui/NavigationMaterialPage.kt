// SPDX-License-Identifier: AGPL-3.0-or-later
// Adapted from HyperChanger NavigationMaterialPage; Aura owns its local settings and preview.
package btm.m.auraplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.ui.navigation.MAX_NAVIGATION_MATERIAL_BLUR
import btm.m.auraplayer.ui.navigation.MAX_NAVIGATION_MATERIAL_OPACITY
import btm.m.auraplayer.ui.navigation.MAX_MATERIAL_SHADOW
import btm.m.auraplayer.ui.navigation.NavigationMaterial
import btm.m.auraplayer.ui.player.PlayerNavigationGeometry
import btm.m.auraplayer.ui.player.miniPlayerMaterial
import btm.m.auraplayer.ui.navigation.NavigationMaterialSettings
import btm.m.auraplayer.ui.navigation.NavigationStyle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop as MiuixBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
internal fun NavigationMaterialPage(model: AuraViewModel, padding: PaddingValues) {
    val style = NavigationStyle.fromPreference(model.settings.value.navigation)
    if (style !in NavigationMaterialSettings.styles) return
    val store = model.app.navigationMaterial
    val materials by store.state.collectAsState()
    val material = materials[style] ?: NavigationMaterialSettings.defaults(style)
    val defaults = NavigationMaterialSettings.defaults(style)
    val cover = rememberRandomLocalCover(model)
    val mochi = style.followsLiquidGlassVersion && usesMochiGlass(followAppGlassMaterial = false)
    val softGlass = style == NavigationStyle.SOFT_GLASS
    val hdrHighlights = LocalHdrControlPeakGain.current > 1f
    val adjustableLens = !mochi && style != NavigationStyle.HYPER_OS && !softGlass
    DisposableEffect(store) { onDispose { store.save() } }

    MaterialParameterPage(
        padding = padding,
        styleKey = style.preferenceValue,
        material = material,
        defaults = defaults,
        onChange = { store.update(style, it) },
        onSave = store::save,
        onReset = {
            if (mochi) {
                store.update(style) {
                    it.copy(
                        blur = defaults.blur,
                        opacity = defaults.opacity,
                        highlight = defaults.highlight,
                        selectionOpacity = defaults.selectionOpacity,
                        shadowOpacity = defaults.shadowOpacity,
                        shadowRadius = defaults.shadowRadius,
                        shadowOffset = defaults.shadowOffset,
                    )
                }
                store.save()
            } else store.reset(style)
        },
        preview = { NavigationMaterialPreview(model, style, cover) },
        note = if (mochi) tr("nav_material_mochi_scope", "Liquid Glass 27 的标签栏、迷你播放器和搜索按钮共用模糊度和背景不透明度设置。标签栏使用内置阴影，阴影设置应用于迷你播放器和搜索按钮。") else null,
        refraction = adjustableLens || softGlass,
        lens = adjustableLens,
        highlight = !softGlass && (!mochi || hdrHighlights),
        selection = mochi || style == NavigationStyle.HYPER_OS_FLOATING || softGlass,
        press = adjustableLens && style != NavigationStyle.HYPER_OS_FLOATING,
        dispersionDefault = style == NavigationStyle.LIQUID_GLASS,
    )
}

@Composable
internal fun MaterialParameterPage(
    padding: PaddingValues,
    styleKey: String,
    material: NavigationMaterial,
    defaults: NavigationMaterial,
    onChange: ((NavigationMaterial) -> NavigationMaterial) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    preview: @Composable () -> Unit,
    note: String? = null,
    refraction: Boolean = false,
    lens: Boolean = false,
    highlight: Boolean = false,
    selection: Boolean = false,
    press: Boolean = false,
    dispersionDefault: Boolean = true,
) {
    var confirmReset by remember(styleKey) { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable(styleKey) { mutableStateOf(false) }

    LazyColumn(pageContentModifier(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "preview") {
            preview()
        }
        if (note != null) {
            item(key = "mochi_material_scope") {
                Text(
                    note,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                )
            }
        }
        item(key = "translucency") {
            SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                EditableSliderPreference(
                    title = tr("nav_material_translucency", "通透度"),
                    value = material.translucencyPosition(defaults).toFloat(),
                    valueText = null,
                    valueRange = 0f..100f,
                    steps = 99,
                    defaultValue = 50f,
                    editable = false,
                    onValueChange = { position ->
                        onChange { it.withTranslucencyPosition(position.roundToInt(), defaults) }
                    },
                    onValueChangeFinished = onSave,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(tr("nav_material_most_transparent", "最通透"), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    Text(tr("nav_material_most_opaque", "最不透明"), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                }
                EditableSliderPreference(
                    title = tr("nav_material_shadow_strength", "阴影强度"),
                    value = material.shadowStrengthPosition().toFloat(),
                    valueText = null,
                    valueRange = 0f..100f,
                    steps = 99,
                    defaultValue = defaults.shadowStrengthPosition().toFloat(),
                    editable = false,
                    onValueChange = { position ->
                        onChange { it.withShadowStrengthPosition(position.roundToInt()) }
                    },
                    onValueChangeFinished = onSave,
                )
                Preference(
                    title = tr("nav_material_advanced_default", "高级参数模式"),
                    onClick = { advancedExpanded = !advancedExpanded },
                )
            }
        }
        item(key = styleKey) {
            BlurAnimatedVisibility(advancedExpanded, label = "material-advanced-parameters") {
                Group(tr("nav_material_parameters", "参数调整")) {
                    MaterialPercent(tr("nav_material_blur", "模糊度"), material.blur, MAX_NAVIGATION_MATERIAL_BLUR, defaults.blur,
                        { onChange { value -> value.copy(blur = it) } }, onSave)
                    MaterialPercent(tr("nav_material_opacity", "背景不透明度"), material.opacity, MAX_NAVIGATION_MATERIAL_OPACITY, defaults.opacity,
                        { onChange { value -> value.copy(opacity = it) } }, onSave)
                    MaterialPercent(tr("nav_material_shadow_opacity", "阴影不透明度"), material.shadowOpacity, MAX_MATERIAL_SHADOW, defaults.shadowOpacity,
                        { onChange { value -> value.copy(shadowOpacity = it) } }, onSave)
                    MaterialPercent(tr("nav_material_shadow_radius", "阴影模糊半径"), material.shadowRadius, MAX_MATERIAL_SHADOW, defaults.shadowRadius,
                        { onChange { value -> value.copy(shadowRadius = it) } }, onSave)
                    MaterialPercent(tr("nav_material_shadow_offset", "阴影垂直偏移"), material.shadowOffset, MAX_MATERIAL_SHADOW, defaults.shadowOffset,
                        { onChange { value -> value.copy(shadowOffset = it) } }, onSave)
                    if (refraction) {
                        MaterialPercent(tr("nav_material_refraction", "折射强度"), material.refraction, 200, defaults.refraction,
                            { onChange { value -> value.copy(refraction = it) } }, onSave)
                    }
                    if (lens) {
                        MaterialPercent(tr("nav_material_thickness", "折射厚度"), material.thickness, 200, defaults.thickness,
                            { onChange { value -> value.copy(thickness = it) } }, onSave)
                    }
                    if (highlight) {
                        MaterialPercent(tr("nav_material_highlight", "高光强度"), material.highlight, 200, defaults.highlight,
                            { onChange { value -> value.copy(highlight = it) } }, onSave)
                    }
                    if (selection) {
                        MaterialPercent(tr("nav_material_selection", "选中胶囊不透明度"), material.selectionOpacity, 300, defaults.selectionOpacity,
                            { onChange { value -> value.copy(selectionOpacity = it) } }, onSave)
                    }
                    if (press) {
                        MaterialPercent(tr("nav_material_press", "按压折射增强"), material.pressBoost, 200, defaults.pressBoost,
                            { onChange { value -> value.copy(pressBoost = it) } }, onSave)
                    }
                    if (lens) {
                        SwitchPreference(tr("nav_material_dispersion", "色散"), checked = material.dispersion ?: dispersionDefault,
                            onCheckedChange = { checked ->
                                onChange { it.copy(dispersion = checked) }
                                onSave()
                            },
                        )
                    }
                    Preference(tr("nav_material_reset", "恢复默认参数")) { confirmReset = true }
                }
            }
        }
    }
    WindowDialog(confirmReset, title = tr("nav_material_reset", "恢复默认参数"),
        summary = tr("nav_material_reset_confirm", "确定恢复当前样式的默认材质参数吗？"),
        onDismissRequest = { confirmReset = false }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogButton({ confirmReset = false }, Modifier.weight(1f)) { Text(tr("cancel", "取消")) }
            GlassDialogButton({
                onReset()
                confirmReset = false
            }, Modifier.weight(1f)) { Text(tr("nav_material_reset", "恢复默认参数")) }
        }
    }
}

@Composable
private fun MaterialPercent(title: String, value: Int, max: Int, default: Int, change: (Int) -> Unit, save: () -> Unit) {
    EditableSliderPreference(title = title, value = value.toFloat(), valueText = tr("nav_material_percent", "%d%%").format(value),
        valueRange = 0f..max.toFloat(), steps = max - 1, defaultValue = default.toFloat(),
        onValueChange = { change(it.roundToInt()) }, onValueChangeFinished = save)
}

internal data class LocalCoverPreview(val song: Song, val image: ImageBitmap)

@Composable
internal fun rememberRandomLocalCover(model: AuraViewModel): LocalCoverPreview? {
    val context = LocalContext.current
    // Randomize once per visit, never when a slider changes. Retry missing artwork
    // with other local albums, using Coil's existing bounded decoding/cache pipeline.
    val candidates = remember(model.songs) {
        model.songs.asSequence().filter { !it.cloud && it.artwork.isNotBlank() }
            .toList().shuffled().distinctBy { it.artwork }.take(32)
    }
    val cover by produceState<LocalCoverPreview?>(null, candidates, context) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            val loader = SingletonImageLoader.get(context)
            for (song in candidates) {
                currentCoroutineContext().ensureActive()
                val result = loader.execute(ImageRequest.Builder(context).data(song.artwork).size(960).allowHardware(false).build())
                if (result is SuccessResult) return@withContext LocalCoverPreview(song, result.image.toBitmap().asImageBitmap())
            }
            null
        }
    }
    return cover
}

@Composable
private fun NavigationMaterialPreview(model: AuraViewModel, style: NavigationStyle, cover: LocalCoverPreview?) {
    val backdrop = rememberLayerBackdrop()
    val navigationBackdrop = if (style == NavigationStyle.HYPER_OS) rememberMiuixBackdropFromKyant(backdrop) else null
    val selected = remember { mutableIntStateOf(0) }
    var searchPressed by remember { mutableStateOf(false) }
    val surface = MiuixTheme.colorScheme.surfaceContainer
    SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().height(310.dp).clip(RoundedCornerShape(26.dp))) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(surface)) {
                val image = cover
                if (image != null) Image(image.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text(tr("nav_material_no_cover", "暂无可用的本地音乐封面"),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp), textAlign = TextAlign.Center,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (searchPressed) Text(tr("nav_material_search_preview", "搜索按钮已响应"),
                modifier = Modifier.align(Alignment.TopCenter).padding(16.dp).background(surface, RoundedCornerShape(12.dp)).padding(12.dp))
            if (cover != null) {
                val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                    PlayerNavigationGeometry.bottomSpacing + PlayerNavigationGeometry.barHeight + PlayerNavigationGeometry.miniGap
                MaterialMiniPlayerPreview(cover, backdrop, style.preferenceValue,
                    Modifier.align(Alignment.BottomCenter).offset(y = -model.settings.value.navigationOffsetDp.dp)
                        .padding(bottom = bottom).padding(horizontal = PlayerNavigationGeometry.outerInset),
                    navigationBackdrop = navigationBackdrop,
                )
            }
            AuraBottomBar(selected, model, backdrop, Modifier.align(Alignment.BottomCenter),
                secondaryProgress = 0f,
                onSearch = { searchPressed = !searchPressed }, navigationStyle = style.preferenceValue,
                miuixBackdrop = navigationBackdrop)
        }
    }
}

@Composable
private fun MaterialMiniPlayerPreview(
    cover: LocalCoverPreview,
    backdrop: com.kyant.backdrop.Backdrop,
    style: String,
    modifier: Modifier,
    navigationBackdrop: MiuixBackdrop?,
) {
    val color = if (MiuixTheme.colorScheme.surface.luminance() < .5f) Color.White else Color.Black
    val shape = RoundedCornerShape(PlayerNavigationGeometry.miniHeight / 2)
    BoxWithConstraints(modifier.fillMaxWidth().height(PlayerNavigationGeometry.miniHeight)) {
        val glassBackdrop = if (style == NavigationStyle.LIQUID_GLASS.preferenceValue &&
            usesMochiGlass(followAppGlassMaterial = false)
        ) {
            NavigationBlurredBackdrop(
                backdrop, rememberModuleNavigationMaterial(style).blur, maxWidth, maxHeight, Modifier.matchParentSize(),
            )
        } else backdrop
        Row(
            Modifier.fillMaxSize().miniPlayerMaterial(glassBackdrop, style, shape, navigationBackdrop = navigationBackdrop)
                .clip(shape).padding(start = 12.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(cover.image, null, Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(cover.song.title, color = color, fontSize = 14.sp, lineHeight = 17.5.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(cover.song.artist, color = color.copy(alpha = .8f), fontSize = 11.2.sp, lineHeight = 14.7.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Decorative controls: the preview never changes the real playback session.
            Spacer(Modifier.width(10.dp))
            for (icon in listOf(R.drawable.ic_player_play, R.drawable.ic_player_next)) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Image(painterResource(icon), null, Modifier.size(38.dp * .8f * .92f * .85f), colorFilter = ColorFilter.tint(color))
                }
                if (icon == R.drawable.ic_player_play) Spacer(Modifier.width(10.dp))
            }
        }
    }
}
