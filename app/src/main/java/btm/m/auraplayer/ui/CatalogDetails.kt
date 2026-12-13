package btm.m.auraplayer.ui

import ui.feice.mochi.basic.MochiActivityIndicator
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.*
import btm.m.auraplayer.playback.NowPlayingConfig
import btm.m.auraplayer.ui.player.AnimatedMotionCoverVideo
import btm.m.auraplayer.ui.player.CatalogNowPlayingBackground
import btm.m.auraplayer.ui.player.rememberCatalogPlayerThemeTokens
import btm.m.auraplayer.ui.player.rememberPlayerMonetPalette
import btm.m.auraplayer.ui.player.LocalSongActions
import btm.m.auraplayer.ui.player.SongActionRequest
import btm.m.auraplayer.ui.player.findCachedArtworkMemoryEntry
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import kotlinx.coroutines.launch
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val ArtistTopSongMinCardWidthDp = 220

internal fun artistTopSongCardWidth(viewportWidth: Dp, margin: Dp, columnCount: Int): Dp {
    val contentWidth = (viewportWidth - margin * 2).coerceAtLeast(ArtistTopSongMinCardWidthDp.dp)
    if (columnCount <= 1) return contentWidth
    return if (viewportWidth >= 600.dp) {
        ((contentWidth - 12.dp) / 2f).coerceIn(280.dp, 460.dp)
    } else {
        (contentWidth - 20.dp).coerceAtLeast(ArtistTopSongMinCardWidthDp.dp)
    }
}

internal fun formatArtistSongAlbumYear(song: Song): String =
    listOf(song.album, song.year.takeIf { it > 0 }?.toString().orEmpty())
        .filter { it.isNotBlank() }
        .joinToString(" · ")

