// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.UiScalePreset
import btm.m.auraplayer.lyrics.DEFAULT_LYRIC_READER_BACKGROUND_COLOR
import btm.m.auraplayer.lyrics.LyricLine
import btm.m.auraplayer.lyrics.LyricReaderBackgroundColorMode
import btm.m.auraplayer.lyrics.LyricReaderBackgroundStyle
import btm.m.auraplayer.lyrics.LyricReaderPreferences
import btm.m.auraplayer.lyrics.LyricSize
import btm.m.auraplayer.playback.LyricTranslationSource
import btm.m.auraplayer.playback.NowPlayingConfig
import btm.m.auraplayer.playback.PlayerTheme
import btm.m.auraplayer.ui.player.PlayerThemeBackground
import btm.m.auraplayer.ui.player.lyricSizeLabel
import btm.m.auraplayer.ui.player.rememberPlayerMonetPalette
import btm.m.auraplayer.ui.player.rememberSmoothArtworkColorSeed
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.EditSubtitle
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.icons.MochiIonicon

internal fun lyricReaderRoute(song: Song): String = "lyrics:" + android.net.Uri.encode(song.key)

internal fun LyricReaderPreferences.fixedBackgroundColor(): Color? {
    if (backgroundStyle != LyricReaderBackgroundStyle.COLOR) return null
    return when (backgroundColorMode) {
        LyricReaderBackgroundColorMode.DEFAULT -> Color(DEFAULT_LYRIC_READER_BACKGROUND_COLOR)
        LyricReaderBackgroundColorMode.FOLLOW_COVER -> null
        LyricReaderBackgroundColorMode.CUSTOM -> Color(backgroundColor)
    }
}

internal fun Color.lyricReaderInk(): Color = if (luminance() > .179f) Color.Black else Color.White

@Composable
internal fun LyricReaderPage(model: AuraViewModel, key: String, back: () -> Unit, isActive: Boolean) {
    val preferences = model.lyricReaderPreferences
    val style = preferences.backgroundStyle
    val song = model.songForLyrics(android.net.Uri.decode(key))
    val solidColor = if (style == LyricReaderBackgroundStyle.COLOR &&
        preferences.backgroundColorMode == LyricReaderBackgroundColorMode.FOLLOW_COVER
    ) {
        val seed = rememberSmoothArtworkColorSeed(
            artwork = song?.artwork.orEmpty(),
            useOklab = preferences.useOklabCoverColor ?: model.settings.value.isOklabColor,
            fallbackSeed = DEFAULT_LYRIC_READER_BACKGROUND_COLOR,
        )
        val isDark = MiuixTheme.colorScheme.surface.luminance() < .5f
        // Keep the cover hue while matching the app's light or dark system-bar appearance.
        remember(seed, isDark) { Color(monetCorePalettes(seed).primary.tone(if (isDark) 20 else 85)) }
    } else {
        preferences.fixedBackgroundColor()
    }
    if (solidColor != null) {
        val dark = solidColor.lyricReaderInk() == Color.White
        ProvideAuraAppTheme(
            settings = model.settings.value.copy(
                theme = if (dark) "dark" else "light",
                color = "custom",
                customColor = solidColor.toArgb(),
                uiScalePreset = UiScalePreset.PERCENT_100,
            ),
            textStyles = MiuixTheme.textStyles,
        ) {
            LyricReaderContent(model, song, back, style, solidColor, isActive)
        }
    } else {
        LyricReaderContent(model, song, back, style, null, isActive)
    }
}

