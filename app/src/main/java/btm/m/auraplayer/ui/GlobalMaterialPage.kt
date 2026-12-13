// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun GlobalMaterialPage(model: AuraViewModel, padding: PaddingValues) {
    val style = GlobalMaterialStyle.from(LocalAppGlassMaterial.current, LocalLiquidGlassVersion.current)
    val defaults = DefaultGlobalMaterialParameters
    val store = model.app.globalMaterial
    val cover = rememberRandomLocalCover(model)
    DisposableEffect(store) { onDispose { store.save() } }

    MaterialParameterPage(
        padding = padding,
        styleKey = style.key,
        material = globalMaterialParameters(),
        defaults = defaults,
        onChange = { store.update(style, it) },
        onSave = store::save,
        onReset = {
            store.update(style) { defaults }
            store.save()
        },
        preview = { GlobalMaterialPreview(cover) },
        refraction = style == GlobalMaterialStyle.LIQUID_26 || style == GlobalMaterialStyle.SOFT,
        lens = style == GlobalMaterialStyle.LIQUID_26,
        highlight = style != GlobalMaterialStyle.LIQUID_27 || LocalHdrControlPeakGain.current > 1f,
    )
}

@Composable
private fun GlobalMaterialPreview(cover: LocalCoverPreview?) {
    val backdrop = rememberLayerBackdrop()
    val shape = RoundedCornerShape(26.dp)
    val colors = MiuixTheme.colorScheme
    val textStyles = MiuixTheme.textStyles
    val surface = colors.surfaceContainer
    val glassBackdrop = backdrop.takeIf { LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported() }
    val search = MiuixIcons.Symbol.Search.toImageVector()
    val back = MiuixIcons.Symbol.ChevronBackward.toImageVector()

    Box(Modifier.fillMaxWidth().clip(shape)) {
        Box(Modifier.matchParentSize().layerBackdrop(backdrop).background(surface)) {
            if (cover != null) {
                Image(cover.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(colors.surface.copy(alpha = .72f)))
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AuraMochiTheme {
                CompositionLocalProvider(LocalToolbarBackdrop provides glassBackdrop) {
                    Row(
                        Modifier.fillMaxWidth().clearAndSetSemantics {},
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(46.dp).toolbarSurface(glassBackdrop, surface), contentAlignment = Alignment.Center) {
                            Icon(back, null, Modifier.size(22.dp), tint = colors.onSurface)
                        }
                        Row(
                            Modifier.toolbarSurface(glassBackdrop, surface),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (icon in listOf(search, AuraMoreHorizontalIcon)) {
                                Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                                    Icon(icon, null, Modifier.size(22.dp), tint = colors.onSurface)
                                }
                            }
                        }
                    }
                    NavigationAppSearchField(
                        query = "",
                        onQueryChange = {},
                        modifier = Modifier.clearAndSetSemantics {},
                        hint = tr("category_search_placeholder", "搜索歌曲、艺术家或专辑"),
                        floating = false,
                        enabled = false,
                        preview = true,
                    )
                    Row(
                        Modifier.fillMaxWidth().toolbarSurface(glassBackdrop, surface, panelCorners = shape.topStart)
                            .heightIn(min = 100.dp).padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (cover != null) {
                            Image(cover.image, null, Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    cover.song.title.ifBlank { tr("unknown_title", "未命名歌曲") },
                                    style = textStyles.title3.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    cover.song.artist.ifBlank { tr("global_material_unknown_artist", "未知艺术家") },
                                    style = textStyles.body2, color = colors.onSurfaceVariantSummary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            Text(
                                tr("nav_material_no_cover", "暂无可用的本地音乐封面"),
                                style = textStyles.body2, color = colors.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }
    }
}
