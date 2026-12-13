// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.HomeBackgroundStyle
import btm.m.auraplayer.data.HomeBannerTarget
import btm.m.auraplayer.data.HomeLibrary
import btm.m.auraplayer.data.LocalBannerStyle
import btm.m.auraplayer.data.MusicCollection
import btm.m.auraplayer.data.MusicDirectory
import btm.m.auraplayer.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import java.util.Calendar
import kotlin.random.Random

private const val TrackPreviewCount = 9

@Composable
internal fun rememberHomeLibrary(model: AuraViewModel): State<HomeLibrary> {
    val songs = model.songs
    val revision = model.history.revision
    return produceState(HomeLibrary(), model, songs, revision) {
        value = withContext(Dispatchers.IO) {
            val monthStart = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            HomeLibrary.from(
                songs = songs,
                favorites = model.history.favorites(),
                lastPlayed = songs.associate { it.key to model.history.recent(it) },
                counts = songs.associate { it.key to model.history.count(it) },
                addedCutoffSeconds = monthStart / 1000L,
                playedCutoffMillis = monthStart,
            )
        }
    }
}

@Composable
internal fun LocalHomePage(
    model: AuraViewModel,
    library: HomeLibrary,
    padding: PaddingValues,
    requestPermission: () -> Unit,
    immersiveTopPadding: Dp = 0.dp,
) {
    val songs = model.songs
    val settings = model.settings.value
    val bannerSource = settings.effectiveBannerTarget(HomeBannerTarget.LOCAL)
    val banner = settings.bannerConfig(bannerSource)
    val bannerStyle = banner.style
    val bannerConfig = banner.styleConfig()
    val immersive = immersiveTopPadding > 0.dp &&
        (bannerStyle == LocalBannerStyle.IMMERSIVE || bannerStyle == LocalBannerStyle.IMMERSIVE_GLASS)
    val pageMargin = LocalAuraLayout.current.pageMargin
    val inset = if (immersive) pageMargin else 0.dp
    val pullState = rememberImmersiveHomePullState(enabled = immersive)
    val bannerTheme = if (immersive && bannerConfig.backgroundStyle != HomeBackgroundStyle.DEFAULT) {
        rememberHomeBannerTheme(banner.imagePath).takeIf { it.isCustom }
    } else null
    val accent = bannerTheme?.accent ?: MiuixTheme.colorScheme.primary
    val profile = homeBannerProfile(model, bannerSource)
    val showProfile = profile.isVisible(bannerStyle)

    val history = LocalHomeShortcut("recent", tr("history", "最近播放"), "time", library.history)
    val added = LocalHomeShortcut("added", tr("last_added", "最近添加"), "add-circle", library.added)
    val mostPlayed = LocalHomeShortcut("most", tr("most_played", "最常播放"), "podium", library.mostPlayed)
    val favorites = LocalHomeShortcut("favorites", tr("favorites", "我的收藏"), "star", library.favorites)
    val rediscoverTitle = tr("local_home_rediscover", "重温与发现")
    val refreshTitle = tr("local_home_refresh_mix", "换一批歌曲")
    val shuffleTitle = tr("shuffle", "随机播放")
    val libraryTitle = tr("local_home_library", "本地歌库")
    val trackCount = if (songs.size == 1) tr("local_home_track_count_one", "%d 首歌曲") else
        tr("local_home_track_count", "%d 首歌曲")
    val recentAlbums = tr("recent_albums", "最近的专辑")
    val recentArtists = tr("recent_artists", "最近艺术家")
    val topAlbums = tr("top_albums", "热门专辑")
    val topArtists = tr("top_artists", "热门艺术家")

    val mixSeed = rememberSaveable { Random.nextInt() }
    var mixStart by rememberSaveable { mutableIntStateOf(0) }
    val mixedPool = remember(library.suggestionPool, mixSeed) {
        library.suggestionPool.shuffled(Random(mixSeed))
    }
    val mix = remember(mixedPool, mixStart) {
        List(minOf(mixedPool.size, TrackPreviewCount)) { index ->
            mixedPool[(mixStart + index) % mixedPool.size]
        }
    }
    val covers = remember(songs, library.added) {
        (library.added.asSequence() + songs.asSequence())
            .map { it.artwork }.filter { it.isNotBlank() }.distinct().take(2).toList()
    }
    val openTracks: (LocalHomeShortcut) -> Unit = { shortcut ->
        model.openCollection(MusicCollection(
            shortcut.key, shortcut.title, "", shortcut.songs, shortcut.songs.firstOrNull()?.artwork.orEmpty(),
        ))
    }

    LazyColumn(
        modifier = pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(22.dp),
        overscrollEffect = pullState?.overscrollEffect ?: rememberOverscrollEffect(),
    ) {
        if (showProfile) item("profile") {
            HomeProfileHeader(
                avatarUri = profile.avatar,
                displayName = profile.name,
                signature = profile.signature,
                bannerStyle = bannerStyle,
                bannerUri = banner.imagePath,
                styleConfig = bannerConfig,
                motionPlayMode = banner.motionPlayMode,
                immersiveTopPadding = immersiveTopPadding,
                pageMargin = pageMargin,
                pullState = pullState,
            )
        }
        if (!model.hasPermission) item("permission") {
            Box(Modifier.padding(horizontal = inset)) { PermissionCard(requestPermission) }
        }
        if (songs.isNotEmpty()) {
            item("library") {
                val spotlight = @Composable {
                    LocalLibrarySpotlight(libraryTitle, trackCount.format(songs.size), shuffleTitle, covers, bannerTheme) {
                        model.play(songs, shuffle = true)
                    }
                }
                val shortcuts = @Composable {
                    LocalHomeShortcuts(listOf(history, added, mostPlayed, favorites), accent, openTracks)
                }
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset).padding(top = if (showProfile) 0.dp else 4.dp)) {
                    if (maxWidth >= 640.dp && LocalDensity.current.fontScale < 1.5f) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { spotlight() }
                            Box(Modifier.weight(0.62f)) { shortcuts() }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            spotlight()
                            shortcuts()
                        }
                    }
                }
            }
            localTrackPreview(history, model, inset, accent, openTracks)
            if (mix.isNotEmpty()) item("rediscover") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { HomeSectionHeader(rediscoverTitle) }
                        if (mixedPool.size > 1) {
                            // This row is captured by the toolbar backdrop, so don't sample it from here.
                            IconButton(
                                onClick = {
                                    val step = if (mixedPool.size > TrackPreviewCount) TrackPreviewCount else 1
                                    mixStart = (mixStart + step) % mixedPool.size
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Image(MiuixIcons.Symbol.Refresh.toImageVector(), refreshTitle, Modifier.size(22.dp),
                                    colorFilter = ColorFilter.tint(accent))
                            }
                        }
                    }
                    key(mixStart) {
                        PopularSongStrip(mix, model, inset, accent = accent, subtitle = { it.artist },
                            rowsPerColumn = 3, columnMajor = true) { model.play(mix, it) }
                    }
                }
            }
            localTrackPreview(added, model, inset, accent, openTracks)
            localTrackPreview(favorites, model, inset, accent, openTracks)
            localCollectionShelf("recent_albums", recentAlbums, library.recentAlbums, false, model, inset, accent)
            localCollectionShelf("recent_artists", recentArtists, library.recentArtists, true, model, inset, accent)
            localCollectionShelf("top_albums", topAlbums, library.topAlbums, false, model, inset, accent)
            localCollectionShelf("top_artists", topArtists, library.topArtists, true, model, inset, accent)
        }
        if (model.scanning) item("scanning") {
            Text(tr("scanning", "正在扫描…"), Modifier.padding(horizontal = inset), style = MiuixTheme.textStyles.body2)
        } else if (model.hasPermission && songs.isEmpty()) item("empty") {
            EmptyState(
                tr("empty_library", "音乐库还是空的"),
                tr("empty_library_summary", "将音乐放入手机后再扫描音乐库"),
                tr("rescan", "重新扫描"),
            ) { model.refreshLibrary() }
        }
    }
}