@Composable
private fun LyricReaderContent(
    model: AuraViewModel,
    song: Song?,
    back: () -> Unit,
    backgroundStyle: LyricReaderBackgroundStyle,
    solidColor: Color?,
    isActive: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    val solidInk = solidColor?.lyricReaderInk()
    val titleColor = solidInk ?: colors.onSurface
    val supportingColor = solidInk ?: colors.onSurfaceVariantSummary
    val useAurora = backgroundStyle == LyricReaderBackgroundStyle.AURORA ||
        backgroundStyle == LyricReaderBackgroundStyle.AURORA_BLUR
    val artwork = song?.artwork.orEmpty()
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    val pageBackground: (@Composable BoxScope.() -> Unit)? = when {
        solidColor != null -> ({ Box(Modifier.matchParentSize().background(solidColor)) })
        advancedMaterial && useAurora && song != null -> ({
            LyricReaderAuroraBackground(
                artwork = artwork,
                blurArtwork = backgroundStyle == LyricReaderBackgroundStyle.AURORA_BLUR,
                animate = isActive,
                modifier = Modifier.matchParentSize(),
            )
        })
        advancedMaterial && backgroundStyle == LyricReaderBackgroundStyle.BLUR && artwork.isNotBlank() -> ({
            LyricReaderBlurredCover(artwork, Modifier.matchParentSize())
        })
        else -> null
    }
    if (song == null) {
        AppPage(
            tr("lyrics", "歌词"), back, pageBackground = pageBackground,
            useLegacyTopBarBackdrop = false, topBarTint = solidColor,
        ) { padding, _ ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(tr("lyrics_empty", "暂无歌词"), color = supportingColor)
            }
        }
        return
    }
    val prefs = model.lyricReaderPreferences
    var size by remember(song.key) { mutableStateOf(prefs.size) }
    var showTranslation by remember(song.key) { mutableStateOf(prefs.showTranslation ?: model.showTranslation) }
    var showPronunciation by remember(song.key) { mutableStateOf(prefs.showPronunciation ?: model.showPronunciation) }
    var source by remember(song.key) { mutableStateOf(prefs.translationSource ?: model.lyricTranslationSource) }
    var resolved by remember(song.key) { mutableStateOf<btm.m.auraplayer.lyrics.ResolvedLyrics?>(null) }
    var loading by remember(song.key) { mutableStateOf(true) }
    LaunchedEffect(song.key) {
        try {
            model.app.lyricsRepository.resolveLyrics(song).collect { resolved = it }
        } finally {
            loading = false
        }
    }
    val lines = resolved?.select(source).orEmpty()
    val fontScale = size.scale / LyricSize.REGULAR.scale
    AppPage(
        title = tr("lyrics", "歌词"), onBack = back, showLargeTitle = true,
        pageBackground = pageBackground,
        useLegacyTopBarBackdrop = useAurora && pageBackground != null,
        rasterizeBackdropContent = backgroundStyle == LyricReaderBackgroundStyle.BLUR && pageBackground != null,
        topBarTint = solidColor,
        actions = {
            MochiToolbarMenu(
                description = tr("lyrics_options", "歌词选项"),
                triggerIcon = { tint -> MochiIonicon("menu", tint = tint, size = 22.dp) },
                actions = listOf(
                    ToolbarMenuItem(
                        label = tr("show_translation", "显示翻译"),
                        checked = showTranslation,
                        closeOnClick = false,
                    ) {
                        showTranslation = !showTranslation
                        prefs.showTranslation = showTranslation
                    },
                    ToolbarMenuItem(
                        label = tr("show_pronunciation", "显示发音"),
                        checked = showPronunciation,
                        closeOnClick = false,
                    ) {
                        showPronunciation = !showPronunciation
                        prefs.showPronunciation = showPronunciation
                    },
                ),
                selections = buildList {
                    add(ToolbarMenuSelection(
                        label = tr("lyrics_size", "歌词大小"),
                        icon = MiuixIcons.Symbol.EditSubtitle.toImageVector(),
                        options = LyricSize.entries.map { option ->
                            val label = if (option == LyricSize.REGULAR) tr("lyric_reader_size_regular", "正常")
                            else lyricSizeLabel(option)
                            ToolbarMenuItem(label) {
                                size = option
                                prefs.size = option
                            }
                        },
                        selectedIndex = size.ordinal,
                    ))
                    if (resolved?.hasDualTranslationSources == true) {
                        add(ToolbarMenuSelection(
                            label = tr("translation_source", "翻译来源"),
                            icon = MiuixIcons.Symbol.Sort1.toImageVector(),
                            options = listOf(
                                ToolbarMenuItem(tr("translation_source_llm", "大模型翻译")) {
                                    source = LyricTranslationSource.LLM
                                    prefs.translationSource = source
                                },
                                ToolbarMenuItem(tr("translation_source_network", "网络检索")) {
                                    source = LyricTranslationSource.NETWORK
                                    prefs.translationSource = source
                                },
                            ),
                            selectedIndex = if (source == LyricTranslationSource.LLM) 0 else 1,
                        ))
                    }
                },
            )
        },
    ) { padding, scroll ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item("song_header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.artwork, Modifier.size(72.dp), cornerRadius = 20.dp)
                    Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(song.title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = titleColor)
                        Text(song.artist, fontSize = 14.sp, color = supportingColor)
                    }
                }
            }
            if (loading && resolved == null) item("loading") { Text(tr("lyrics_loading", "正在获取歌词…"), color = supportingColor) }
            else if (lines.isEmpty()) item("empty") { Text(tr("lyrics_empty", "暂无歌词"), color = supportingColor) }
            else itemsIndexed(lines, key = { index, line -> "${line.start}-$index" }) { _, line ->
                LyricReaderLine(line, showTranslation, showPronunciation, fontScale, solidInk)
            }
        }
    }
}