@Composable
internal fun PopularSongStrip(
    songs: List<Song>,
    model: AuraViewModel,
    margin: Dp = 0.dp,
    foreground: Color = MiuixTheme.colorScheme.onSurface,
    muted: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    accent: Color = MiuixTheme.colorScheme.primary,
    subtitle: (Song) -> String = ::formatArtistSongAlbumYear,
    scrollState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    rowsPerColumn: Int = 5,
    columnMajor: Boolean = false,
    onPlay: (Int) -> Unit,
) {
    if (songs.isEmpty()) return
    val openSongActions = LocalSongActions.current
    val backdrop = LocalToolbarBackdrop.current
    val safeRows = rowsPerColumn.coerceAtLeast(1)
    val columnCount = if (columnMajor) {
        (songs.size + safeRows - 1) / safeRows
    } else if (songs.size < safeRows) {
        1
    } else {
        maxOf(3, (songs.size + safeRows - 1) / safeRows)
    }
    val rowHeight = 48.dp * 1.35f * .92f * .93f
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = artistTopSongCardWidth(maxWidth, margin, columnCount)
        LazyRow(state = scrollState, contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(columnCount) { column ->
                Column(Modifier.width(cardWidth), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val indices: IntProgression = if (columnMajor) {
                        val start = column * safeRows
                        start until minOf(songs.size, start + safeRows)
                    } else {
                        column until songs.size step columnCount
                    }
                    for (index in indices) {
                        val song = songs[index]
                        val detail = subtitle(song)
                        val showVip = song.shouldShowVipBadge(model.settings.value)
                        Row(Modifier.fillMaxWidth().heightIn(min = rowHeight).clickable { onPlay(index) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Artwork(song.artwork, Modifier.size(40.dp * 1.35f * .88f * .93f), cornerRadius = ListArtworkCornerRadius)
                            Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
                                Text(song.title, color = if (model.current?.key == song.key) accent else foreground,
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (detail.isNotEmpty() || showVip) {
                                    Row(
                                        modifier = Modifier.padding(top = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (showVip) SongVipBadge(accent)
                                        if (detail.isNotEmpty()) Text(detail, color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            IconButton(onClick = { openSongActions(SongActionRequest(song, backdrop)) }, modifier = Modifier.size(44.dp)) {
                                Image(AuraMoreHorizontalIcon, tr("more", "更多"), Modifier.size(20.dp), colorFilter = ColorFilter.tint(muted))
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun MusicCollection.isCatalog() = key.startsWith("album:") || key.startsWith("artist:") || key.startsWith("cloud:album:") || key.startsWith("cloud:artist:")
internal fun MusicCollection.isArtist() = key.startsWith("artist:") || key.startsWith("cloud:artist:")

internal enum class ArtistContentMode {
    SONGS,
    ALBUMS,
    SINGLES_EPS,
}

internal fun isArtistSingleOrEp(album: CatalogAlbum): Boolean =
    classifyArtistRelease(album).category == ArtistReleaseCategory.SINGLE_OR_EP
private const val ArtistHeroHeightScale = 1.25f * .90f
private const val ArtistHeroTransitionScale = .35f * .85f / ArtistHeroHeightScale
internal val AlbumTrackRowHeight = 74.dp * .88f * .92f * .93f
internal val AlbumTrackRowVerticalPadding = (AlbumTrackRowHeight - 44.dp) / 2

internal fun resolveAlbumArtist(
    catalogArtist: String?,
    collectionSubtitle: String,
    tracks: List<Song>,
): String = catalogArtist?.trim()?.takeIf(String::isNotEmpty)
    ?: tracks.firstNotNullOfOrNull { it.albumArtist.trim().takeIf(String::isNotEmpty) }
    ?: collectionSubtitle.trim().takeIf(String::isNotEmpty)
    ?: tracks.firstOrNull()?.artist?.trim().orEmpty()

internal fun shouldShowAlbumTrackArtist(song: Song, resolvedAlbumArtist: String): Boolean {
    val trackArtist = song.artist.trim()
    if (trackArtist.isEmpty()) return false
    val albumArtist = song.albumArtist.trim().ifEmpty { resolvedAlbumArtist.trim() }
    if (albumArtist.isEmpty()) return false
    return !trackArtist.equals(albumArtist, ignoreCase = true)
}

internal fun formatAlbumTotalDuration(
    tracks: List<Song>,
    language: String = I18n.language,
    hourUnit: String = tr("hours", "小时"),
    minuteUnit: String = tr("minutes", "分钟"),
): String? {
    val totalMs = tracks.sumOf { it.duration.coerceAtLeast(0L) }
    if (totalMs <= 0L) return null
    val totalMinutes = ((totalMs + 30_000L) / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val joiner = if (language == "en") " " else ""
    return when {
        hours > 0L && minutes > 0L -> "$hours$joiner$hourUnit$joiner$minutes$joiner$minuteUnit"
        hours > 0L -> "$hours$joiner$hourUnit"
        else -> "$minutes$joiner$minuteUnit"
    }
}

internal fun formatAlbumReleaseSummary(dateLabel: String?, durationLabel: String?): String? =
    listOfNotNull(dateLabel?.takeIf(String::isNotBlank), durationLabel?.takeIf(String::isNotBlank))
        .takeIf { it.isNotEmpty() }
        ?.joinToString(", ")

internal fun formatAlbumReleaseRecordLabel(
    appleMusicEnabled: Boolean,
    appleMusicRecordLabel: String?,
    fallbackCompany: String?,
    recordLabelPrefix: String = tr("record_label", "发行公司"),
): String? {
    if (appleMusicEnabled) {
        val am = appleMusicRecordLabel?.trim()?.takeIf(String::isNotEmpty)
        if (am != null) return am
    }
    val fallback = fallbackCompany?.trim()?.takeIf(String::isNotEmpty) ?: return null
    return "$recordLabelPrefix: $fallback"
}

internal fun representativeAlbumMotionSong(
    collection: MusicCollection,
    tracks: List<Song>,
    albumArtist: String,
): Song? {
    val first = tracks.firstOrNull()
    val effectiveAlbum = first?.album?.trim()?.takeIf(String::isNotEmpty) ?: collection.title.trim()
    val effectiveArtist = albumArtist.trim()
        .ifEmpty { first?.albumArtist?.trim().orEmpty() }
        .ifEmpty { first?.artist?.trim().orEmpty() }
    if (effectiveAlbum.isEmpty() || effectiveArtist.isEmpty()) return null
    return first?.copy(
        album = effectiveAlbum,
        albumArtist = effectiveArtist,
    ) ?: Song(
        id = 0L,
        title = effectiveAlbum,
        artist = effectiveArtist,
        album = effectiveAlbum,
        albumId = 0L,
        artistId = 0L,
        uri = "",
        artwork = collection.artwork,
        albumArtist = effectiveArtist,
        cloud = collection.key.startsWith("cloud:"),
    )
}

internal fun shouldShowImmersiveAlbumHero(
    isArtist: Boolean,
    albumAnimatedCoverEnabled: Boolean,
    motionVideoPath: String?,
): Boolean = !isArtist && albumAnimatedCoverEnabled && !motionVideoPath.isNullOrBlank()

@Composable
internal fun rememberCatalogMotionCoverPath(
    collection: MusicCollection?,
    tracks: List<Song>,
    enabled: Boolean,
): String? {
    val context = LocalContext.current
    val isArtist = collection?.isArtist() == true
    val albumArtist = remember(collection?.key, collection?.subtitle, tracks) {
        if (collection == null) "" else resolveAlbumArtist(null, collection.subtitle, tracks)
    }
    val probeSong = remember(collection?.key, tracks, albumArtist, enabled) {
        if (collection == null || isArtist || !enabled) null
        else representativeAlbumMotionSong(collection, tracks, albumArtist)
    }
    var motionFile by remember(probeSong?.key, probeSong?.album, probeSong?.albumArtist, enabled) {
        mutableStateOf(
            if (enabled && probeSong != null) {
                AppleMusicMotionCoverManager.peekCachedFile(context, probeSong)
            } else {
                null
            },
        )
    }
    LaunchedEffect(probeSong?.key, probeSong?.album, probeSong?.albumArtist, enabled) {
        val target = probeSong
        if (!enabled || target == null) {
            motionFile = null
            return@LaunchedEffect
        }
        val cached = AppleMusicMotionCoverManager.peekCachedFile(context, target)
        if (cached != null) {
            motionFile = cached
            return@LaunchedEffect
        }
        if (btm.m.auraplayer.playback.PlaybackPreferences(context).wifiOnlyMotionCover &&
            btm.m.auraplayer.data.NetworkTrafficPolicy.isMetered(context)
        ) {
            motionFile = null
            return@LaunchedEffect
        }
        motionFile = null
        motionFile = AppleMusicMotionCoverManager.resolve(
            context = context,
            song = target,
            activePlayingPath = motionFile?.absolutePath,
        )
    }
    return if (enabled && !isArtist) {
        motionFile?.takeIf { it.isFile && it.length() > 0L }?.absolutePath
    } else {
        null
    }
}

@Composable
internal fun rememberCatalogArtistMedia(
    collection: MusicCollection?,
    needLogo: Boolean,
    needArtwork: Boolean,
    needMotionVideo: Boolean,
): ResolvedArtistMedia {
    val context = LocalContext.current
    val isArtist = collection?.isArtist() == true
    val artistName = collection?.title.orEmpty()
    val initialMotion = remember(isArtist, artistName, needMotionVideo) {
        if (isArtist && needMotionVideo && artistName.isNotBlank()) {
            AppleMusicArtistLogoManager.peekCachedArtistMotionPath(context, artistName)
        } else {
            null
        }
    }
    var media by remember(isArtist, collection?.key, artistName, needLogo, needArtwork, needMotionVideo) {
        mutableStateOf(ResolvedArtistMedia(motionVideoPath = initialMotion))
    }
    LaunchedEffect(isArtist, collection?.key, artistName, needLogo, needArtwork, needMotionVideo) {
        if (!isArtist || artistName.isBlank() || (!needLogo && !needArtwork && !needMotionVideo)) {
            media = ResolvedArtistMedia()
            return@LaunchedEffect
        }
        val wifiOnlyBlocked = btm.m.auraplayer.playback.PlaybackPreferences(context).wifiOnlyMotionCover &&
            btm.m.auraplayer.data.NetworkTrafficPolicy.isMetered(context)
        val effectiveNeedMotion = needMotionVideo && (!wifiOnlyBlocked || initialMotion != null)
        if (wifiOnlyBlocked && !needLogo && !needArtwork && initialMotion == null) {
            media = ResolvedArtistMedia()
            return@LaunchedEffect
        }
        val activePath = media.motionVideoPath ?: initialMotion
        media = AppleMusicArtistLogoManager.resolveArtistMedia(
            context = context,
            artistName = artistName,
            needLogo = needLogo,
            needArtwork = needArtwork,
            needMotionVideo = effectiveNeedMotion,
            activePlayingVideoPath = activePath,
        )
    }
    return media
}

@Composable
internal fun rememberCatalogAlbumRecordLabel(
    collection: MusicCollection?,
    tracks: List<Song>,
    catalogArtist: String?,
    cloudLoading: Boolean,
    enabled: Boolean,
): String? {
    val context = LocalContext.current
    val isArtist = collection?.isArtist() == true
    val albumTitle = remember(collection?.key, collection?.title, tracks) {
        collection?.title?.trim()?.takeIf(String::isNotEmpty)
            ?: tracks.firstOrNull()?.album?.trim().orEmpty()
    }
    val albumArtist = remember(collection?.key, collection?.subtitle, catalogArtist, tracks) {
        if (collection == null) "" else resolveAlbumArtist(catalogArtist, collection.subtitle, tracks)
    }
    var label by remember(collection?.key, albumTitle, albumArtist, enabled) {
        mutableStateOf(
            if (enabled && collection != null && !isArtist && albumTitle.isNotBlank() && albumArtist.isNotBlank()) {
                AppleMusicAlbumLabelManager.peekCachedRecordLabel(context, albumTitle, albumArtist)
            } else {
                null
            },
        )
    }
    LaunchedEffect(collection?.key, albumTitle, albumArtist, tracks.size, cloudLoading, enabled) {
        if (!enabled || collection == null || isArtist || albumTitle.isBlank() || albumArtist.isBlank()) {
            label = null
            return@LaunchedEffect
        }
        val cached = AppleMusicAlbumLabelManager.peekCachedRecordLabel(context, albumTitle, albumArtist)
        if (cached != null) {
            label = cached
            return@LaunchedEffect
        }
        if (cloudLoading && tracks.isEmpty()) {
            return@LaunchedEffect
        }
        label = AppleMusicAlbumLabelManager.resolveAlbumRecordLabel(
            context = context,
            albumTitle = albumTitle,
            artistName = albumArtist,
            tracks = tracks,
        )
    }
    return if (enabled && !isArtist) label else null
}

@Composable
internal fun CatalogBackground(
    collection: MusicCollection?,
    modifier: Modifier = Modifier,
    nowPlayingConfig: NowPlayingConfig = NowPlayingConfig(),
    immersiveAlbum: Boolean = false,
) {
    collection ?: return
    val dark = MiuixTheme.colorScheme.surface.luminance() < .5f
    CatalogNowPlayingBackground(
        artwork = collection.artwork,
        config = nowPlayingConfig,
        fallbackDarkSurface = dark,
        forceHeroSurface = collection.isArtist() || immersiveAlbum,
        modifier = modifier,
    )
}

@Composable
internal fun AlbumInfoBackground(collection: MusicCollection, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colorStyle = LocalAuraColorStyle.current
    val palette = rememberPlayerMonetPalette(collection.artwork)
    val base = if (colorStyle.isOklab) {
        val seed = btm.m.auraplayer.ui.player.rememberPlayerArtworkColorSeed(collection.artwork, useOklab = true)
        remember(seed, colorStyle.palette) {
            OklabThemeEngine.generatePlayerAmbient(seed, isDark = true, paletteIndex = colorStyle.palette).surface
        }
    } else {
        Color(palette.secondary.tone(14))
    }
    if (!LocalAdvancedMaterialEnabled.current) {
        Box(modifier.background(base))
        return
    }
    val bgRequest = remember(collection.artwork, context) {
        if (collection.artwork.isBlank()) null
        else {
            val placeholderKey = findCachedArtworkMemoryEntry(SingletonImageLoader.get(context), collection.artwork)?.key
            ImageRequest.Builder(context)
                .data(collection.artwork)
                .size(512)
                .precision(Precision.INEXACT)
                .apply { if (placeholderKey != null) placeholderMemoryCacheKey(placeholderKey) }
                .build()
        }
    }
    Box(modifier.clipToBounds().background(base)) {
        if (bgRequest != null) AsyncImage(
            model = bgRequest,
            contentDescription = null,
            modifier = Modifier.matchParentSize()
                .graphicsLayer { scaleX = 1.15f; scaleY = 1.15f }
                .blur(48.dp),
            contentScale = ContentScale.Crop,
        )
        Box(Modifier.matchParentSize().background(base.copy(alpha = .72f)))
    }
}

@Composable
private fun AlbumHeroActions(
    tracks: List<Song>,
    destinationId: Long,
    isFavorite: Boolean,
    iconButtonFill: Color,
    foreground: Color,
    accent: Color,
    onAccent: Color,
    onInfo: () -> Unit,
    onFavorite: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    val enabled = tracks.isNotEmpty()
    val buttonSize = 37.dp
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                Modifier
                    .height(buttonSize)
                    .clip(RoundedCornerShape(999.dp))
                    .alpha(if (enabled) 1f else 0.45f)
                    .clickable(enabled = enabled, onClick = onPlay)
                    .background(accent)
                    .padding(horizontal = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painterResource(R.drawable.ic_player_play),
                        tr("play", "播放"),
                        Modifier.size(16.dp),
                        colorFilter = ColorFilter.tint(onAccent),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr("play", "播放"), color = onAccent)
                }
            }
            Box(
                Modifier
                    .size(buttonSize)
                    .clip(CircleShape)
                    .clickable(enabled = destinationId > 0, onClick = onInfo)
                    .background(iconButtonFill),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painterResource(R.drawable.ic_album_info),
                    tr("album_details", "专辑详情"),
                    Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(foreground),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                Modifier
                    .size(buttonSize)
                    .clip(CircleShape)
                    .clickable(onClick = onFavorite)
                    .background(iconButtonFill),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painterResource(if (isFavorite) R.drawable.ic_player_favorite_on else R.drawable.ic_player_favorite),
                    tr("favorite_album", "收藏专辑"),
                    Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(if (isFavorite) accent else foreground),
                )
            }
            Box(
                Modifier
                    .height(buttonSize)
                    .clip(RoundedCornerShape(999.dp))
                    .alpha(if (enabled) 1f else 0.45f)
                    .clickable(enabled = enabled, onClick = onShuffle)
                    .background(accent)
                    .padding(horizontal = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painterResource(R.drawable.ic_player_shuffle),
                        tr("shuffle", "随机播放"),
                        Modifier.size(16.dp),
                        colorFilter = ColorFilter.tint(onAccent),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr("shuffle", "随机播放"), color = onAccent)
                }
            }
        }
    }
}

@Composable
internal fun CatalogDetailPage(
    model: AuraViewModel,
    padding: PaddingValues,
    collection: MusicCollection,
    cloud: CloudPlaylistContent?,
    destinationId: Long = 0L,
    open: (String) -> Unit = {},
    nowPlayingConfig: NowPlayingConfig = NowPlayingConfig(),
    motionVideoPath: String? = null,
    artistLogoUrl: String? = null,
    artistMotionVideoPath: String? = null,
    appleMusicRecordLabel: String? = null,
) {
    val artist = collection.isArtist()
    val immersiveAlbum = shouldShowImmersiveAlbumHero(artist, nowPlayingConfig.albumAnimatedCover, motionVideoPath)
    val hasImmersiveHero = artist || immersiveAlbum
    val openSongActions = LocalSongActions.current
    val songActionsBackdrop = LocalToolbarBackdrop.current
    val tracks = cloud?.songs ?: collection.songs
    val info = cloud?.catalog
    val albumArtist = remember(info?.artist, collection.subtitle, tracks) {
        resolveAlbumArtist(info?.artist, collection.subtitle, tracks)
    }
    val systemDark = MiuixTheme.colorScheme.surface.luminance() < .5f
    val tokens = rememberCatalogPlayerThemeTokens(
        artwork = collection.artwork,
        config = nowPlayingConfig,
        fallbackDarkSurface = systemDark,
        forceHeroSurface = hasImmersiveHero,
    )
    val foreground = tokens.foreground
    val muted = tokens.muted
    val accent = tokens.accent
    val onAccent = tokens.onAccent
    val heroCardFill = tokens.cardFill
    val layout = LocalAuraLayout.current
    val margin = if (hasImmersiveHero) layout.pageMargin else (layout.width * .058f * 1.15f).dp
    val related = info?.albums ?: model.songs.filter { song -> tracks.any { it.artistId == song.artistId } }
        .groupBy { it.albumId }.values.map { album -> val first = album.first()
            CatalogAlbum(first.albumId, first.album, first.artwork, first.artistId, first.artist, count = album.size, tracks = album) }
        .filterNot { !artist && it.id == collection.key.substringAfterLast(':').toLongOrNull() }
    val context = LocalContext.current
    val favoritePrefs = remember { context.getSharedPreferences("aura.catalog.favorites", android.content.Context.MODE_PRIVATE) }
    val artistId = remember(collection.key) { collection.key.substringAfterLast(':').toLongOrNull() ?: 0L }
    val albumId = remember(collection.key, cloud?.playlist?.id) {
        cloud?.playlist?.id?.takeIf { it > 0L } ?: collection.key.substringAfterLast(':').toLongOrNull() ?: 0L
    }
    val isQqAlbum = remember(collection.key, cloud?.playlist?.provider, tracks) {
        cloud?.playlist?.provider == "qq" || collection.key.startsWith("cloud:album:qq:") || tracks.any { it.isQq }
    }
    val isCloudArtist = remember(collection.key) { collection.key.startsWith("cloud:artist:") }
    val canSyncArtistFollow = artist && isCloudArtist && !isQqAlbum && artistId > 0L && model.cloudEnabled && model.account != null
    val canSyncAlbumFavorite = !artist && !isQqAlbum && (cloud != null || collection.key.startsWith("cloud:album:")) &&
        albumId > 0L && model.cloudEnabled && model.account != null
    LaunchedEffect(canSyncAlbumFavorite, collection.key, albumId, model.account?.userId) {
        if (canSyncAlbumFavorite) {
            model.refreshAlbumFavorite(collection.key, albumId, isQqAlbum)
        }
    }
    val remoteFollowed = if (canSyncArtistFollow) model.isArtistFollowed(artistId) else null
    var artistFavorite by remember(collection.key) {
        mutableStateOf(remoteFollowed ?: favoritePrefs.getBoolean(collection.key, false))
    }
    LaunchedEffect(canSyncArtistFollow, artistId, model.account?.userId) {
        if (canSyncArtistFollow) {
            model.refreshArtistFollowed(artistId)?.let { followed ->
                artistFavorite = followed
                favoritePrefs.edit().putBoolean(collection.key, followed).apply()
            }
        }
    }
    LaunchedEffect(remoteFollowed) {
        if (remoteFollowed != null && remoteFollowed != artistFavorite) {
            artistFavorite = remoteFollowed
            favoritePrefs.edit().putBoolean(collection.key, remoteFollowed).apply()
        }
    }
    fun openAlbum(album: CatalogAlbum) { model.openCatalogAlbum(album, cloud = collection.key.startsWith("cloud:")) }
    LazyColumn(pageContentModifier(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(0.dp)) {
        if (artist) item("hero") {
            val heroHeight = (LocalAuraLayout.current.width.dp / .95f).coerceIn(360.dp, 500.dp) * ArtistHeroHeightScale
            Box(Modifier.fillMaxWidth().height(heroHeight)) {
                val heroBackdrop = rememberMiuixLayerBackdrop { drawContent() }
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.Black,
                                    .58f to Color.Black,
                                    .86f to Color.Black.copy(alpha = .36f),
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    Box(Modifier.matchParentSize().miuixLayerBackdrop(heroBackdrop)) {
                        if (collection.artwork.isNotBlank()) AsyncImage(collection.artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (nowPlayingConfig.artistAnimatedCover && !artistMotionVideoPath.isNullOrBlank()) {
                            AnimatedMotionCoverVideo(
                                videoPath = artistMotionVideoPath,
                                playing = true,
                                visibleAlpha = 1f,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    // Keep the upper hero crisp; apply MIUIX bottom progressive blur + NowPlaying gradient mix.
                    if (LocalAdvancedMaterialEnabled.current) {
                        Box(Modifier.matchParentSize()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .progressiveTextureBlur(
                                backdrop = heroBackdrop,
                                shape = RectangleShape,
                                blurRadius = 3.8f,
                                gradient = ProgressiveBlur.Bottom,
                            ).drawWithContent {
                                drawContent()
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        .52f to Color.Transparent,
                                        .92f to Color.White,
                                        1f to Color.White,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            })
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    .46f to Color.Transparent,
                                    .72f to tokens.heroMixTint.copy(alpha = .34f),
                                    .96f to tokens.surface.copy(alpha = .74f),
                                    1f to tokens.surface.copy(alpha = .92f),
                                ),
                            ),
                    )
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = margin, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val effectiveLogoUrl = if (nowPlayingConfig.artistWordmarkLogo) artistLogoUrl else null
                    var logoLoaded by remember(effectiveLogoUrl) { mutableStateOf(false) }
                    var logoFailed by remember(effectiveLogoUrl) { mutableStateOf(false) }
                    val showLogo = !effectiveLogoUrl.isNullOrBlank() && !logoFailed
                    Box(contentAlignment = Alignment.Center) {
                        if (!showLogo || !logoLoaded) {
                            Text(collection.title, color = foreground, style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.Bold, maxLines = 2)
                        }
                        if (showLogo) {
                            AsyncImage(
                                model = effectiveLogoUrl,
                                contentDescription = collection.title,
                                modifier = Modifier
                                    .widthIn(max = 280.dp)
                                    .heightIn(max = 76.dp)
                                    .alpha(if (logoLoaded) 1f else 0f),
                                contentScale = ContentScale.Fit,
                                onSuccess = { logoLoaded = true },
                                onError = { logoFailed = true },
                            )
                        }
                    }
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        IconButton(
                            onClick = { if (destinationId > 0) open("artistInfo:$destinationId") },
                            modifier = Modifier.size(42.dp).background(heroCardFill, CircleShape),
                            enabled = destinationId > 0,
                        ) {
                            Image(
                                painterResource(R.drawable.ic_album_info),
                                tr("artist_details", "艺术家详情"),
                                Modifier.size(26.dp),
                                colorFilter = ColorFilter.tint(foreground),
                            )
                        }
                        IconButton({ model.playCollection(tracks, content = cloud) }, Modifier.size(60.dp).background(accent, CircleShape), enabled = tracks.isNotEmpty()) {
                            Image(painterResource(R.drawable.ic_player_play), tr("play", "播放"), Modifier.size(32.dp), colorFilter = ColorFilter.tint(onAccent))
                        }
                        IconButton(
                            onClick = {
                                val previous = artistFavorite
                                val next = !previous
                                artistFavorite = next
                                favoritePrefs.edit().putBoolean(collection.key, next).apply()
                                if (canSyncArtistFollow) {
                                    model.toggleArtistFollow(artistId, next) { succeeded ->
                                        if (!succeeded) {
                                            artistFavorite = previous
                                            favoritePrefs.edit().putBoolean(collection.key, previous).apply()
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.size(42.dp).background(heroCardFill, CircleShape),
                        ) {
                            Image(painterResource(if (artistFavorite) R.drawable.ic_player_favorite_on else R.drawable.ic_player_favorite),
                                tr("favorite_artist", "收藏艺术家"), Modifier.size(24.dp), colorFilter = ColorFilter.tint(foreground))
                        }
                    }
                }
            }
        } else if (immersiveAlbum && motionVideoPath != null) item("album_immersive_hero") {
            val heroHeight = (LocalAuraLayout.current.width.dp * 1.12f).coerceIn(360.dp, 540.dp)
            Box(Modifier.fillMaxWidth().height(heroHeight)) {
                val heroBackdrop = rememberMiuixLayerBackdrop { drawContent() }
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.Black,
                                    .58f to Color.Black,
                                    .88f to Color.Black.copy(alpha = .32f),
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    Box(Modifier.matchParentSize().miuixLayerBackdrop(heroBackdrop)) {
                        if (collection.artwork.isNotBlank()) AsyncImage(collection.artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        AnimatedMotionCoverVideo(
                            videoPath = motionVideoPath,
                            playing = true,
                            visibleAlpha = 1f,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (LocalAdvancedMaterialEnabled.current) {
                        Box(Modifier.matchParentSize()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .progressiveTextureBlur(
                                backdrop = heroBackdrop,
                                shape = RectangleShape,
                                blurRadius = 3.8f,
                                gradient = ProgressiveBlur.Bottom,
                            ).drawWithContent {
                                drawContent()
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        .52f to Color.Transparent,
                                        .92f to Color.White,
                                        1f to Color.White,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            })
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    .46f to Color.Transparent,
                                    .72f to tokens.heroMixTint.copy(alpha = .36f),
                                    .96f to tokens.surface.copy(alpha = .76f),
                                    1f to tokens.surface.copy(alpha = .92f),
                                ),
                            ),
                    )
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = margin, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(collection.title, style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.Bold, color = foreground, maxLines = 2)
                        Text(albumArtist, color = muted,
                            modifier = Modifier.padding(top = 4.dp).clickable { tracks.firstOrNull()?.let(model::openSongArtist) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AlbumHeroActions(
                        tracks = tracks,
                        destinationId = destinationId,
                        isFavorite = model.isAlbumFavorite(collection.key, albumId, isQqAlbum),
                        iconButtonFill = heroCardFill,
                        foreground = foreground,
                        accent = accent,
                        onAccent = onAccent,
                        onInfo = { open("albumInfo:$destinationId") },
                        onFavorite = { model.toggleAlbumFavorite(collection, albumId, isQqAlbum, tracks) },
                        onPlay = { model.playCollection(tracks, content = cloud) },
                        onShuffle = { model.playCollection(tracks, content = cloud, shuffle = true) },
                    )
                }
            }
        } else item("album_header") {
            Column(Modifier.fillMaxWidth().padding(top = padding.calculateTopPadding(), start = margin, end = margin)) {
                val adaptIrregular = LocalAdaptIrregularCovers.current && collection.artwork.isNotBlank()
                val headerArtModifier = if (adaptIrregular) {
                    Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 420.dp)
                } else {
                    Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f)
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Artwork(collection.artwork, headerArtModifier) }
                Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(collection.title, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Bold, color = foreground, maxLines = 2)
                        Text(albumArtist, color = muted,
                            modifier = Modifier.padding(top = 4.dp).clickable { tracks.firstOrNull()?.let(model::openSongArtist) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AlbumHeroActions(
                        tracks = tracks,
                        destinationId = destinationId,
                        isFavorite = model.isAlbumFavorite(collection.key, albumId, isQqAlbum),
                        iconButtonFill = foreground.copy(alpha = .12f),
                        foreground = foreground,
                        accent = accent,
                        onAccent = onAccent,
                        onInfo = { open("albumInfo:$destinationId") },
                        onFavorite = { model.toggleAlbumFavorite(collection, albumId, isQqAlbum, tracks) },
                        onPlay = { model.playCollection(tracks, content = cloud) },
                        onShuffle = { model.playCollection(tracks, content = cloud, shuffle = true) },
                    )
                }
            }
        }
        if (artist && related.isNotEmpty()) item("new_release") {
            val release = related.maxByOrNull { it.published }!!
            Row(Modifier.padding(horizontal = margin, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(heroCardFill).clickable { openAlbum(release) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(release.artwork, Modifier.size(74.dp), cornerRadius = 20.dp - 12.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(if (release.published > 0) dateText(release.published) else tr("latest_release", "最新发行"), color = muted, fontSize = 11.sp)
                    Text(release.title, color = foreground, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (release.count > 0) Text("${release.count} ${tr("song_count", "首歌曲")}", color = muted, fontSize = 11.sp)
                }
                Text("+", color = foreground, fontSize = 24.sp)
            }
        }
        if (artist) item("top_songs") {
            CatalogSectionLink(tr("top_songs", "热门歌曲"), margin, foreground) { open("artistSongs:$destinationId") }
            PopularSongStrip(tracks.take(15), model, margin, foreground, muted, accent) { index ->
                model.playCollection(tracks, index, cloud)
            }
            if (cloud != null && tracks.isEmpty() && (cloud.loading || cloud.failed))
                CloudPagingFooter(cloud.loading, cloud.failed) { model.loadMoreCloudSongsFor(cloud) }
        }
        itemsIndexed(if (artist) emptyList() else tracks, key = { _, song -> song.key }) { index, song ->
            Column(Modifier.padding(horizontal = margin)) {
                HorizontalDivider(color = foreground.copy(alpha = .12f))
                // Keep the 44 dp action; apply the successive height reductions to the whole row.
                val trackPadding = if (artist) 8.dp else AlbumTrackRowVerticalPadding
                val showTrackArtist = !artist && shouldShowAlbumTrackArtist(song, albumArtist)
                Row(Modifier.fillMaxWidth().clickable { model.playCollection(tracks, index, cloud) }.padding(vertical = trackPadding), verticalAlignment = Alignment.CenterVertically) {
                    if (artist) Artwork(song.artwork, Modifier.size(42.dp), cornerRadius = ListArtworkCornerRadius)
                    else Text("${index + 1}", color = muted, fontSize = 13.sp, modifier = Modifier.width(28.dp))
                    val showVip = song.shouldShowVipBadge(model.settings.value)
                    Column(Modifier.weight(1f).padding(start = if (artist) 12.dp else 0.dp)) {
                        Text(song.title, color = if (model.current?.key == song.key) accent else foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (artist) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (showVip) SongVipBadge(accent)
                                Text(formatArtistSongAlbumYear(song), color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else if (showTrackArtist || showVip) {
                            Row(
                                modifier = Modifier.padding(top = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (showVip) SongVipBadge(accent)
                                val artistLabel = if (showTrackArtist) song.artist.trim() else song.artist.trim().ifEmpty { albumArtist }
                                if (artistLabel.isNotEmpty()) Text(artistLabel, color = foreground.copy(alpha = .56f), fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    IconButton(onClick = { openSongActions(SongActionRequest(song, songActionsBackdrop)) }, modifier = Modifier.size(44.dp)) {
                        Image(AuraMoreHorizontalIcon, tr("more", "更多"), Modifier.size(20.dp), colorFilter = ColorFilter.tint(muted))
                    }
                }
            }
        }
        if (!artist && cloud != null && (cloud.loading || cloud.failed || cloud.hasMore)) item("catalog_paging") {
            CloudPagingFooter(cloud.loading, cloud.failed) { model.loadMoreCloudSongsFor(cloud) }
        }
        if (!artist) item("release_info") {
            val dateLabel = when {
                info != null && info.published > 0 -> dateText(info.published)
                else -> tracks.firstOrNull()?.year?.takeIf { it > 0 }?.toString()
            }
            val summaryText = formatAlbumReleaseSummary(dateLabel, formatAlbumTotalDuration(tracks))
            val recordLabelText = formatAlbumReleaseRecordLabel(
                appleMusicEnabled = nowPlayingConfig.appleMusicAlbumRecordLabel,
                appleMusicRecordLabel = appleMusicRecordLabel,
                fallbackCompany = info?.company,
            )
            if (summaryText != null || recordLabelText != null) {
                Column(Modifier.padding(horizontal = margin, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    summaryText?.let { Text(it, color = muted, fontSize = 13.sp) }
                    recordLabelText?.let { Text(it, color = muted, fontSize = 13.sp) }
                }
            }
        }
        if (artist) {
            val (artistSingles, artistAlbums) = (cloud?.albums?.takeIf { it.isNotEmpty() } ?: related).partition(::isArtistSingleOrEp)
            val albumWidth = (layout.width.dp - margin * 2 - 24.dp) / 3
            if (artistAlbums.isNotEmpty()) item("artist_albums") {
                ArtistReleaseStrip(
                    title = tr("albums", "专辑"),
                    albums = artistAlbums,
                    albumWidth = albumWidth,
                    margin = margin,
                    foreground = foreground,
                    onHeaderClick = { open("artistAlbums:$destinationId") },
                    onAlbumClick = ::openAlbum,
                )
            }
            if (artistSingles.isNotEmpty()) item("artist_singles") {
                ArtistReleaseStrip(
                    title = tr("singles_and_eps", "单曲与EP"),
                    albums = artistSingles,
                    albumWidth = albumWidth,
                    margin = margin,
                    foreground = foreground,
                    onHeaderClick = { open("artistSingles:$destinationId") },
                    onAlbumClick = ::openAlbum,
                )
            }
        }
        if (!artist && related.isNotEmpty()) item("related_albums") {
            Column(Modifier.padding(horizontal = margin, vertical = 12.dp).clip(RoundedCornerShape(24.dp))
                .background(foreground.copy(alpha = .07f)).padding(vertical = 18.dp)) {
                Text(if (artist) tr("albums", "专辑") else tr("more_by_artist", "更多该艺术家的作品"), color = foreground, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 14.dp)) {
                    items(related, key = { it.id }) { album ->
                        Column(Modifier.width(140.dp).clickable { openAlbum(album) }) {
                            Artwork(album.artwork, Modifier.size(140.dp))
                            Text(album.title, color = foreground, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                        }
                    }
                }
            }
        }
    }
}

internal fun resolveArtistSubtitle(
    aliases: List<String>,
    identity: String,
    fallbackRole: String,
): String {
    val joinedAliases = aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")
    if (joinedAliases.isNotEmpty()) return joinedAliases
    val trimmedIdentity = identity.trim()
    if (trimmedIdentity.isNotEmpty()) return trimmedIdentity
    return fallbackRole
}

internal fun resolveArtistCounts(
    info: CatalogInfo?,
    cloud: CloudPlaylistContent?,
    tracks: List<Song>,
): Pair<Int, Int> {
    val songCount = maxOf(info?.artistSongCount ?: 0, cloud?.total ?: 0, tracks.size)
    val localAlbumCount = if (cloud == null) {
        tracks.map { "${it.volume}:${it.albumId}:${it.album}" }.distinct().size
    } else {
        0
    }
    val albumCount = maxOf(
        info?.artistAlbumCount ?: 0,
        info?.albums?.size ?: 0,
        cloud?.albums?.size ?: 0,
        localAlbumCount,
    )
    return songCount to albumCount
}

internal fun sanitizeArtworkFileName(name: String, fallback: String): String =
    name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { fallback }

@Composable
private fun CatalogInfoArtworkCard(
    artwork: String,
    downloadDescription: String,
    showDownloadButton: Boolean,
    topPadding: Dp,
    onDownloadClick: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(top = topPadding)) {
        // Sample only the cover, never the parent content layer containing this button.
        // This avoids a backdrop read/write cycle inside the scrolling page.
        val coverBackdrop = rememberLayerBackdrop { drawContent() }
        Artwork(
            artwork,
            Modifier.fillMaxWidth().aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp)).layerBackdrop(coverBackdrop),
        )
        if (showDownloadButton) {
            Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)) {
                GlassToolbarIconButton(
                    icon = MiuixIcons.Symbol.Download.toImageVector(),
                    description = downloadDescription,
                    backdrop = coverBackdrop,
                    collapsedFraction = 1f,
                    containerPadding = PaddingValues(0.dp),
                    surfaceAlpha = .24f,
                    onClick = onDownloadClick,
                )
            }
        }
    }
}

@Composable
private fun CatalogInfoMetadataField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val foreground = Color.White
    val muted = foreground.copy(alpha = .72f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, color = foreground, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(label, color = muted, fontSize = 14.sp)
    }
}

@Composable
private fun CatalogArtworkDownloadDialog(
    visible: Boolean,
    title: String,
    summary: String,
    artworkUrl: String,
    fileBaseName: String,
    motionVideoPath: String? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val videoPath = motionVideoPath?.takeIf { it.isNotBlank() }
    val savedMsg = tr("saved_to_gallery", "已保存到相册")
    val saveFailedMsg = tr("save_failed", "保存失败，请重试")

    fun runSave(action: suspend () -> Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            val ok = runCatching { action() }.getOrDefault(false)
            saving = false
            onDismiss()
            Toast.makeText(context, if (ok) savedMsg else saveFailedMsg, Toast.LENGTH_SHORT).show()
        }
    }

    if (videoPath != null) {
        AuraActionSheet(
            show = visible,
            title = title,
            showCloseButton = true,
            dismissEnabled = !saving,
            onDismissRequest = onDismiss,
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Artwork(
                    artworkUrl,
                    Modifier.align(Alignment.CenterHorizontally).size(144.dp),
                    cornerRadius = 18.dp,
                )
                AuraSheetListCard {
                    MochiSheetListRow(
                        title = tr("save_motion_photo", "动态图片"),
                        enabled = !saving,
                        onClick = {
                            runSave { MotionPhotoExporter.saveMotionPhoto(context, artworkUrl, videoPath, fileBaseName) }
                        },
                    )
                    MochiSheetListRow(
                        title = tr("save_video", "视频"),
                        enabled = !saving,
                        onClick = { runSave { MotionPhotoExporter.saveVideo(context, videoPath, fileBaseName) } },
                    )
                    MochiSheetListRow(
                        title = tr("save_static_image", "静态图片"),
                        enabled = !saving,
                        onClick = {
                            runSave { MotionPhotoExporter.saveStaticImage(context, artworkUrl, videoPath, fileBaseName) }
                        },
                    )
                }
                if (saving) MochiActivityIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        }
    } else {
        WindowDialog(
            show = visible,
            title = title,
            summary = summary,
            dismissEnabled = !saving,
            onDismissRequest = onDismiss,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDialogButton(onDismiss, Modifier.weight(1f), enabled = !saving) { Text(tr("cancel", "取消")) }
                GlassDialogButton(
                    onClick = {
                        runSave {
                            MotionPhotoExporter.saveStaticImage(
                                context = context,
                                artworkSource = artworkUrl,
                                motionVideoPath = null,
                                baseName = fileBaseName,
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !saving,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(tr("download", "下载")) }
            }
        }
    }
}

@Composable
internal fun AlbumInfoPage(
    model: AuraViewModel,
    padding: PaddingValues,
    collection: MusicCollection,
    cloud: CloudPlaylistContent?,
    appleMusicRecordLabel: String? = null,
    motionVideoPath: String? = null,
) {
    val tracks = cloud?.songs ?: collection.songs
    val info = cloud?.catalog
    val foreground = Color.White
    val muted = foreground.copy(alpha = .72f)
    var confirmDownload by remember(collection.key) { mutableStateOf(false) }
    val title = collection.title
    val artist = info?.artist?.ifBlank { collection.subtitle } ?: tracks.firstOrNull()?.artist.orEmpty()
    LazyColumn(pageContentModifier(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding(), start = 28.dp, end = 28.dp)) {
        item {
            CatalogInfoArtworkCard(
                artwork = collection.artwork,
                downloadDescription = tr("download_album_artwork", "下载专辑封面"),
                showDownloadButton = true,
                topPadding = padding.calculateTopPadding(),
                onDownloadClick = { confirmDownload = true },
            )
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = foreground, style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
                Text(artist, color = muted, style = MiuixTheme.textStyles.body1)
                Spacer(Modifier.height(16.dp))
                info?.published?.takeIf { it > 0 }?.let {
                    CatalogInfoMetadataField(label = tr("release_time", "发行时间"), value = dateText(it))
                }
                val displayRecordLabel = appleMusicRecordLabel?.trim()?.takeIf(String::isNotEmpty)
                    ?: info?.company?.trim()?.takeIf(String::isNotEmpty)
                displayRecordLabel?.let {
                    CatalogInfoMetadataField(
                        label = tr("record_label", "发行公司"),
                        value = it,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(top = 22.dp), color = foreground.copy(alpha = .38f))
                info?.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = foreground, fontSize = 15.sp, lineHeight = 25.sp,
                        modifier = Modifier.padding(top = 16.dp))
                }
            }
        }
    }
    CatalogArtworkDownloadDialog(
        visible = confirmDownload,
        title = tr("download_album_artwork", "即将下载专辑封面"),
        summary = "$title · $artist",
        artworkUrl = collection.artwork,
        fileBaseName = sanitizeArtworkFileName(title, "album"),
        motionVideoPath = motionVideoPath,
        onDismiss = { confirmDownload = false },
    )
}

@Composable
internal fun ArtistInfoPage(
    padding: PaddingValues,
    collection: MusicCollection,
    cloud: CloudPlaylistContent?,
    motionVideoPath: String? = null,
) {
    val tracks = cloud?.songs ?: collection.songs
    val info = cloud?.catalog
    val foreground = Color.White
    val muted = foreground.copy(alpha = .72f)
    var confirmDownload by remember(collection.key) { mutableStateOf(false) }
    val title = collection.title
    val aliases = remember(info?.artistAliases, title) {
        info?.artistAliases.orEmpty().filterNot { it.equals(title.trim(), ignoreCase = true) }
    }
    val identity = info?.artistIdentity?.trim().orEmpty()
    val roleLabel = tr("artist", "艺术家")
    val subtitle = remember(aliases, identity, roleLabel) {
        resolveArtistSubtitle(aliases, identity, roleLabel)
    }
    val (songCount, albumCount) = remember(info, cloud, tracks) {
        resolveArtistCounts(info, cloud, tracks)
    }
    val canDownloadArtwork = collection.artwork.startsWith("http://") ||
        collection.artwork.startsWith("https://") ||
        !motionVideoPath.isNullOrBlank()
    val description = info?.description?.trim().orEmpty()
    LazyColumn(pageContentModifier(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding(), start = 28.dp, end = 28.dp)) {
        item {
            CatalogInfoArtworkCard(
                artwork = collection.artwork,
                downloadDescription = tr("download_artist_artwork", "下载艺术家图片"),
                showDownloadButton = canDownloadArtwork,
                topPadding = padding.calculateTopPadding(),
                onDownloadClick = { confirmDownload = true },
            )
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = foreground, style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
                Text(subtitle, color = muted, style = MiuixTheme.textStyles.body1)
                Spacer(Modifier.height(16.dp))
                if (identity.isNotEmpty() && aliases.isNotEmpty()) {
                    CatalogInfoMetadataField(
                        label = tr("artist_identity", "艺人身份"),
                        value = identity,
                    )
                }
                if (songCount > 0 || albumCount > 0) {
                    Row(
                        modifier = Modifier.padding(top = if (identity.isNotEmpty() && aliases.isNotEmpty()) 12.dp else 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                    ) {
                        if (songCount > 0) {
                            CatalogInfoMetadataField(label = tr("song", "歌曲"), value = songCount.toString())
                        }
                        if (albumCount > 0) {
                            CatalogInfoMetadataField(label = tr("albums", "专辑"), value = albumCount.toString())
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(top = 22.dp), color = foreground.copy(alpha = .38f))
                val bioText = when {
                    description.isNotEmpty() -> description
                    cloud?.loading == true && info == null -> tr("loading", "加载中…")
                    else -> tr("artist_info_unavailable", "暂无艺术家简介")
                }
                Text(
                    text = bioText,
                    color = if (description.isNotEmpty()) foreground else muted,
                    fontSize = 15.sp,
                    lineHeight = 25.sp,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
    CatalogArtworkDownloadDialog(
        visible = confirmDownload,
        title = tr("download_artist_artwork", "即将下载艺术家图片"),
        summary = if (subtitle != roleLabel) "$title · $subtitle" else title,
        artworkUrl = collection.artwork,
        fileBaseName = sanitizeArtworkFileName(title, "artist"),
        motionVideoPath = motionVideoPath,
        onDismiss = { confirmDownload = false },
    )
}
private fun dateText(value: Long) = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(value))


@Composable
private fun CatalogSectionLink(title: String, margin: Dp, foreground: Color, onClick: () -> Unit) {
    Row(Modifier.padding(horizontal = margin, vertical = 16.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = foreground, fontWeight = FontWeight.SemiBold, style = MiuixTheme.textStyles.title3)
        Image(MiuixIcons.Symbol.ChevronForward.toImageVector(), title, Modifier.padding(start = 4.dp).size(18.dp),
            colorFilter = ColorFilter.tint(foreground.copy(alpha = .66f)))
    }
}

@Composable
private fun ArtistReleaseStrip(
    title: String,
    albums: List<CatalogAlbum>,
    albumWidth: Dp,
    margin: Dp,
    foreground: Color,
    onHeaderClick: () -> Unit,
    onAlbumClick: (CatalogAlbum) -> Unit,
) {
    CatalogSectionLink(title, margin, foreground, onHeaderClick)
    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { album ->
            CollectionTile(album.title, album.artist, album.artwork, Modifier.width(albumWidth), foreground = foreground) {
                onAlbumClick(album)
            }
        }
    }
}

@Composable
internal fun ArtistContentsPage(
    model: AuraViewModel,
    padding: PaddingValues,
    collection: MusicCollection,
    cloud: CloudPlaylistContent?,
    mode: ArtistContentMode,
) {
    val listState = rememberLazyListState()
    if (mode == ArtistContentMode.SONGS) {
        val tracks = cloud?.songs ?: collection.songs
        var wasEmpty by remember(collection.key) { mutableStateOf(tracks.isEmpty()) }
        LaunchedEffect(tracks.isEmpty()) {
            if (wasEmpty && tracks.isNotEmpty() && listState.firstVisibleItemIndex > 0) {
                listState.scrollToItem(0)
            }
            wasEmpty = tracks.isEmpty()
        }
        LazyColumn(pageContentModifier(), state = listState, contentPadding = padding) {
            itemsIndexed(tracks, key = { _, it -> it.key }) { index, song -> SongRow(song, model, { model.playCollection(tracks, index, cloud) }) }
            if (cloud != null && (cloud.loading || cloud.failed || cloud.hasMore)) {
                item(if (tracks.isEmpty()) "initial_more" else "more") {
                    CloudPagingFooter(cloud.loading, cloud.failed) { model.loadMoreCloudSongsFor(cloud) }
                }
            }
        }
    } else {
        val allRows = cloud?.albums ?: collection.songs.groupBy { "${it.volume}:${it.albumId}:${it.album}" }.values.map {
            val song = it.first()
            CatalogAlbum(song.albumId, song.album, song.artwork, song.artistId, song.artist, count = it.size, tracks = it)
        }
        val rows = remember(allRows, mode) {
            when (mode) {
                ArtistContentMode.ALBUMS -> allRows.filterNot(::isArtistSingleOrEp)
                ArtistContentMode.SINGLES_EPS -> allRows.filter(::isArtistSingleOrEp)
                ArtistContentMode.SONGS -> allRows
            }
        }
        LaunchedEffect(cloud, mode, cloud?.albums?.size, cloud?.albumsHasMore, cloud?.albumsLoading, cloud?.albumsFailed, rows.size) {
            if (cloud != null && (cloud.albums.isEmpty() || rows.isEmpty()) &&
                cloud.albumsHasMore && !cloud.albumsLoading && !cloud.albumsFailed
            ) {
                model.loadMoreArtistAlbums(cloud)
            }
        }
        var wasEmpty by remember(collection.key, mode) { mutableStateOf(rows.isEmpty()) }
        LaunchedEffect(rows.isEmpty()) {
            if (wasEmpty && rows.isNotEmpty() && listState.firstVisibleItemIndex > 0) {
                listState.scrollToItem(0)
            }
            wasEmpty = rows.isEmpty()
        }
        LazyColumn(pageContentModifier(), state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(rows.chunked(2), key = { it.first().id }) { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEach { album ->
                        CollectionTile(album.title, album.artist, album.artwork, Modifier.weight(1f)) {
                            if (cloud != null) model.openCatalogAlbum(album)
                            else collection.songs.firstOrNull { it.albumId == album.id }?.let(model::openSongAlbum)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (cloud != null && (cloud.albumsLoading || cloud.albumsFailed || cloud.albumsHasMore)) {
                item(if (rows.isEmpty()) "initial_more" else "more") {
                    CloudPagingFooter(cloud.albumsLoading, cloud.albumsFailed) { model.loadMoreArtistAlbums(cloud) }
                }
            } else if (rows.isEmpty()) {
                item("empty") {
                    Text(
                        tr("no_collections", "暂无内容"),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}