private data class LocalHomeShortcut(val key: String, val title: String, val icon: String, val songs: List<Song>)

@Composable
private fun LocalLibrarySpotlight(
    title: String,
    count: String,
    shuffle: String,
    covers: List<String>,
    bannerTheme: HomeBannerTheme?,
    onShuffle: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val fill = bannerTheme?.cardContainer ?: lerp(colors.surfaceContainer, colors.primaryContainer, 0.55f)
    val actionFill = bannerTheme?.accent ?: colors.primary
    val actionInk = bannerTheme?.onAccent ?: colors.onPrimary
    SeamlessCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(18.dp),
        colors = CardDefaults.defaultColors(color = fill),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val showArt = maxWidth >= 210.dp && LocalDensity.current.fontScale < 1.5f
            val artWidth = (maxWidth * 0.42f).coerceIn(76.dp, 156.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, style = MiuixTheme.textStyles.title2,
                        color = colors.onSurface, fontWeight = FontWeight.Bold)
                    Text(count, Modifier.padding(top = 3.dp), style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary)
                    Row(
                        modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp).clip(CircleShape)
                            .background(actionFill).clickable(role = Role.Button, onClick = onShuffle)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MochiIonicon("shuffle", tint = actionInk, size = 18.dp)
                        Text(shuffle, color = actionInk, style = MiuixTheme.textStyles.button, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (showArt) {
                    Box(Modifier.width(artWidth).aspectRatio(1.14f)) {
                        if (covers.size == 2) {
                            Artwork(covers[1], Modifier.align(Alignment.CenterEnd).size(artWidth * 0.65f).rotate(12f),
                                cornerRadius = 12.dp, adaptIrregular = false, useLocalThumbnail = true)
                        }
                        Artwork(
                            covers.firstOrNull().orEmpty(),
                            Modifier.align(if (covers.size == 2) Alignment.CenterStart else Alignment.Center)
                                .size(artWidth * 0.77f).rotate(if (covers.size == 2) -7f else 0f),
                            cornerRadius = 14.dp,
                            adaptIrregular = false,
                            useLocalThumbnail = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalHomeShortcuts(
    shortcuts: List<LocalHomeShortcut>,
    accent: Color,
    onOpen: (LocalHomeShortcut) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 294.dp || LocalDensity.current.fontScale >= 1.5f) 2 else 4
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shortcuts.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { shortcut ->
                        Column(
                            modifier = Modifier.weight(1f).clip(SmoothRoundedCornerShape(16.dp))
                                .clickable(role = Role.Button) { onOpen(shortcut) }.padding(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(44.dp).background(colors.surfaceContainer, CircleShape), Alignment.Center) {
                                MochiIonicon(shortcut.icon, style = MochiIconStyle.Filled, tint = accent, size = 21.dp)
                            }
                            Text(shortcut.title, color = colors.onSurface, style = MiuixTheme.textStyles.body2,
                                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.localTrackPreview(
    shortcut: LocalHomeShortcut,
    model: AuraViewModel,
    inset: Dp,
    accent: Color,
    onOpen: (LocalHomeShortcut) -> Unit,
) {
    if (shortcut.songs.isEmpty()) return
    item("tracks_${shortcut.key}") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LocalHomeLinkHeading(shortcut.title, inset, accent) { onOpen(shortcut) }
            val preview = remember(shortcut.songs) { shortcut.songs.take(TrackPreviewCount) }
            PopularSongStrip(preview, model, inset, accent = accent, subtitle = { it.artist },
                rowsPerColumn = 3, columnMajor = true) { model.play(shortcut.songs, it) }
        }
    }
}

private fun LazyListScope.localCollectionShelf(
    key: String,
    title: String,
    collections: List<MusicCollection>,
    artists: Boolean,
    model: AuraViewModel,
    inset: Dp,
    accent: Color,
) {
    if (collections.isEmpty()) return
    item(key) {
        val tileWidth = LocalAuraLayout.current.homeTileWidth
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LocalHomeLinkHeading(title, inset, accent) { model.openDirectory(MusicDirectory(title, collections, artists)) }
            LazyRow(contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(collections, key = { it.key }) { collection ->
                    LocalCollectionTile(collection, artists, Modifier.width(tileWidth)) { model.openCollection(collection) }
                }
            }
        }
    }
}

@Composable
private fun LocalHomeLinkHeading(title: String, inset: Dp, accent: Color, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = inset)) {
        HomeSectionHeader(title, arrow = true, accentOverride = accent, onClick = onClick)
    }
}

@Composable
private fun LocalCollectionTile(collection: MusicCollection, artists: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(SmoothRoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        Artwork(collection.artwork, Modifier.fillMaxWidth().aspectRatio(1f), cornerRadius = 14.dp)
        Text(
            collection.title,
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Medium,
            textAlign = if (artists) TextAlign.Center else TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DirectoryPage(model: AuraViewModel, padding: PaddingValues) {
    val directory = model.directory ?: return
    LazyVerticalGrid(
        columns = GridCells.Fixed(LocalAuraLayout.current.gridColumns),
        modifier = pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(directory.collections, key = { it.key }) { collection ->
            LocalCollectionTile(collection, directory.artists, Modifier.fillMaxWidth()) { model.openCollection(collection) }
        }
    }
}