@Composable
private fun LyricReaderAuroraBackground(
    artwork: String,
    blurArtwork: Boolean,
    animate: Boolean,
    modifier: Modifier,
) {
    val theme = if (blurArtwork) PlayerTheme.AURORA_BLUR else PlayerTheme.AURORA
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < .5f
    Box(modifier) {
        PlayerThemeBackground(
            artwork = artwork,
            palette = rememberPlayerMonetPalette(artwork),
            config = remember(theme) { NowPlayingConfig(theme = theme) },
            compactProgress = 0f,
            animate = animate,
            modifier = Modifier.matchParentSize(),
            isDark = isDark,
        )
        Box(Modifier.matchParentSize().background(colors.surface.copy(alpha = .35f)))
    }
}

@Composable
private fun LyricReaderBlurredCover(artwork: String, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(context, artwork) {
        ImageRequest.Builder(context).data(artwork).size(512).build()
    }
    val surface = MiuixTheme.colorScheme.surface
    Box(modifier.background(surface)) {
        AsyncImage(
            model = request,
            contentDescription = null,
            modifier = Modifier.matchParentSize()
                .graphicsLayer { scaleX = 1.22f; scaleY = 1.22f }
                .blur(48.dp),
            contentScale = ContentScale.Crop,
        )
        Box(Modifier.matchParentSize().background(surface.copy(alpha = .72f)))
    }
}

@Composable
private fun LyricReaderLine(line: LyricLine, translation: Boolean, pronunciation: Boolean, fontScale: Float, solidInk: Color?) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            line.text,
            fontSize = (19 * fontScale).sp,
            lineHeight = (27 * fontScale).sp,
            fontWeight = FontWeight.Medium,
            color = solidInk ?: colors.onSurface,
        )
        if (pronunciation && !line.roma.isNullOrBlank()) {
            Text(line.roma, fontSize = (14 * fontScale).sp, lineHeight = (20 * fontScale).sp, color = solidInk ?: colors.primary)
        }
        if (translation && !line.translation.isNullOrBlank()) {
            Text(line.translation, fontSize = (15 * fontScale).sp, lineHeight = (21 * fontScale).sp, color = solidInk ?: colors.onSurfaceVariantSummary)
        }
    }
}
