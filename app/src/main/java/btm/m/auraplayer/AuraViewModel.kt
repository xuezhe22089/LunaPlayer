package btm.m.auraplayer

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.compose.runtime.*
import btm.m.auraplayer.data.*
import btm.m.auraplayer.lyrics.LlmTranslationCacheEntry
import btm.m.auraplayer.lyrics.LlmTranslationConfig
import btm.m.auraplayer.lyrics.LlmTranslator
import btm.m.auraplayer.playback.PlaybackService
import btm.m.auraplayer.playback.SleepTimerEnd
import btm.m.auraplayer.playback.StreamQuality
import btm.m.auraplayer.ui.tr
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import java.io.File

internal const val HEARTBEAT_PLAYBACK_MODE = 3
internal const val ROAMING_PLAYBACK_MODE = 4

internal enum class LlmRegenerationStatus { Started, Succeeded, Failed, SetupRequired }

internal data class LlmRegenerationNotice(val status: LlmRegenerationStatus, val songTitle: String)

class AuraViewModel(application: Application) : AndroidViewModel(application) {
    private data class HeartbeatQueue(
        val items: List<MediaItem>, val index: Int, val positionMs: Long, val content: CloudPlaylistContent?,
    )

    private companion object {
        var originalHeartbeatQueue: HeartbeatQueue? = null
        var roamingModeActive: Boolean = false
        var lastExitedRoamingAtMs: Long = 0L
    }

    val app = application as AuraApplication
    val settings get() = app.settings
    val history get() = app.history
    val lyricBookmarks get() = app.lyricBookmarks
    val songSort = SongSortSettings(application)
    val playlistSort = PlaylistSortSettings(application)
    var sortedSongs by mutableStateOf<List<Song>>(emptyList()); private set
    var roamingPreviewSong by mutableStateOf<Song?>(null); private set
    private var roamingBatch: List<Song> = emptyList()
    private var roamingRefreshJob: Job? = null
    private var roamingLoadMoreJob: Job? = null
    private var sortJob: Job? = null
    fun sortSongs(order: SongSort) { songSort.update(order); updateSortedSongs() }
    fun playlistSortOrder(collectionKey: String): SongSort = playlistSort.orderFor(collectionKey)
    fun setPlaylistSortOrder(collectionKey: String, order: SongSort) { playlistSort.update(collectionKey, order) }
    private fun updateSortedSongs() {
        sortJob?.cancel()
        val source = songs
        val order = songSort.order
        sortJob = viewModelScope.launch { sortedSongs = withContext(Dispatchers.Default) { order.apply(source) } }
    }
    var songs by mutableStateOf<List<Song>>(emptyList()); private set
    private val blockedSongsStore = BlockedSongsStore(application)
    var blockedSongs by mutableStateOf(blockedSongsStore.load()); private set
    var manualImportCount by mutableIntStateOf(ManualImportStore(application).count()); private set
    var scanning by mutableStateOf(false); private set
    var hasPermission by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var account by mutableStateOf<CloudAccount?>(null); private set
    var cloudVipInfo by mutableStateOf(CloudVipInfo()); private set
    var savedAccounts by mutableStateOf<List<StoredCloudAccount>>(emptyList()); private set
    var cloudPlaylists by mutableStateOf<List<CloudPlaylist>>(emptyList()); private set
    var cloudPlaylistsLoading by mutableStateOf(false); private set
    var cloudPlaylistsFailed by mutableStateOf(false); private set
    var cloudPlaylistsHasMore by mutableStateOf(false); private set
    var cloudPurchasedAlbums by mutableStateOf<List<CloudPurchasedAlbum>>(emptyList()); private set
    var cloudPurchasedAlbumsLoading by mutableStateOf(false); private set
    var cloudPurchasedAlbumsFailed by mutableStateOf(false); private set
    var cloudPurchasedAlbumsHasMore by mutableStateOf(false); private set
    var cloudPurchasedAlbumsTotal by mutableIntStateOf(0); private set
    var cloudPurchasedSongs by mutableStateOf<List<Song>>(emptyList()); private set
    var cloudPurchasedSongsLoading by mutableStateOf(false); private set
    var cloudPurchasedSongsFailed by mutableStateOf(false); private set
    var cloudPurchasedSongsHasMore by mutableStateOf(false); private set
    var cloudPurchasedSongsTotal by mutableIntStateOf(0); private set
    var cloudFollowsPreview by mutableStateOf<List<CloudFollow>>(emptyList()); private set
    var cloudFollowsTotal by mutableIntStateOf(0); private set
    internal var cloudDriveArtwork by mutableStateOf<String?>(null); private set
    private var cloudDriveArtworkJob: Job? = null
    private var cloudPurchasedAlbumsOffset = 0
    private var cloudPurchasedSongsOffset = 0
    private var cloudPurchasedAlbumsJob: Job? = null
    private var cloudPurchasedSongsJob: Job? = null
    private var cloudHubExtrasJob: Job? = null
    private var cloudHubExtrasUserId: Long? = null
    var cloudHomeItems by mutableStateOf<List<CloudHomeItem>>(emptyList()); private set
    var cloudDiscoverAlbums by mutableStateOf<List<CloudHomeItem>>(emptyList()); private set
    var cloudDiscoverAlbumsRefreshing by mutableStateOf(false); private set
    var cloudHomeCharts by mutableStateOf<List<NeteaseChartItem>>(NeteaseChartCatalog.defaultHomeItems()); private set
    var cloudChartsByGroup by mutableStateOf<Map<NeteaseChartGroup, List<NeteaseChartItem>>>(NeteaseChartCatalog.defaultGroupedItems()); private set
    var cloudChartsLoading by mutableStateOf(false); private set
    var cloudChartsFailed by mutableStateOf(false); private set
    var cloudRecommendedPlaylists by mutableStateOf<List<CloudHomeItem>>(emptyList()); private set
    var cloudFollowedAlbums by mutableStateOf<List<CloudHomeItem>>(emptyList()); private set
    var cloudHomeLoading by mutableStateOf(false); private set
    var cloudHomeFailed by mutableStateOf(false); private set
    var cloudRecentSongs by mutableStateOf<List<Song>>(emptyList()); private set
    var cloudRankPreviewSongs by mutableStateOf<List<Song>>(emptyList()); private set
    var cloudDailySongs by mutableStateOf<List<Song>>(emptyList()); private set
    var cloudPublicBanners by mutableStateOf<List<CloudHomeItem>>(emptyList()); private set
    var heartbeatLoading by mutableStateOf(false); private set
    var listeningRankWeek by mutableStateOf(false); private set
    private var cloudHomeJob: Job? = null
    private var cloudChartsJob: Job? = null
    private var cloudChartsHydrated = false
    private var cloudHomePlayJob: Job? = null
    private var dailySongsJob: Deferred<List<Song>?>? = null
    private var dailySongsUserId: Long? = null
    private var cloudHomeUserId: Long? = null
    private var cloudHomeLoadedAtMs: Long = 0L
    private var cloudRecommendedSinglesCache: List<Song> = emptyList()
    private var cloudRecommendedSinglesUserId: Long? = null
    private var rankPreviewJob: Job? = null
    private var heartbeatJob: Job? = null
    private var tasteProfile: NeteaseTasteProfile? = null
    private var tasteProfileJob: Deferred<NeteaseTasteProfile?>? = null
    private var tasteProfileKey: Pair<Int, Long>? = null
    private var tasteProfileStoreRevision: Int = -1
    private var discoverAlbumsJob: Job? = null
    private var cloudPlaylistOffset = 0
    private var cloudPlaylistRetryReset = false
    private var cloudPlaylistRetryRefresh = false
    private var cloudPlaylistJob: Job? = null
    var cloudCollection by mutableStateOf<CloudPlaylistContent?>(null); private set
    private val cloudContents = linkedMapOf<Long, CloudPlaylistContent>()
    private var cloudQueue: CloudPlaylistContent? = null
    var cloudBusy by mutableStateOf(false); private set
    var loginMessage by mutableStateOf(""); private set
    var smsRemaining by mutableIntStateOf(0); private set
    var current by mutableStateOf<Song?>(null); private set
    var playing by mutableStateOf(false); private set
    var playbackRequested by mutableStateOf(false); private set
    val playbackPreferences = btm.m.auraplayer.playback.PlaybackPreferences(application)
    var neteaseQuality by mutableStateOf(playbackPreferences.neteaseQuality); private set
    var qqQuality by mutableStateOf(playbackPreferences.qqQuality); private set
    var lxQuality by mutableStateOf(playbackPreferences.lxQuality); private set
    val quality: btm.m.auraplayer.playback.StreamQuality
        get() = when {
            current?.isQq == true -> qqQuality
            current?.isLx == true -> lxQuality
            else -> neteaseQuality
        }
    var cellularQuality by mutableStateOf(playbackPreferences.cellularQuality); private set
    var wifiOnlyMotionCover by mutableStateOf(playbackPreferences.wifiOnlyMotionCover); private set
    var audioCacheMaxMb by mutableIntStateOf(playbackPreferences.audioCacheMaxMb); private set
    var showTranslation by mutableStateOf(playbackPreferences.translation); private set
    var showPronunciation by mutableStateOf(playbackPreferences.pronunciation); private set
    var lyricTranslationSource by mutableStateOf(playbackPreferences.translationSource); private set
    var hasDualTranslationSources by mutableStateOf(false); private set
    private var resolvedLyricsVariant: btm.m.auraplayer.lyrics.ResolvedLyrics? = null
    private val lyricPreferences = btm.m.auraplayer.lyrics.LyricPreferences(application)
    val lyricReaderPreferences = btm.m.auraplayer.lyrics.LyricReaderPreferences(application)
    var lyricSize by mutableStateOf(lyricPreferences.size); private set
    fun changeLyricSize(value: btm.m.auraplayer.lyrics.LyricSize) {
        lyricSize = value; lyricPreferences.size = value
    }
    fun rememberSongForLyrics(song: btm.m.auraplayer.data.Song) { knownSongs[song.key] = song }
    fun songForLyrics(key: String): btm.m.auraplayer.data.Song? = knownSongs[key] ?: current?.takeIf { it.key == key }
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var queue by mutableStateOf<List<Song>>(emptyList()); private set
    var queueIndex by mutableIntStateOf(-1); private set
    var playbackMode by mutableIntStateOf(0); private set
    var availableQualities by mutableStateOf<List<btm.m.auraplayer.playback.StreamQuality>>(emptyList()); private set
    var qualityLoading by mutableStateOf(false); private set
    var qualityError by mutableStateOf(false); private set
    var qualityDetails by mutableStateOf<List<btm.m.auraplayer.playback.CloudQuality>>(emptyList()); private set
    var qualityProbeRows by mutableStateOf<List<QualityProbeRow>>(emptyList()); private set
    var qualityProbeLoading by mutableStateOf(false); private set
    /** 用户在检测结果里点选并正在试听/使用的那一行（row.key）。 */
    var selectedProbeKey by mutableStateOf<String?>(null); private set
    var playbackSpeed by mutableFloatStateOf(playbackPreferences.speed); private set
    var sleepRemaining by mutableLongStateOf(0L); private set
    internal var sleepTimerEnd by mutableStateOf<SleepTimerEnd?>(null); private set
    internal var sleepTimerPendingTrack by mutableStateOf(false); private set
    var downloadedSongs by mutableStateOf<List<Song>>(emptyList()); private set
    var downloadedMarkerKeys by mutableStateOf<Set<String>>(emptySet()); private set
    private val downloadsPreferences = btm.m.auraplayer.download.MusicDownloads.completedPreferences(application)
    private val downloadsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refreshDownloadedSongs() }
    private var downloadRefreshJob: Job? = null
    var streamInfo by mutableStateOf<btm.m.auraplayer.playback.StreamInfo?>(null); private set
    private var qualityJob: Job? = null
    private var qualitySongKey: String? = null
    private var qualityProbeJob: Job? = null
    private var qualityProbeGeneration = 0
    var localAudioDetails by mutableStateOf<btm.m.auraplayer.playback.AudioDetails?>(null); private set
    private var localAudioBase: btm.m.auraplayer.playback.AudioDetails? = null
    private var audioJob: Job? = null
    var audioFormat by mutableStateOf<androidx.media3.common.Format?>(null); private set
    var lyrics by mutableStateOf<List<btm.m.auraplayer.lyrics.LyricLine>>(emptyList()); private set
    data class LyricShareDraft(
        val song: Song,
        val lines: List<btm.m.auraplayer.lyrics.LyricLine>,
        val startInPosterStudio: Boolean = true,
        val note: String = "",
    )
    var lyricShareInitialIndex by mutableIntStateOf(-1); private set
    var lyricShareDraft by mutableStateOf<LyricShareDraft?>(null); private set
    fun prepareLyricShare(index: Int) {
        lyricShareDraft = null
        lyricShareInitialIndex = index
    }
    fun prepareLyricShareFromBookmark(bookmark: LyricBookmark) {
        val resolvedSong = resolveSongForBookmark(bookmark)
        lyricShareInitialIndex = -1
        lyricShareDraft = LyricShareDraft(
            song = resolvedSong,
            lines = bookmark.toLyricLines(),
            startInPosterStudio = true,
            note = bookmark.note.trim(),
        )
    }
    fun clearLyricShareDraft() { lyricShareDraft = null }
    fun resolveSongForBookmark(bookmark: LyricBookmark): Song =
        songs.firstOrNull { it.key == bookmark.songKey }
            ?: knownSongs[bookmark.songKey]
            ?: bookmark.toSong()
    fun playSongAtPosition(song: Song, positionMs: Long): Boolean {
        val player = controller ?: run {
            error = tr("player_connecting", "播放服务正在连接，请稍后重试")
            return false
        }
        val targetPosition = positionMs.coerceAtLeast(0L)
        if (current?.key == song.key) {
            val clamped = if (duration > 0L) targetPosition.coerceIn(0L, duration) else targetPosition
            player.seekTo(clamped)
            position = clamped
            if (!player.isPlaying) {
                player.prepare()
                player.play()
            }
            return true
        }
        cancelHeartbeat()
        originalHeartbeatQueue = null
        roamingModeActive = false
        lastExitedRoamingAtMs = 0L
        roamingRefreshJob?.cancel()
        roamingLoadMoreJob?.cancel()
        if (playbackMode == HEARTBEAT_PLAYBACK_MODE || playbackMode == ROAMING_PLAYBACK_MODE) playbackMode = 0
        cloudQueue = null
        val queueSongs = if (!song.cloud && sortedSongs.any { it.key == song.key }) sortedSongs else listOf(song)
        val startIndex = queueSongs.indexOfFirst { it.key == song.key }.coerceAtLeast(0)
        knownSongs.putAll(queueSongs.associateBy { it.key })
        val items = queueSongs.map { mediaItem(it, 0L) }
        playbackMode = when {
            player.repeatMode == Player.REPEAT_MODE_ONE -> 2
            player.shuffleModeEnabled -> 1
            else -> 0
        }
        player.setMediaItems(items, startIndex, targetPosition)
        position = targetPosition
        player.prepare()
        player.play()
        return true
    }
    var lyricsLoading by mutableStateOf(false); private set
    private val lyricRepository get() = app.lyricsRepository
    private var lyricJob: Job? = null
    private var lyricKey: String? = null
    var buffering by mutableStateOf(false); private set
    var collection by mutableStateOf<MusicCollection?>(null); private set
    private val collectionDestinations = mutableStateMapOf<Long, CollectionDestination>()
    private var collectionSerial = 0L
    var activeCollectionId by mutableLongStateOf(0L); private set
    val collectionDestinationIds get() = collectionDestinations.keys.toSet()
    fun collectionDestination(id: Long) = collectionDestinations[id]
    var directory by mutableStateOf<MusicDirectory?>(null); private set
    var searchQuery by mutableStateOf(""); private set
    var searchResults by mutableStateOf<List<Song>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    var searchHasMore by mutableStateOf(false); private set
    private var cloudSearchOffset = 0
    private var searchJob: Job? = null
    private var cloudJob: Job? = null
    private var scanJob: Job? = null
    var searchCloud by mutableStateOf(false); private set
    var searchCategory by mutableStateOf(SearchCategory.ALL); private set
    var searchHits by mutableStateOf<List<MusicSearchHit>>(emptyList()); private set
    var searchHistory by mutableStateOf<List<String>>(emptyList()); private set
    private val queries = MutableStateFlow(MusicSearchRequest())
    private var searchRevision = 0
    var cloudLikedIds by mutableStateOf<Set<Long>>(emptySet()); private set
    var cloudLikesReady by mutableStateOf(false); private set
    private var likesJob: Job? = null
    private val liking = mutableSetOf<Long>()
    var followedArtistStates by mutableStateOf<Map<Long, Boolean>>(emptyMap()); private set
    private val followingArtists = mutableSetOf<Long>()
    var subscribedAlbums by mutableStateOf<List<CatalogAlbum>>(emptyList()); private set
    var subscribedAlbumStates by mutableStateOf<Map<String, Boolean>>(emptyMap()); private set
    private val subscribingAlbums = mutableSetOf<String>()
    var subscribedAlbumsLoading by mutableStateOf(false); private set
    var subscribedAlbumsFailed by mutableStateOf(false); private set
    var subscribedAlbumsHasMore by mutableStateOf(false); private set
    private var subscribedAlbumOffset = 0
    private var subscribedAlbumJob: Job? = null
    private val albumTracksCache = object : LinkedHashMap<Pair<String, Long>, List<Song>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Long>, List<Song>>?) = size > 256
    }
    private val attemptedAlbumTrackIds = mutableSetOf<Pair<String, Long>>()
    private var cloudGeneration = 0
    val cloudEnabled get() = !settings.value.cloudDisabled
    internal val showLocalCloudUpload get() = cloudEnabled && settings.value.neteaseShowCloudUpload
    internal var neteaseCloudUploadProgress by mutableStateOf<Pair<Int, Int>?>(null); private set
    private var neteaseCloudUploadJob: Job? = null
    var qqAccount by mutableStateOf<CloudAccount?>(null); private set
    var bodianAccount by mutableStateOf<CloudAccount?>(null); private set
    var bodianPlaylists by mutableStateOf<List<CloudPlaylist>>(emptyList()); private set
    var bodianLoading by mutableStateOf(false); private set
    /** 红心歌单里的曲目 id，用于红心按钮状态；只覆盖第一页。 */
    var bodianLikedIds by mutableStateOf<Set<Long>>(emptySet()); private set
    var bodianDiscover by mutableStateOf<BodianApi.BodianDiscover?>(null); private set
    var bodianDiscoverLoading by mutableStateOf(false); private set
    var bodianDiscoverFailed by mutableStateOf(false); private set
    /** 波点各歌单第一页的歌曲 id，用于判断歌曲是否已在歌单中。 */
    var bodianPlaylistTrackIds by mutableStateOf<Map<Long, Set<Long>>>(emptyMap()); private set
    private val bodianTrackLoading = mutableSetOf<Long>()
    private val bodianLiking = mutableSetOf<Long>()
    var qqVipInfo by mutableStateOf(CloudVipInfo()); private set
    var savedQqAccounts by mutableStateOf<List<StoredCloudAccount>>(emptyList()); private set
    var qqPlaylists by mutableStateOf<List<CloudPlaylist>>(emptyList()); private set
    var qqSubscribedAlbums by mutableStateOf<List<CatalogAlbum>>(emptyList()); private set
    var qqPurchasedAlbums by mutableStateOf<List<CloudPurchasedAlbum>>(emptyList()); private set
    var qqPurchasedSongs by mutableStateOf<List<Song>>(emptyList()); private set
    var qqRecommended by mutableStateOf<List<CloudPlaylist>>(emptyList()); private set
    var qqLoading by mutableStateOf(false); private set
    var qqBusy by mutableStateOf(false); private set
    var qqFailed by mutableStateOf(false); private set
    var qqMessage by mutableStateOf(""); private set
    internal var qqCharts by mutableStateOf<List<QqChartGroup>>(emptyList()); private set
    var qqChartsLoading by mutableStateOf(false); private set
    var qqChartsFailed by mutableStateOf(false); private set
    var qqDiscoverAlbums by mutableStateOf<List<CatalogAlbum>>(emptyList()); private set
    var qqDiscoverAlbumsLoading by mutableStateOf(false); private set
    var qqDiscoverAlbumsFailed by mutableStateOf(false); private set
    private var qqJob: Job? = null
    private var qqAccountJob: Job? = null
    private var qqChartsJob: Job? = null
    private var qqDiscoverAlbumsJob: Job? = null
    private var qqGeneration = 0
    internal var qqDailySongs by mutableStateOf<List<Song>>(emptyList()); private set
    internal var qqNewSongs by mutableStateOf<List<Song>>(emptyList()); private set
    internal var qqCollectedPlaylist by mutableStateOf<QqCollectedPlaylist?>(null); private set
    internal var qqSpotlightLoading by mutableStateOf(false); private set
    private var qqSpotlightLoaded = false
    private var qqSpotlightJob: Job? = null
    private var qqHomePlayJob: Job? = null

    internal fun refreshQqSpotlight(force: Boolean = false) {
        if (!cloudEnabled || qqSpotlightLoading || (!force && qqSpotlightLoaded)) return
        val api = qqApiSnapshot()
        val hasSession = app.qqCookie.isNotBlank() || api.usingCustomEndpoint && qqAccount != null
        qqSpotlightLoading = true
        qqSpotlightJob = viewModelScope.launch {
            try {
                val daily = async {
                    if (hasSession) cloudSection { api.dailySongs() } else emptyList()
                }
                val collected = async { cloudSection { api.mostCollectedPlaylist() } }
                val new = async { cloudSection { api.newSongs() } }
                daily.await()?.let { qqDailySongs = it }
                qqCollectedPlaylist = collected.await() ?: qqCollectedPlaylist
                new.await()?.let { qqNewSongs = it }
                qqSpotlightLoaded = qqNewSongs.isNotEmpty() && qqCollectedPlaylist != null &&
                    (!hasSession || qqDailySongs.isNotEmpty())
            } finally {
                if (isActive) qqSpotlightLoading = false
            }
        }
    }

    internal suspend fun loadQqRecommendedSingles(refresh: Int, previous: Set<String>): List<Song> = coroutineScope {
        val api = qqApiSnapshot()
        val playlists = if (refresh == 0) qqRecommended else qqRecommended.shuffled()
        val radar = async {
            if (api.usingCustomEndpoint) emptyList()
            else cloudSection { api.radarSongs(refresh + 1) }.orEmpty()
        }
        val candidates = playlists.take(3).map { playlist ->
            async {
                cloudSection { api.playlistSongs(playlist.id, refresh = refresh > 0).items }
                    .orEmpty().let { if (refresh == 0) it else it.shuffled() }.take(25)
            }
        }
        (radar.await() + candidates.awaitAll().flatten()).distinctBy { it.key }.sortedBy { it.key in previous }
    }

    internal fun openQqSpotlightSongs(key: String, title: String, tracks: List<Song>, artwork: String) {
        if (!cloudEnabled || tracks.isEmpty()) return
        val playlist = CloudPlaylist(0, title, tracks.size, artwork, provider = PROVIDER_QQ)
        val content = CloudPlaylistContent(playlist, "qq_spotlight").apply {
            songs = tracks
            hasMore = false
        }
        pushCollection(MusicCollection("cloud:qq:" + key, title, "", tracks, artwork), content)
    }

    fun refreshQqCharts(force: Boolean = false) {
        if (!cloudEnabled || qqChartsLoading || (!force && qqCharts.isNotEmpty())) return
        qqChartsLoading = true
        qqChartsFailed = false
        qqChartsJob = viewModelScope.launch {
            try {
                qqCharts = app.qq.charts(refresh = force)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { qqChartsFailed = true }
            finally { if (isActive) qqChartsLoading = false }
        }
    }

    fun refreshQqDiscoverAlbums(force: Boolean = false) {
        if (!cloudEnabled || qqDiscoverAlbumsLoading || (!force && qqDiscoverAlbums.isNotEmpty())) return
        qqDiscoverAlbumsLoading = true
        qqDiscoverAlbumsFailed = false
        qqDiscoverAlbumsJob = viewModelScope.launch {
            try {
                qqDiscoverAlbums = app.qq.discoverAlbums(refresh = force)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { qqDiscoverAlbumsFailed = true }
            finally { if (isActive) qqDiscoverAlbumsLoading = false }
        }
    }

    private fun clearQqDiscovery() {
        qqChartsJob?.cancel()
        qqDiscoverAlbumsJob?.cancel()
        qqSpotlightJob?.cancel()
        qqHomePlayJob?.cancel()
        qqDailySongs = emptyList()
        qqNewSongs = emptyList()
        qqCollectedPlaylist = null
        qqSpotlightLoading = false
        qqSpotlightLoaded = false
        qqCharts = emptyList(); qqChartsLoading = false; qqChartsFailed = false
        qqDiscoverAlbums = emptyList(); qqDiscoverAlbumsLoading = false; qqDiscoverAlbumsFailed = false
        qqVipInfo = CloudVipInfo(); qqSubscribedAlbums = emptyList(); qqPurchasedAlbums = emptyList(); qqPurchasedSongs = emptyList()
    }
    fun refreshQq() {
        if (!cloudEnabled || qqLoading) return
        val generation = qqGeneration
        val api = qqApiSnapshot()
        qqLoading = true; qqFailed = false
        qqJob = viewModelScope.launch {
            try {
                val hasUser = qqAccount != null || app.qq.userUin().isNotBlank() || app.qqCookie.isNotBlank()
                val mine = async { if (hasUser) runCatching { api.playlists().items }.getOrNull() else emptyList() }
                val rec = async { runCatching { api.recommendedPlaylists() }.getOrNull() }
                val vip = async { if (hasUser) runCatching { api.vipInfo() }.getOrNull() else CloudVipInfo() }
                val subAlbums = async { if (hasUser) runCatching { api.subscribedAlbums().items }.getOrNull() else emptyList() }
                val boughtAlbums = async { if (hasUser) runCatching { api.purchasedAlbums().items }.getOrNull() else emptyList() }
                val boughtSongs = async { if (hasUser) runCatching { api.purchasedSongs().items }.getOrNull() else emptyList() }
                val mineList = mine.await(); val recList = rec.await()
                val vipInfo = vip.await(); val subAlbumList = subAlbums.await()
                val boughtList = boughtAlbums.await(); val boughtSongList = boughtSongs.await()
                ensureActive()
                if (generation != qqGeneration) return@launch
                if (mineList == null && recList == null) { qqFailed = true; qqMessage = tr("qq_request_failed", "QQ音乐请求失败，请检查网络或服务地址") }
                else {
                    qqPlaylists = mineList.orEmpty()
                    qqRecommended = recList.orEmpty()
                    if (vipInfo != null) qqVipInfo = vipInfo
                    if (subAlbumList != null) qqSubscribedAlbums = subAlbumList
                    if (boughtList != null) qqPurchasedAlbums = boughtList
                    if (boughtSongList != null) qqPurchasedSongs = boughtSongList
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (generation == qqGeneration) qqFailed = true }
            finally { if (generation == qqGeneration) qqLoading = false }
        }
    }
    fun completeBodianLogin(value: BodianSession, onSuccess: () -> Unit = {}) {
        app.saveBodianSession(value)
        // 换账号后旧账号的精选快照作废。
        bodianDiscover = null
        app.bodianDiscoverCache.clear()
        bodianAccount = CloudAccount(
            userId = value.uid.toLongOrNull() ?: value.uid.hashCode().toLong(),
            nickname = value.nickname.ifBlank { "波点 ${value.uid}" },
            avatar = value.avatar,
        )
        refreshBodian()
        onSuccess()
    }

    fun logoutBodian() {
        app.clearBodianSession()
        bodianAccount = null
        bodianPlaylists = emptyList()
        bodianDiscover = null
        app.bodianDiscoverCache.clear()
    }

    /** 波点凭据是 uid/token，协议本身不做远端鉴权校验，重启后直接用本地会话恢复。 */
    private fun restoreBodianAccount() {
        val saved = app.bodianSession
        bodianAccount = if (saved.hasCredentials) {
            CloudAccount(
                userId = saved.uid.toLongOrNull() ?: saved.uid.hashCode().toLong(),
                nickname = saved.nickname.ifBlank { "波点 ${saved.uid}" },
                avatar = saved.avatar,
            )
        } else {
            null
        }
    }

    /** 波点账号的红心歌单与自建歌单。推荐内容另见 [refreshBodianDiscover]。 */
    fun refreshBodian() {
        if (!app.bodianSession.hasCredentials || bodianLoading) return
        bodianLoading = true
        viewModelScope.launch {
            try {
                val fond = cloudSection { app.bodian.fondPlaylist() }
                val mine = cloudSection { app.bodian.userPlaylists() }.orEmpty()
                bodianPlaylists = listOfNotNull(fond, *mine.toTypedArray())
                if (fond != null) {
                    val firstPage = cloudSection {
                        app.bodian.playlistTracks(fond.id.toString(), BodianApi.SOURCE_FOND, 0)
                    }
                    bodianLikedIds = firstPage?.songs?.mapTo(hashSetOf()) { it.id } ?: emptySet()
                    if (fond != null) {
                        bodianPlaylistTrackIds = bodianPlaylistTrackIds + (fond.id to bodianLikedIds)
                    }
                }
            } finally {
                bodianLoading = false
            }
        }
    }

    fun openBodianPlaylist(playlist: CloudPlaylist) = openCloudPlaylist(playlist)

    /** 读取歌单第一页曲目，供“收藏到歌单”面板判断歌曲是否已在歌单中。超过一页的部分判断不到。 */
    fun loadBodianPlaylistTrackIds(playlist: CloudPlaylist) {
        if (!app.bodianSession.hasCredentials || playlist.id in bodianPlaylistTrackIds || !bodianTrackLoading.add(playlist.id)) return
        viewModelScope.launch {
            try {
                val page = cloudSection { app.bodian.playlistTracks(playlist.id.toString(), bodianPlaylistSource(playlist), 0) }
                val ids = page?.songs?.mapTo(hashSetOf()) { it.id } ?: return@launch
                bodianPlaylistTrackIds = bodianPlaylistTrackIds + (playlist.id to ids)
            } finally {
                bodianTrackLoading.remove(playlist.id)
            }
        }
    }

    /** 把波点歌曲加入波点歌单。已在歌单里的歌曲会被跳过，不再重复提交。 */
    fun addSongsToBodianPlaylist(playlist: CloudPlaylist, tracks: List<Song>, complete: (Boolean) -> Unit = {}) {
        if (!app.bodianSession.hasCredentials) {
            error = tr("login_required", "请先登录波点音乐")
            complete(false)
            return
        }
        val known = bodianPlaylistTrackIds[playlist.id] ?: emptySet()
        val ids = tracks.filter { it.isBodian && it.id > 0L }.map { it.id }.distinct().filterNot { it in known }
        if (ids.isEmpty()) {
            complete(true)
            return
        }
        viewModelScope.launch {
            try {
                app.bodian.addTracks(playlist.id, ids)
                bodianPlaylistTrackIds = bodianPlaylistTrackIds + (playlist.id to (known + ids))
                if (playlist.specialType == 1) bodianLikedIds = bodianLikedIds + ids
                cloudContents.remove(contentKey(playlist))
                bodianPlaylists = bodianPlaylists.map {
                    if (it.id == playlist.id) it.copy(count = it.count + ids.size) else it
                }
                complete(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("bodian_add_failed", "波点收藏失败")
                complete(false)
            }
        }
    }

    /** 把波点歌曲从波点歌单移除。只发接口，不做本地猜测。 */
    fun removeSongsFromBodianPlaylist(playlist: CloudPlaylist, tracks: List<Song>, complete: (Boolean) -> Unit = {}) {
        if (!app.bodianSession.hasCredentials) {
            error = tr("login_required", "请先登录波点音乐")
            complete(false)
            return
        }
        val ids = tracks.filter { it.isBodian && it.id > 0L }.map { it.id }.distinct()
        if (ids.isEmpty()) {
            complete(false)
            return
        }
        viewModelScope.launch {
            try {
                app.bodian.removeTracks(playlist.id, ids)
                val idSet = ids.toHashSet()
                bodianPlaylistTrackIds = bodianPlaylistTrackIds + (playlist.id to ((bodianPlaylistTrackIds[playlist.id] ?: emptySet()) - idSet))
                if (playlist.specialType == 1) bodianLikedIds = bodianLikedIds - idSet
                // 已经打开的详情页持有的是这个 content 对象，光清缓存不会刷新界面，必须就地删掉这些歌。
                collectionDestinations.values.mapNotNull { it.cloud }
                    .filter { it.playlist.provider == PROVIDER_BODIAN && it.playlist.id == playlist.id }
                    .distinct()
                    .forEach { content ->
                        val before = content.songs.size
                        content.songs = content.songs.filterNot { it.id in idSet }
                        val removed = before - content.songs.size
                        if (removed > 0) {
                            content.total = (content.total - removed).coerceAtLeast(content.songs.size)
                            content.offset = (content.offset - removed).coerceAtLeast(content.songs.size)
                        }
                    }
                cloudContents.remove(contentKey(playlist))
                bodianPlaylists = bodianPlaylists.map {
                    if (it.id == playlist.id) it.copy(count = (it.count - ids.size).coerceAtLeast(0)) else it
                }
                complete(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("bodian_remove_failed", "波点移除失败")
                complete(false)
            }
        }
    }

    /** 波点首页的推荐内容。不登录也能拿到，登录后按账号个性化。 */
    fun refreshBodianDiscover(force: Boolean = false) {
        if (bodianDiscoverLoading) return
        // 冷启动先用上次的快照顶上；这一轮必须继续走网络，否则下面的守卫会让快照永久固化。
        val restoredFromSnapshot = bodianDiscover == null && restoreBodianDiscoverSnapshot()
        if (!force && !restoredFromSnapshot && bodianDiscover?.isEmpty == false) return
        bodianDiscoverLoading = true
        bodianDiscoverFailed = false
        viewModelScope.launch {
            try {
                val result = cloudSection { app.bodian.discover() }
                if (result != null) {
                    bodianDiscover = result
                    app.bodianDiscoverCache.save(bodianCacheUserId(), result)
                    bodianDiscoverFailed = result.isEmpty
                } else {
                    // 刷新失败时保留已有快照，不要把已经显示的卡片清空。
                    bodianDiscoverFailed = bodianDiscover?.isEmpty != false
                }
            } finally {
                bodianDiscoverLoading = false
            }
        }
    }

    private fun restoreBodianDiscoverSnapshot(): Boolean {
        val cached = app.bodianDiscoverCache.load(bodianCacheUserId()) ?: return false
        bodianDiscover = cached
        return true
    }

    private fun bodianCacheUserId(): Long =
        bodianAccount?.userId ?: app.bodianSession.uid.toLongOrNull() ?: 0L

    /** 个性化歌单不是真实歌单，只是一组歌曲，直接以现成曲目打开。 */
    fun openBodianFeatured(featured: BodianApi.BodianFeatured) {
        if (!cloudEnabled || featured.songs.isEmpty()) return
        val playlist = CloudPlaylist(0, featured.title, featured.songs.size, featured.artwork, provider = PROVIDER_BODIAN)
        val content = CloudPlaylistContent(playlist, "bodian_featured").apply {
            songs = featured.songs
            hasMore = false
        }
        pushCollection(
            MusicCollection("cloud:bodian:featured:${featured.index}", featured.title, "", featured.songs, featured.artwork),
            content,
        )
    }

    /**
     * 详情页下拉刷新：只重新请求这一组 AI 歌单，不去碰通用云端刷新。
     * 请求失败时保留现有歌曲，避免把已经显示的列表清空。
     */
    suspend fun refreshBodianFeatured(index: Int) {
        if (!cloudEnabled) return
        val item = runCatching { cloudSection { app.bodian.featuredPlaylist(index) } }.getOrNull() ?: return
        val current = bodianDiscover
        if (current != null) {
            bodianDiscover = BodianApi.BodianDiscover(
                featured = current.featured.map { if (it.index == item.index) item else it },
                groups = current.groups,
                singles = current.singles,
            )
            bodianDiscover?.let { app.bodianDiscoverCache.save(bodianCacheUserId(), it) }
        }
        val collectionKey = "cloud:bodian:featured:${item.index}"
        collectionDestinations.values.filter { it.collection.key == collectionKey }.forEach { destination ->
            destination.collection = destination.collection.copy(
                songs = item.songs,
                artwork = item.artwork,
            )
            destination.cloud?.let { content ->
                content.songs = item.songs
                content.offset = 0
                content.total = item.songs.size
                content.hasMore = false
                content.failed = false
                if (destination.id == activeCollectionId) cloudCollection = content
            }
            if (destination.id == activeCollectionId) collection = destination.collection
        }
    }

    /** 波点歌单取曲目时要带的 source 参数。红心歌单固定为 5，其余优先用歌单自己的 sourceType。 */
    private fun bodianPlaylistSource(playlist: CloudPlaylist): String =
        if (playlist.specialType == 1) BodianApi.SOURCE_FOND
        else playlist.sourceType.takeIf { it > 0 }?.toString() ?: "5"

    /** 波点红心写入账号的系统红心歌单（与官方 App 一致），不走本地收藏。 */
    private fun toggleBodianFavorite(song: Song) {
        if (!app.bodianSession.hasCredentials) {
            error = tr("login_required", "请先登录")
            return
        }
        if (!bodianLiking.add(song.id)) return
        viewModelScope.launch {
            try {
                val listId = bodianPlaylists.firstOrNull { it.specialType == 1 }?.id?.toString()
                    ?: app.bodian.fondPlaylist()?.id?.toString()
                if (listId == null) {
                    error = tr("bodian_no_fond", "找不到波点红心歌单")
                    return@launch
                }
                val liked = song.id in bodianLikedIds
                app.bodian.setLiked(song.id.toString(), !liked, listId)
                bodianLikedIds = if (liked) bodianLikedIds - song.id else bodianLikedIds + song.id
                bodianPlaylists = bodianPlaylists.map {
                    if (it.specialType == 1) {
                        it.copy(count = (it.count + if (liked) -1 else 1).coerceAtLeast(0))
                    } else {
                        it
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("bodian_like_failed", "波点收藏失败")
            } finally {
                bodianLiking.remove(song.id)
            }
        }
    }

    fun importLxSource(url: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                val source = app.lxSources.importUrl(url)
                onResult(true, source.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("AuraLxImport", "URL 导入失败: $url", e)
                error = e.message?.takeIf { it.isNotBlank() } ?: tr("lx_import_failed", "私有音源导入失败")
                onResult(false, "")
            }
        }
    }

    /** 更换已有音源的 URL：保留 id 与启用状态，下载或初始化失败时旧脚本原样保留。 */
    fun updateLxSourceUrl(id: String, url: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                val source = app.lxSources.updateUrl(id, url)
                onResult(true, source.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("lx_update_failed", "私有音源更换失败")
                onResult(false, "")
            }
        }
    }

    fun importLxScript(script: String, fallbackName: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                val source = app.lxSources.import(script, fallbackName = fallbackName)
                onResult(true, source.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("lx_import_failed", "私有音源导入失败")
                onResult(false, "")
            }
        }
    }

    fun recheckLxSource(id: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            try {
                app.lxSources.recheck(id)
                onResult(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("lx_check_failed", "私有音源检查失败")
                onResult(false)
            }
        }
    }

    fun setLxSourceEnabled(id: String, enabled: Boolean) = app.lxSources.setEnabled(id, enabled)
    fun removeLxSource(id: String) = app.lxSources.remove(id)
    fun pinLxSourceToTop(id: String) = app.lxSources.pinToTop(id)
    fun moveLxSourceUp(id: String) = app.lxSources.moveUp(id)
    fun moveLxSourceDown(id: String) = app.lxSources.moveDown(id)

    fun refreshLxSource(id: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                val updated = app.lxSources.refreshOnline(id)
                onResult(true, updated.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: tr("lx_update_failed", "刷新音源失败")
                error = msg
                onResult(false, msg)
            }
        }
    }

    fun measureLxLatency(id: String, onResult: (LxSpeedTestState) -> Unit = {}) {
        viewModelScope.launch {
            val result = app.lxSources.measureLatency(id)
            onResult(result)
        }
    }

    fun setAudioSourceRoutingMode(mode: AudioSourceRoutingMode) {
        updateSettings { it.copy(audioSourceRoutingMode = mode) }
        app.lxSources.clearCache()
        reloadCurrentQuality(null, null, manual = false)
    }

    fun completeQqOfficialLogin(sessionCookie: String, onSuccess: () -> Unit = {}) {
        if (!cloudEnabled || qqBusy) return
        qqAccountJob?.cancel(); qqJob?.cancel(); qqLoading = false
        val generation = ++qqGeneration
        qqBusy = true
        qqAccountJob = viewModelScope.launch {
            try {
                val user = QqMusicApi({ "" }, { "" }, { sessionCookie }).account()
                ensureActive()
                if (generation != qqGeneration) return@launch
                clearQqAccountContent()
                if (app.qqEndpoint.isNotBlank()) app.useQqOfficialService()
                app.saveQqAccount(user, sessionCookie)
                syncSavedQqAccounts()
                qqAccount = user
                qqMessage = tr("login_success", "登录成功")
                refreshQq()
                onSuccess()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation != qqGeneration) return@launch
                qqMessage = if (e is CloudApiException && e.status == 301) tr("session_expired", "登录已过期，请重新登录")
                else tr("qq_login_failed", "QQ音乐登录验证失败，请重试")
            } finally { if (generation == qqGeneration) qqBusy = false }
        }
    }
    fun logoutQq() {
        resetQqAccountWork()
        app.clearQqSession()
        syncSavedQqAccounts()
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        qqAccount = null; qqPlaylists = emptyList()
        qqMessage = ""
    }
    fun useQqOfficialService() {
        val changed = app.qqEndpoint.isNotBlank()
        if (changed) resetQqAccountWork()
        app.useQqOfficialService()
        syncSavedQqAccounts()
        if (changed) { qqAccount = null; qqPlaylists = emptyList() }
        qqMessage = tr("qq_official_mode", "已切换为QQ音乐官方连接")
        refreshQq()
    }
    fun configureQq(endpoint: String, uin: String, cookie: String): Boolean = runCatching {
        val normalized = endpoint.trim().takeIf { it.isNotEmpty() }?.let { NeteaseApi.normalizeEndpoint(it) }.orEmpty()
        resetQqAccountWork()
        app.saveQq(normalized, uin, cookie)
        syncSavedQqAccounts()
        qqAccount = null
        qqMessage = tr("api_saved", "服务地址已保存")
        if (cookie.isNotBlank() || uin.isNotBlank()) validateQqAccount()
        refreshQq()
    }.onFailure { qqMessage = tr("invalid_api", "请输入 HTTPS 地址；自建局域网服务可使用 HTTP") }.isSuccess

    private fun syncSavedQqAccounts() { savedQqAccounts = app.savedQqAccounts() }

    private fun qqApiSnapshot(): QqMusicApi {
        val endpoint = app.qqEndpoint; val uin = app.qqUin; val cookie = app.qqCookie
        return QqMusicApi({ endpoint }, { uin }, { cookie })
    }

    private fun validateQqAccount() {
        if (!cloudEnabled) return
        qqAccountJob?.cancel()
        val generation = qqGeneration
        val cookie = app.qqCookie
        val api = qqApiSnapshot()
        qqAccountJob = viewModelScope.launch {
            try {
                val user = api.account()
                ensureActive()
                if (generation != qqGeneration) return@launch
                if (cookie.isNotBlank()) app.saveQqAccount(user, cookie)
                syncSavedQqAccounts()
                qqAccount = user
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation == qqGeneration && e is CloudApiException && e.status == 301) {
                    resetQqAccountWork()
                    app.clearQqSession()
                    syncSavedQqAccounts()
                    qqAccount = null
                    qqMessage = tr("session_expired", "登录已过期，请重新登录")
                }
            }
        }
    }

    fun switchQqCloudAccount(userId: Long) {
        if (!cloudEnabled || savedQqAccounts.none { it.userId == userId } ||
            qqAccount?.userId == userId && app.qqCookie.isNotBlank()) return
        resetQqAccountWork()
        qqAccount = app.switchQqAccount(userId)?.toAccount()
        syncSavedQqAccounts()
        qqMessage = ""
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        refreshQq()
        validateQqAccount()
    }

    fun deleteQqCloudAccount(userId: Long) {
        val wasActive = app.activeStoredQqAccount()?.userId == userId
        if (wasActive) resetQqAccountWork()
        val next = app.removeQqAccount(userId)
        syncSavedQqAccounts()
        if (wasActive) {
            qqAccount = next?.toAccount()
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            qqMessage = if (next == null) tr("logged_out", "已退出登录") else ""
            refreshQq()
            if (next != null) validateQqAccount()
        }
    }

    private fun resetQqAccountWork() {
        qqGeneration++
        qqAccountJob?.cancel(); qqJob?.cancel()
        qqBusy = false; qqLoading = false; qqFailed = false
        clearQqAccountContent()
    }

    private fun clearQqAccountContent() {
        clearQqDiscovery()
        qqPlaylists = emptyList(); qqRecommended = emptyList()
        val ids = collectionDestinations.filterValues { it.cloud?.playlist?.provider == PROVIDER_QQ }.keys.toSet()
        ids.forEach { id ->
            collectionDestinations.remove(id)?.cloud?.let {
                it.job?.cancel(); it.albumsJob?.cancel(); it.albumTracksJob?.cancel()
            }
        }
        albumTracksCache.keys.removeAll { it.first == PROVIDER_QQ }
        attemptedAlbumTrackIds.removeAll { it.first == PROVIDER_QQ }
        subscribedAlbumStates = subscribedAlbumStates.filterKeys { !it.startsWith("cloud:album:qq:") }
        cloudContents.filterValues { it.playlist.provider == PROVIDER_QQ }.keys.toList().forEach { cloudContents.remove(it)?.job?.cancel() }
        if (cloudQueue?.playlist?.provider == PROVIDER_QQ) { cloudQueue?.job?.cancel(); cloudQueue = null }
        if (activeCollectionId in ids) {
            val previous = collectionDestinations.maxByOrNull { it.key }?.value
            collection = previous?.collection; cloudCollection = previous?.cloud; activeCollectionId = previous?.id ?: 0L
        }
        controller?.let { player ->
            if (player.currentMediaItem?.mediaId?.startsWith("cloud:qq:") == true) player.pause()
            for (index in player.mediaItemCount - 1 downTo 0) {
                if (player.getMediaItemAt(index).mediaId.startsWith("cloud:qq:")) player.removeMediaItem(index)
            }
        }
        if (searchCloud && settings.value.cloudSearchSource == "qq") submitSearch()
    }
    /** Pure local mode: stop every cloud job, drop cloud queue entries and forget in-memory cloud state. */
    private fun shutdownCloud() {
        leaveHeartbeat()
        cloudGeneration++
        cloudJob?.cancel(); qqGeneration++; qqAccountJob?.cancel(); qqJob?.cancel(); qqLoading = false; qqBusy = false
        clearQqDiscovery()
        queries.value.takeIf { it.cloud }?.let { searchCloud = false; submitSearch() }
        controller?.let { player ->
            val keep = (0 until player.mediaItemCount).filter { !songFor(player.getMediaItemAt(it)).cloud }
            if (keep.size != player.mediaItemCount) {
                if (current?.cloud == true) player.stop()
                for (index in (0 until player.mediaItemCount).reversed()) if (index !in keep) player.removeMediaItem(index)
            }
        }
        resetCloudPaging()
        cloudPlaylists = emptyList(); qqPlaylists = emptyList(); qqRecommended = emptyList(); cloudBusy = false
    }
    private var controller: MediaController? = null
    private val knownSongs = object : LinkedHashMap<String, Song>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Song>?): Boolean = size > 8192
    }
    private val artistArtworkCache = mutableStateMapOf<Long, String>()
    private val songArtistCache = mutableMapOf<String, List<SongArtist>>()
    private val cloudCreditsSongSeeds = mutableMapOf<Long, Song>()
    private val songCreditsCache = mutableMapOf<Long, SongCreditsData>()
    private val prefetchedArtists = mutableSetOf<Long>()
    private var lastCurrentKey: String? = null
    /** 本地文件已被外部删除或无法读取时，本次会话内不再把它当本地源使用，回退在线解析。 */
    private val brokenLocalUris = java.util.Collections.synchronizedSet(HashSet<String>())

    /** 本地已下载歌曲不解析，直接用下载记录填充档位与编码信息。 */
    private fun streamInfoOf(song: Song?): btm.m.auraplayer.playback.StreamInfo? {
        if (song == null) return null
        btm.m.auraplayer.playback.PlaybackStreams.forSong(song)?.let { return it }
        if (!song.cloud) return null
        val local = btm.m.auraplayer.download.MusicDownloads.findLocal(app, song) ?: return null
        if (local.uri in brokenLocalUris) return null
        val kbps = if (song.duration > 0L && local.sizeBytes > 0L) {
            ((local.sizeBytes * 8L) / song.duration).toInt()
        } else 0
        return btm.m.auraplayer.playback.StreamInfo(
            level = local.quality,
            codec = local.codec,
            bitrate = kbps,
            sampleRate = 0,
            resolvedBy = tr("local_audio", "本地音频"),
        )
    }

    private val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            current = player.currentMediaItem?.let(::songFor)
            if (current?.key != lastCurrentKey) {
                lastCurrentKey = current?.key
                qualityJob?.cancel()
                qualitySongKey = null
                qualityLoading = false
                qualityError = false
                availableQualities = emptyList()
                qualityDetails = emptyList()
                qualityProbeJob?.cancel()
                qualityProbeGeneration++
                qualityProbeLoading = false
                qualityProbeRows = emptyList()
                selectedProbeKey = null
                streamInfo = streamInfoOf(current)
            }
            queue = (0 until player.mediaItemCount).map { songFor(player.getMediaItemAt(it)) }
            queueIndex = player.currentMediaItemIndex
            playbackMode = when {
                originalHeartbeatQueue != null -> HEARTBEAT_PLAYBACK_MODE
                roamingModeActive -> ROAMING_PLAYBACK_MODE
                player.repeatMode == Player.REPEAT_MODE_ONE -> 2
                player.shuffleModeEnabled -> 1
                else -> 0
            }
            duration = player.duration.takeIf { it > 0 } ?: current?.duration ?: 0
            position = player.currentPosition.coerceAtLeast(0)
            audioFormat = player.currentTracks.groups.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected }
                ?.let { group -> (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat) }
            loadLyrics(current)
            if (current?.cloud == false) localAudioDetails = (localAudioBase ?: btm.m.auraplayer.playback.AudioDetails()).withFormat(audioFormat)
            playing = player.isPlaying
            playbackRequested = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            buffering = player.playbackState == Player.STATE_BUFFERING
            playbackSpeed = player.playbackParameters.speed
            cloudQueue?.takeIf { originalHeartbeatQueue == null && !roamingModeActive && !it.failed && player.currentMediaItemIndex >= player.mediaItemCount - 5 }
                ?.let { loadCloudSongs(it) }
            if (roamingModeActive && player.currentMediaItemIndex >= player.mediaItemCount - 2) {
                loadMoreRoamingSongs(player)
            }
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            knownSongs[mediaItem?.mediaId]?.let(history::record)
        }
        override fun onPlayerError(e: PlaybackException) {
            val player = controller
            val song = current
            val uri = player?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
            val local = if (song != null && song.cloud) btm.m.auraplayer.download.MusicDownloads.findLocal(app, song) else null
            if (player != null && song != null && local != null && uri == local.uri) {
                // 本地记录还在但文件已失效：本次会话不再用它，自动回退在线解析并保持进度。
                brokenLocalUris += local.uri
                val index = player.currentMediaItemIndex
                val pos = player.currentPosition
                val resume = player.playWhenReady
                streamInfo = null
                runCatching {
                    player.replaceMediaItem(index, mediaItem(song))
                    player.prepare()
                    player.playWhenReady = resume
                    if (pos > 0) player.seekTo(index, pos)
                }
                return
            }
            error = tr("playback_error", "播放失败，请检查文件、网络或歌曲播放权限")
        }
    }
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { refreshLibrary(debounce = true) }
    }
    init {
        app.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        future.addListener({
            runCatching { future.get() }.onSuccess { controller = it; it.addListener(listener); listener.onEvents(it, Player.Events(androidx.media3.common.FlagSet.Builder().build())) }
                .onFailure { error = tr("player_connect_error", "无法连接播放服务") }
        }, ContextCompat.getMainExecutor(app))
        viewModelScope.launch {
            while (isActive) {
                controller?.let { player ->
                    streamInfo = streamInfoOf(current)
                    position = player.currentPosition.coerceAtLeast(0)
                    duration = player.duration.takeIf { it > 0 } ?: current?.duration ?: 0
                    sleepRemaining = (playbackPreferences.sleepDeadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    sleepTimerEnd = PlaybackService.activeInstance?.sleepTimerEnd
                    sleepTimerPendingTrack = PlaybackService.activeInstance?.sleepTimerPendingTrack == true
                }
                delay(100)
            }
        }
        refreshLibrary()
        restoreAccount()
        restoreBodianAccount()
        if (bodianAccount != null) refreshBodian()
        refreshDownloadedSongs()
        downloadsPreferences.registerOnSharedPreferenceChangeListener(downloadsListener)
        viewModelScope.launch {
            app.llmTranslation.revision.drop(1).collect {
                lyricRepository.clear()
                btm.m.auraplayer.lyrics.LlmTranslator.clearMemoryCache()
                current?.let { activeSong ->
                    lyricKey = null
                    loadLyrics(activeSong)
                }
            }
        }
        searchHistory = history.searchHistory().take(settings.value.search.historyLimit)
        syncSearchStateToSettings(forceScope = true, forceCategory = true)
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            queries.debounce { settings.value.search.debounceMs.toLong() }.collectLatest { request ->
                searchJob?.cancel()
                searching = request.query.isNotBlank()
                try {
                    if (request.query.isBlank()) { searchHits = emptyList(); searchResults = emptyList(); searchHasMore = false }
                    else {
                        val page = if (request.cloud) cloudSearch(request.query, request.category, 0, request.source) else localSearch(request)
                        ensureActive()
                        if (request != queries.value) return@collectLatest
                        searchHits = page.items; searchHasMore = page.hasMore; cloudSearchOffset = page.nextOffset
                        searchResults = page.items.filter { it.kind == SearchCategory.SONG || it.kind == SearchCategory.LYRICS }.mapNotNull { it.song }
                        knownSongs.putAll(searchResults.associateBy { it.key })
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = tr("cloud_search_failed", "云端搜索失败，请重试") }
                finally { if (queries.value == request) searching = false }
            }
        }
    }
    fun dismissError() { error = null }
    fun localSong(uri: String): Song = songs.firstOrNull { it.uri == uri }
        ?: queue.firstOrNull { !it.cloud && it.uri == uri }
        ?: current?.takeIf { !it.cloud && it.uri == uri }
        ?: Song(0, "", "", "", uri = uri)

    fun localTagsSaved(song: Song, tags: btm.m.auraplayer.tags.AudioTagDocument) {
        val freshVersion = System.currentTimeMillis()
        val updatedArtwork = if (!song.cloud) {
            LocalAudioArtwork.bumpVersion(song.artwork, song.uri, freshVersion)
        } else {
            song.artwork
        }
        val updated = song.copy(title = tags[btm.m.auraplayer.tags.AudioTagField.TITLE],
            artist = tags[btm.m.auraplayer.tags.AudioTagField.ARTIST], album = tags[btm.m.auraplayer.tags.AudioTagField.ALBUM],
            composer = tags[btm.m.auraplayer.tags.AudioTagField.COMPOSER], albumArtist = tags[btm.m.auraplayer.tags.AudioTagField.ALBUM_ARTIST],
            year = tags[btm.m.auraplayer.tags.AudioTagField.YEAR].take(4).toIntOrNull() ?: 0,
            track = tags[btm.m.auraplayer.tags.AudioTagField.TRACK].toIntOrNull() ?: 0,
            artwork = updatedArtwork,
            modified = freshVersion / 1000L,
            artists = emptyList())
        knownSongs[song.key] = updated
        songs = songs.map { if (it.key == song.key) updated else it }
        queue = queue.map { if (it.key == song.key) updated else it }
        searchResults = searchResults.map { if (it.key == song.key) updated else it }
        songArtistCache.remove(song.key)
        lyricRepository.invalidate(song.key)
        if (current?.key == song.key) { current = updated; lyricKey = null; loadLyrics(updated) }
        controller?.let { player ->
            val playingNow = player.isPlaying
            val positionNow = player.currentPosition.coerceAtLeast(0)
            val currentWasEdited = player.currentMediaItem?.mediaId == song.key
            val currentIndex = player.currentMediaItemIndex
            // Tag sizes can change the byte offsets of the current audio stream. Reopen it
            // after writing, retaining its position and playback intent.
            if (currentWasEdited) player.stop()
            for (index in 0 until player.mediaItemCount) if (player.getMediaItemAt(index).mediaId == song.key) {
                player.replaceMediaItem(index, mediaItem(updated))
            }
            if (currentWasEdited) {
                player.prepare()
                player.seekTo(currentIndex, positionNow)
                if (playingNow) player.play()
            }
        }
        updateSortedSongs()
        refreshLibrary()
    }
    fun updateSettings(transform: (Appearance) -> Appearance) {
        val before = settings.value
        settings.update(transform)
        val after = settings.value
        if (before.heartbeatEnabled && !after.heartbeatEnabled) leaveHeartbeat()
        if (!before.cloudDisabled && after.cloudDisabled) shutdownCloud()
        else if (before.cloudDisabled && !after.cloudDisabled) { restoreAccount(); refreshQq() }
        val providerChanged = searchCloud && before.cloudSearchSource != after.cloudSearchSource
        if (before.search != after.search || before.cloudDisabled != after.cloudDisabled || providerChanged) {
            if (searchHistory.size > after.search.historyLimit) {
                val trimmed = searchHistory.take(after.search.historyLimit)
                searchHistory = trimmed
                history.saveSearchHistory(trimmed)
            }
            val scopeDefaultChanged = before.search.defaultScope != after.search.defaultScope
            val categoryDefaultChanged = before.search.defaultCategory != after.search.defaultCategory
            val scopeOrCategoryChanged = syncSearchStateToSettings(
                forceScope = scopeDefaultChanged && !after.search.rememberFilters,
                forceCategory = categoryDefaultChanged && !after.search.rememberFilters,
            )
            val localMatchChanged = !searchCloud && (
                before.search.localFields != after.search.localFields ||
                    before.search.multiKeyword != after.search.multiKeyword ||
                    before.search.ignoreCase != after.search.ignoreCase ||
                    before.search.prioritizeTitleMatch != after.search.prioritizeTitleMatch
                )
            val lyricSearchChanged = before.search.searchLyrics != after.search.searchLyrics
            if ((scopeOrCategoryChanged || localMatchChanged || providerChanged || lyricSearchChanged) &&
                searchQuery.isNotBlank()
            ) submitSearch()
        }
        if (before.whitelist != after.whitelist || before.blacklist != after.blacklist || before.filenameBlockRules != after.filenameBlockRules ||
            before.durationFilter != after.durationFilter || before.minimumSeconds != after.minimumSeconds) refreshLibrary(debounce = true)
    }
    fun refreshLibrary(debounce: Boolean = false, onComplete: ((Int) -> Unit)? = null) {
        hasPermission = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            if (debounce) delay(300)
            scanning = true
            try {
                val blockedUris = withContext(Dispatchers.IO) { blockedSongsStore.blockedUris() }
                val scanned = if (hasPermission) MediaLibrary(app).scan(settings.value, blockedUris) else emptyList()
                val manual = withContext(Dispatchers.IO) { ManualImportStore(app).load() }
                manualImportCount = manual.size
                val merged = mergeSongLists(scanned, manual).filterNot { it.uri in blockedUris }
                songs = merged
                updateSortedSongs()
                if (error == tr("scan_error", "读取音乐失败，请重新扫描")) error = null
                knownSongs.putAll(merged.associateBy { it.key })
                onComplete?.invoke(merged.size)
            } catch (e: CancellationException) { throw e }
            catch (_: SecurityException) {
                hasPermission = false
                val blockedUris = withContext(Dispatchers.IO) { blockedSongsStore.blockedUris() }
                val manual = withContext(Dispatchers.IO) { ManualImportStore(app).load() }.filterNot { it.uri in blockedUris }
                manualImportCount = manual.size
                songs = manual
                updateSortedSongs()
                knownSongs.putAll(manual.associateBy { it.key })
                onComplete?.invoke(manual.size)
            }
            catch (e: Exception) { android.util.Log.e("AuraMediaLibrary", "MediaStore scan failed", e); error = tr("scan_error", "读取音乐失败，请重新扫描") }
            finally { scanning = false }
        }
    }

    fun importManualSongs(drafts: List<ManualAudioDraft>, onComplete: (Int) -> Unit = {}) {
        if (drafts.isEmpty()) {
            onComplete(0)
            return
        }
        viewModelScope.launch {
            val (addedCount, manualSongs, blockedUris) = withContext(Dispatchers.IO) {
                val store = ManualImportStore(app)
                val count = store.addAll(drafts)
                Triple(count, store.load(), blockedSongsStore.blockedUris())
            }
            manualImportCount = manualSongs.size
            val merged = mergeSongLists(songs, manualSongs).filterNot { it.uri in blockedUris }
            songs = merged
            updateSortedSongs()
            knownSongs.putAll(merged.associateBy { it.key })
            onComplete(addedCount)
        }
    }

    fun scanFolder(treeUri: android.net.Uri, onComplete: (Int) -> Unit = {}) {
        hasPermission = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            scanning = true
            try {
                val blockedUris = withContext(Dispatchers.IO) { blockedSongsStore.blockedUris() }
                val result = MediaLibrary(app).scanTree(treeUri, settings.value, blockedUris)
                val manual = withContext(Dispatchers.IO) { ManualImportStore(app).load() }
                manualImportCount = manual.size
                val folderUris = result.folderSongs.mapTo(hashSetOf()) { it.uri }
                val retained = songs.filterNot { existing ->
                    if (existing.cloud || existing.uri in folderUris || existing.uri in blockedUris) return@filterNot true
                    if (result.volume.isNotBlank() && result.relativePrefix.isNotBlank()) {
                        val sameVolume = existing.volume.equals(result.volume, ignoreCase = true)
                        val normPath = LibraryFilter.normalize(existing.relativePath)
                        sameVolume && normPath.startsWith(result.relativePrefix, ignoreCase = true)
                    } else if (result.volume.isNotBlank() && result.relativePrefix.isEmpty()) {
                        existing.volume.equals(result.volume, ignoreCase = true)
                    } else {
                        false
                    }
                }
                val merged = mergeSongLists(retained + result.folderSongs, manual).filterNot { it.uri in blockedUris }
                songs = merged
                updateSortedSongs()
                if (error == tr("scan_error", "读取音乐失败，请重新扫描")) error = null
                knownSongs.putAll(merged.associateBy { it.key })
                onComplete(result.folderSongs.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("AuraMediaLibrary", "Partial folder scan failed", e)
                error = tr("scan_error", "读取音乐失败，请重新扫描")
            } finally {
                scanning = false
            }
        }
    }

    fun blockSong(song: Song) {
        blockSongs(listOf(song))
    }

    fun blockSongs(tracks: List<Song>) {
        val targets = tracks.filter { !it.cloud && it.uri.isNotBlank() }.distinctBy { it.uri }
        if (targets.isEmpty()) return
        val targetUris = targets.mapTo(hashSetOf()) { it.uri }
        val targetKeys = targets.mapTo(hashSetOf()) { it.key }
        songs = songs.filterNot { it.uri in targetUris }
        updateSortedSongs()
        searchResults = searchResults.filterNot { !it.cloud && it.uri in targetUris }
        searchHits = searchHits.filterNot { !it.cloud && it.song?.uri in targetUris }
        controller?.let { player ->
            if (player.currentMediaItem?.mediaId in targetKeys) player.pause()
            for (index in player.mediaItemCount - 1 downTo 0) {
                if (player.getMediaItemAt(index).mediaId in targetKeys) player.removeMediaItem(index)
            }
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                var latest: List<BlockedSong>? = null
                for (song in targets) {
                    val fileName = blockedSongsStore.resolveFileName(song)
                    latest = blockedSongsStore.add(song, fileName)
                }
                latest
            }
            if (updated != null) blockedSongs = updated
        }
    }

    fun unblockSong(uri: String) {
        if (uri.isBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                blockedSongsStore.remove(uri)
            }
            blockedSongs = updated
            refreshLibrary(debounce = false)
        }
    }

    fun resolveBlockedSongFileName(uri: String) {
        if (uri.isBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                val resolved = blockedSongsStore.resolveFileNameFromUri(uri)
                if (resolved.isNotBlank()) blockedSongsStore.updateFileName(uri, resolved) else null
            }
            if (updated != null) blockedSongs = updated
        }
    }

    private fun mergeSongLists(primary: List<Song>, secondary: List<Song>): List<Song> {
        val byUri = linkedMapOf<String, Song>()
        for (song in primary) byUri[song.uri] = song
        for (song in secondary) byUri.putIfAbsent(song.uri, song)
        val collator = java.text.Collator.getInstance()
        return byUri.values.sortedWith { first, second -> collator.compare(first.title, second.title) }
    }
    fun play(queue: List<Song>, start: Int = 0, shuffle: Boolean = false, sourceId: Long = 0L) {
        if (queue.isEmpty()) return
        val player = controller ?: run { error = tr("player_connecting", "播放服务正在连接，请稍后重试"); return }
        cancelHeartbeat()
        originalHeartbeatQueue = null
        roamingModeActive = false
        lastExitedRoamingAtMs = 0L
        roamingRefreshJob?.cancel()
        roamingLoadMoreJob?.cancel()
        if (playbackMode == HEARTBEAT_PLAYBACK_MODE || playbackMode == ROAMING_PLAYBACK_MODE) playbackMode = 0
        cloudQueue = null
        knownSongs.putAll(queue.associateBy { it.key })
        val items = queue.map { mediaItem(it, sourceId) }
        val startIndex = if (shuffle) items.indices.random() else start.coerceIn(0, items.lastIndex)
        if (shuffle) {
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.shuffleModeEnabled = true
            playbackMode = 1
        } else {
            playbackMode = when {
                player.repeatMode == Player.REPEAT_MODE_ONE -> 2
                player.shuffleModeEnabled -> 1
                else -> 0
            }
        }
        player.setMediaItems(items, startIndex, 0)
        player.prepare()
        player.play()
    }
    private fun mediaItem(song: Song): MediaItem = mediaItem(song, 0L, false, null)
    private fun mediaItem(
        song: Song,
        sourceId: Long = 0L,
        manualQuality: Boolean = false,
        qualityOverride: btm.m.auraplayer.playback.StreamQuality? = null,
        forcedChannel: ResolvedAudioChannel? = null,
    ): MediaItem {
        val targetQuality = qualityOverride ?: when {
            song.isQq -> qqQuality
            song.isLx -> lxQuality
            else -> neteaseQuality
        }
        val local = if (song.cloud) btm.m.auraplayer.download.MusicDownloads.findLocal(app, song) else null
        // 已下载歌曲一律直接播放本地文件，不因手动选择更高在线档位改走云端解析。
        val useLocal = local != null && local.uri !in brokenLocalUris
        val uri = when {
            useLocal -> local.uri
            song.cloud -> {
                val base = android.net.Uri.parse(song.uri)
                base.buildUpon().clearQuery().apply {
                    for (name in base.queryParameterNames) {
                        if (name !in setOf("quality", "manual", "t", "ar", "al", "d")) {
                            base.getQueryParameters(name).forEach { value -> appendQueryParameter(name, value) }
                        }
                    }
                    appendQueryParameter("quality", targetQuality.level)
                    if (manualQuality) appendQueryParameter("manual", "1")
                    forcedChannel?.let { channel ->
                        appendQueryParameter("force", if (channel == ResolvedAudioChannel.OFFICIAL) "official" else "private")
                    }
                    if (!song.isLx) {
                        if (song.title.isNotBlank()) appendQueryParameter("t", song.title)
                        if (song.artist.isNotBlank()) appendQueryParameter("ar", song.artist)
                        if (song.album.isNotBlank()) appendQueryParameter("al", song.album)
                        if (song.duration > 0L) appendQueryParameter("d", song.duration.toString())
                    }
                }.build().toString()
            }
            else -> song.uri
        }
        return MediaItem.Builder().setMediaId(song.key).setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).setAlbumTitle(song.album)
            .setExtras(android.os.Bundle().apply {
                putLong("albumId", song.albumId); putLong("artistId", song.artistId)
                putLong("sourceId", if (sourceId > 0L) sourceId else song.albumId)
                putString("artists", encodeSongArtists(song.artists))
                if (song.albumRemoteId.isNotEmpty()) putString("albumRemoteId", song.albumRemoteId)
            })
            .setDurationMs(song.duration).setArtworkUri(song.artwork.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse)).build()).build()
    }

    /** Retro home suggestions queue immediately after the current song. */
    fun playNext(tracks: List<Song>) {
        if (tracks.isEmpty()) return
        val player = controller ?: run { error = tr("player_connecting", "播放服务正在连接，请稍后重试"); return }
        knownSongs.putAll(tracks.associateBy { it.key })
        if (player.mediaItemCount == 0) { play(tracks); return }
        val next = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
        player.addMediaItems(next, tracks.map(::mediaItem))
        if (!player.isPlaying) {
            player.seekToDefaultPosition(next)
            player.prepare()
            player.play()
        }
    }
    private fun songFor(item: MediaItem): Song = knownSongs.getOrPut(item.mediaId) {
        val md = item.mediaMetadata
        val cloud = item.mediaId.startsWith("cloud:")
        val isQq = item.mediaId.startsWith("cloud:qq:")
        val isBodian = item.mediaId.startsWith("cloud:bodian:")
        val isLx = item.mediaId.startsWith("cloud:lx:")
        val itemUri = item.localConfiguration?.uri
        val cleanUri = when {
            !cloud -> item.mediaId.removePrefix("local:")
            // The LX uri carries the exact musicInfo payload; dropping the query breaks playback.
            isLx && itemUri != null -> itemUri.toString()
            itemUri != null && itemUri.scheme == "aura" -> itemUri.buildUpon().clearQuery().build().toString()
            isBodian -> "aura://bodian/${item.mediaId.removePrefix("cloud:bodian:")}"
            isLx -> itemUri?.toString().orEmpty()
            isQq -> "aura://qqmusic/${item.mediaId.removePrefix("cloud:qq:")}"
            else -> "aura://netease/${item.mediaId.removePrefix("cloud:")}"
        }
        val numericId = item.mediaId.removePrefix("cloud:bodian:").removePrefix("cloud:qq:")
            .removePrefix("cloud:").toLongOrNull()
            ?: item.mediaId.hashCode().toLong()
        Song(numericId,
            md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), md.albumTitle?.toString().orEmpty(),
            albumId = md.extras?.getLong("albumId") ?: 0L, artistId = md.extras?.getLong("artistId") ?: 0L,
            duration = item.mediaMetadata.durationMs ?: 0,
            uri = cleanUri,
            artwork = md.artworkUri?.toString().orEmpty(), cloud = cloud,
            artists = decodeSongArtists(md.extras?.getString("artists")),
            provider = when {
                isBodian -> PROVIDER_BODIAN
                isLx -> PROVIDER_LX
                isQq -> PROVIDER_QQ
                else -> ""
            }, albumRemoteId = md.extras?.getString("albumRemoteId").orEmpty(),
            lxPlatform = if (isLx) cleanUri.substringAfter("aura://lx/", "").substringBefore('/') else "",
            lxRemoteId = if (isLx) cleanUri.substringAfterLast('/').substringBefore('?') else "")
    }
    private fun loadLyrics(song: Song?) {
        if (lyricKey == song?.key) return
        audioJob?.cancel(); localAudioBase = null; localAudioDetails = null
        if (song != null && !song.cloud) audioJob = viewModelScope.launch {
            val detail = withContext(Dispatchers.IO) { btm.m.auraplayer.playback.AudioDetails.inspect(app, song) }
            if (current?.key == song.key) { localAudioBase = detail; localAudioDetails = detail.withFormat(audioFormat) }
        }
        lyricKey = song?.key; lyricJob?.cancel(); lyrics = emptyList(); resolvedLyricsVariant = null; hasDualTranslationSources = false; lyricsLoading = song != null
        if (song == null) return
        lyricJob = viewModelScope.launch {
            try {
                lyricRepository.resolveLyrics(song).collect { resolved ->
                    resolvedLyricsVariant = resolved
                    hasDualTranslationSources = resolved.hasDualTranslationSources
                    lyrics = resolved.select(lyricTranslationSource)
                    if (lyrics.isNotEmpty()) lyricsLoading = false
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("AuraLyrics", "Lyrics lookup failed", e) }
            finally { if (lyricKey == song.key) lyricsLoading = false }
        }
    }
    fun lyricsOptions(translation: Boolean, pronunciation: Boolean) {
        showTranslation = translation; showPronunciation = pronunciation
        playbackPreferences.translation = translation; playbackPreferences.pronunciation = pronunciation
    }
    fun changeLyricTranslationSource(source: btm.m.auraplayer.playback.LyricTranslationSource) {
        lyricTranslationSource = source
        playbackPreferences.translationSource = source
        resolvedLyricsVariant?.let { lyrics = it.select(source) }
        app.floatingLyricsController.notifyTranslationSourceChanged()
        app.hyperIslandLyricsController.notifyTranslationSourceChanged()
    }
    internal suspend fun generateCurrentLlmTranslation(
        song: Song,
        config: LlmTranslationConfig,
        additionalStylePrompt: String,
    ): Boolean {
        if (current?.key != song.key || lyricKey != song.key) return false
        val resolved = resolvedLyricsVariant ?: return false
        val translated = LlmTranslator.translate(
            songKey = song.key,
            songTitle = song.title,
            artist = song.artist,
            albumTitle = song.album,
            lines = resolved.primaryLines,
            config = config,
            apiKey = app.llmTranslation.apiKeyFor(config.provider),
            cacheRoot = app.cacheDir,
            forceRefresh = true,
            additionalStylePrompt = additionalStylePrompt,
        ) ?: return false
        val updated = resolved.copy(llmLines = translated)
        if (current?.key == song.key && lyricKey == song.key) {
            lyricJob?.cancel()
            resolvedLyricsVariant = updated
            hasDualTranslationSources = updated.hasDualTranslationSources
            lyrics = updated.select(lyricTranslationSource)
            lyricsLoading = false
        }
        app.floatingLyricsController.updateResolvedLyrics(song.key, updated)
        app.hyperIslandLyricsController.updateResolvedLyrics(song.key, updated)
        lyricRepository.updateResolvedLyrics(song.key, updated)
        return true
    }

    private val llmRegenerationEvents = Channel<LlmRegenerationNotice>(Channel.BUFFERED)
    internal val llmRegenerationNotices = llmRegenerationEvents.receiveAsFlow()
    internal var llmRegenerationInProgress by mutableStateOf(false)
        private set
    internal var llmRegenerationRevision by mutableIntStateOf(0)
        private set

    internal fun regenerateLlmTranslation(entry: LlmTranslationCacheEntry, prompt: String): Boolean {
        if (llmRegenerationInProgress) return false
        val store = app.llmTranslation
        val config = store.state.value
        val apiKey = store.apiKeyFor(config.provider)
        if (!config.enabled || apiKey.isBlank() || config.activeModel().isBlank()) {
            llmRegenerationEvents.trySend(LlmRegenerationNotice(LlmRegenerationStatus.SetupRequired, entry.songTitle))
            return false
        }

        llmRegenerationInProgress = true
        llmRegenerationEvents.trySend(LlmRegenerationNotice(LlmRegenerationStatus.Started, entry.songTitle))
        viewModelScope.launch {
            val updated = try {
                LlmTranslator.regenerateCachedEntry(
                    entry = entry,
                    config = config,
                    apiKey = apiKey,
                    cacheRoot = app.cacheDir,
                    additionalStylePrompt = prompt,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                llmRegenerationInProgress = false
            }
            val status = if (updated != null) {
                llmRegenerationRevision++
                notifyLlmTranslationCacheChanged()
                LlmRegenerationStatus.Succeeded
            } else {
                LlmRegenerationStatus.Failed
            }
            llmRegenerationEvents.trySend(LlmRegenerationNotice(status, entry.songTitle))
        }
        return true
    }

    fun notifyLlmTranslationCacheChanged(songKey: String? = null) {
        LlmTranslator.clearMemoryCache()
        if (songKey == null) lyricRepository.clear() else lyricRepository.invalidate(songKey)
        current?.let { activeSong ->
            if (songKey == null || activeSong.key == songKey) {
                lyricKey = null
                loadLyrics(activeSong)
            }
        }
    }
    fun seekTo(value: Long) { controller?.seekTo(value.coerceIn(0L, duration.coerceAtLeast(0))); position = value.coerceIn(0L, duration.coerceAtLeast(0)) }
    fun queueTo(index: Int) { controller?.let { if (index in 0 until it.mediaItemCount) { it.seekToDefaultPosition(index); it.play() } } }
    fun removeQueue(index: Int) { controller?.let { if (index in 0 until it.mediaItemCount) it.removeMediaItem(index) } }
    fun moveQueue(from: Int, to: Int) { controller?.let {
        if (from in 0 until it.mediaItemCount && to in 0 until it.mediaItemCount && from != to) it.moveMediaItem(from, to)
    } }
    fun cyclePlaybackMode() {
        val player = controller ?: return
        when {
            originalHeartbeatQueue != null -> leaveHeartbeat()
            heartbeatLoading -> cancelHeartbeat().also { setListRepeat(player) }
            roamingModeActive -> {
                roamingModeActive = false
                lastExitedRoamingAtMs = android.os.SystemClock.elapsedRealtime()
                playbackMode = 0
                setListRepeat(player)
            }
            playbackMode == 0 -> { player.repeatMode = Player.REPEAT_MODE_ALL; player.shuffleModeEnabled = true }
            playbackMode == 1 -> { player.shuffleModeEnabled = false; player.repeatMode = Player.REPEAT_MODE_ONE }
            lastExitedRoamingAtMs > 0L && android.os.SystemClock.elapsedRealtime() - lastExitedRoamingAtMs <= 10_000L -> {
                lastExitedRoamingAtMs = 0L
                roamingModeActive = true
                playbackMode = ROAMING_PLAYBACK_MODE
                setListRepeat(player)
            }
            cloudEnabled && settings.value.heartbeatEnabled && account != null && current?.netease == true -> {
                lastExitedRoamingAtMs = 0L
                enterHeartbeat(player)
            }
            else -> {
                lastExitedRoamingAtMs = 0L
                setListRepeat(player)
            }
        }
    }

    private fun setListRepeat(player: Player) {
        player.shuffleModeEnabled = false
        player.repeatMode = Player.REPEAT_MODE_ALL
    }
    fun refreshQualities() {
        val song = current?.takeIf { it.cloud } ?: return
        qualityJob?.cancel()
        val sameSong = qualitySongKey == song.key
        qualityJob = viewModelScope.launch {
            qualityLoading = true; qualityError = false
            if (!sameSong) {
                availableQualities = emptyList()
                qualityDetails = emptyList()
            }
            qualitySongKey = song.key
            val streamFallback = streamInfo?.let { stream ->
                btm.m.auraplayer.playback.StreamQuality.entries.firstOrNull { it.level == stream.level }?.let {
                    listOf(btm.m.auraplayer.playback.CloudQuality(it, btm.m.auraplayer.playback.AudioDetails(
                        codec = stream.codec, sampleRate = stream.sampleRate, bits = stream.bits, bitrate = stream.bitrate)))
                }
            }.orEmpty()
            try {
                val fetched = when {
                    song.isQq -> app.qq.qualityDetails(song.qqMid())
                    // 波点只有三档音质，无需请求服务端；走网易云接口只会拿到错误。
                    // 落雪：档位由音源脚本声明，参数为标称值，用于下拉里展示真实编码 / 位深。
                    song.isLx -> app.lxSources.qualitiesFor(song.lxPlatformFromUri()).map { quality ->
                        btm.m.auraplayer.playback.CloudQuality(
                            quality.stream,
                            btm.m.auraplayer.playback.AudioDetails(
                                quality.codec, quality.sampleRate, quality.bits, quality.bitrate,
                            ),
                        )
                    }
                    song.isBodian -> listOf(
                        btm.m.auraplayer.playback.CloudQuality(
                            btm.m.auraplayer.playback.StreamQuality.STANDARD,
                            btm.m.auraplayer.playback.AudioDetails("MP3", 0, 0, 128_000),
                        ),
                        btm.m.auraplayer.playback.CloudQuality(
                            btm.m.auraplayer.playback.StreamQuality.HIGH,
                            btm.m.auraplayer.playback.AudioDetails("MP3", 0, 0, 320_000),
                        ),
                        btm.m.auraplayer.playback.CloudQuality(
                            btm.m.auraplayer.playback.StreamQuality.LOSSLESS,
                            btm.m.auraplayer.playback.AudioDetails("FLAC", 0, 0, 0),
                        ),
                    )
                    else -> app.api.qualityDetails(song.id)
                }
                // The stream endpoint can already have resolved a usable level while
                // detail returns no catalogue (this is common for guest/DRM tracks).
                val levels = if (fetched.isNotEmpty()) fetched else streamFallback
                if (current?.key == song.key) { qualityDetails = levels; availableQualities = levels.map { it.quality } }
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (current?.key == song.key) {
                    qualityError = true
                    if (qualityDetails.isEmpty() && streamFallback.isNotEmpty()) {
                        qualityDetails = streamFallback
                        availableQualities = streamFallback.map { it.quality }
                    }
                }
            }
            finally { if (current?.key == song.key) qualityLoading = false }
        }
    }
    /** 音源优选页：并发探测官方各档与私有源各档，记录实测格式、码率、耗时与失败原因。 */
    private data class ProbeCandidate(
        val key: String,
        val sourceName: String,
        val channel: ResolvedAudioChannel,
        val level: String,
        val label: String,
        val declared: String,
    )

    private fun probeLevelLabel(level: String): String = when (level.lowercase()) {
        "standard" -> tr("quality_quick_standard", "标准 128k")
        "higher" -> tr("quality_quick_higher", "较高 192k")
        "exhigh" -> tr("quality_quick_high", "极高 320k")
        "lossless" -> tr("quality_quick_lossless", "无损 FLAC")
        else -> LxQualities.of(level).label
    }

    private fun probeDeclaredSummary(audio: btm.m.auraplayer.playback.AudioDetails?): String {
        if (audio == null) return ""
        val bitrate = audio.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }
        val codec = audio.codec.takeIf { it.isNotBlank() }
        return listOfNotNull(codec, bitrate).joinToString(" · ")
    }

    fun probeQualitySources() {
        val song = current?.takeIf { it.cloud || it.isLx } ?: return
        val startKey = song.key
        qualityProbeJob?.cancel()
        val generation = ++qualityProbeGeneration
        qualityProbeLoading = true
        qualityProbeJob = viewModelScope.launch {
            try {
                val candidates = mutableListOf<ProbeCandidate>()
                val officialName = when {
                    song.isQq -> "QQ 音乐官方"
                    song.isBodian -> "波点音乐官方"
                    else -> "网易云音乐官方"
                }
                val details = qualityDetails
                if (details.isNotEmpty()) {
                    details.forEach { cloud ->
                        val level = cloud.quality.level
                        candidates += ProbeCandidate(
                            key = "official:$level",
                            sourceName = officialName,
                            channel = ResolvedAudioChannel.OFFICIAL,
                            level = level,
                            label = probeLevelLabel(level),
                            declared = probeDeclaredSummary(cloud.audio),
                        )
                    }
                } else {
                    availableQualities.forEach { quality ->
                        candidates += ProbeCandidate(
                            key = "official:${quality.level}",
                            sourceName = officialName,
                            channel = ResolvedAudioChannel.OFFICIAL,
                            level = quality.level,
                            label = probeLevelLabel(quality.level),
                            declared = "",
                        )
                    }
                }
                val lxName = currentLxSourceName().ifBlank { "私有音源" }
                currentLxQualityOptions().forEach { quality ->
                    candidates += ProbeCandidate(
                        key = "private:${quality.level}",
                        sourceName = lxName,
                        channel = ResolvedAudioChannel.PRIVATE,
                        level = quality.level,
                        label = quality.label,
                        declared = quality.detail,
                    )
                }
                if (generation == qualityProbeGeneration) selectedProbeKey = null
                if (candidates.isEmpty()) {
                    if (generation == qualityProbeGeneration) qualityProbeRows = emptyList()
                    return@launch
                }
                // 先占位显示“检测中…”，每完成一条就用实测结果替换对应行，不再等全部结束才显示。
                val slots = MutableList(candidates.size) { index ->
                    val candidate = candidates[index]
                    QualityProbeRow(
                        key = candidate.key,
                        sourceName = candidate.sourceName,
                        channel = candidate.channel,
                        requestedLevel = candidate.level,
                        requestedLabel = candidate.label,
                        declaredSummary = candidate.declared,
                        pending = true,
                    )
                }
                if (generation == qualityProbeGeneration) qualityProbeRows = slots.toList()
                // 重新检测时清空旧的失败记忆，避免命中缓存式跳过。
                runCatching { app.audioRouter.clearFailureMemory() }
                val probeGate = Semaphore(4)
                coroutineScope {
                    candidates.forEachIndexed { index, candidate ->
                        launch(Dispatchers.IO) {
                            val row = probeGate.withPermit { probeSingleCandidate(song, candidate) }
                            withContext(Dispatchers.Main) {
                                if (generation != qualityProbeGeneration || current?.key != startKey) return@withContext
                                slots[index] = row
                                qualityProbeRows = slots.toList()
                            }
                        }
                    }
                }
                if (generation != qualityProbeGeneration || current?.key != startKey) return@launch
                val rows = slots.toList()
                val bestRank = rows.filter { it.ok && !it.isTrial }
                    .maxOfOrNull { AudioSourceRoutingEngine.qualityRankOf(it.actualLevel) } ?: -1
                val bestRow = if (bestRank < 0) null else rows
                    .filter { it.ok && !it.isTrial && AudioSourceRoutingEngine.qualityRankOf(it.actualLevel) == bestRank }
                    .minByOrNull { it.elapsedMs }
                qualityProbeRows = rows.map { row ->
                    row.copy(best = bestRow != null && row.key == bestRow.key)
                }
            } finally {
                if (generation == qualityProbeGeneration) qualityProbeLoading = false
            }
        }
    }

    private suspend fun probeSingleCandidate(
        song: Song,
        candidate: ProbeCandidate,
    ): QualityProbeRow {
        val query = app.audioRouter.queryFromSong(song, candidate.level, candidate.channel)
        val outcome = app.audioRouter.probeCandidateBlocking(query)
        val probe = outcome.probe
        val stream = outcome.stream
        val actualLevel = probe?.level?.takeIf { it.isNotBlank() }
            ?: stream?.streamInfo?.level.orEmpty()
        return QualityProbeRow(
            key = candidate.key,
            sourceName = candidate.sourceName,
            channel = candidate.channel,
            requestedLevel = candidate.level,
            requestedLabel = candidate.label,
            declaredSummary = candidate.declared,
            actualLevel = actualLevel,
            codec = probe?.codec?.takeIf { it.isNotBlank() }
                ?: stream?.streamInfo?.codec.orEmpty(),
            bitrate = probe?.bitrate?.takeIf { it > 0 }
                ?: stream?.streamInfo?.bitrate ?: 0,
            sampleRate = probe?.sampleRate?.takeIf { it > 0 }
                ?: stream?.streamInfo?.sampleRate ?: 0,
            bits = probe?.bits?.takeIf { it > 0 }
                ?: stream?.streamInfo?.bits ?: 0,
            contentLength = probe?.contentLength ?: 0L,
            elapsedMs = outcome.elapsedMs,
            isTrial = probe?.isTrial == true || stream?.isTrial == true,
            ok = outcome.error.isBlank() && stream != null,
            error = outcome.error,
        )
    }

    /** 音源优选页点选检测结果：标记为使用中并在页内直接试听（按原档位映射播放器档位并强制对应通道）。 */
    fun selectQualityProbeRow(row: QualityProbeRow) {
        if (row.pending) return
        selectedProbeKey = row.key
        val stream = StreamQuality.entries.firstOrNull { it.level == row.requestedLevel }
            ?: LxQualities.of(row.requestedLevel).stream
        selectQualityForCurrent(stream, row.channel)
    }

    val wifiQualityPreference: btm.m.auraplayer.playback.StreamQuality?
        get() = playbackPreferences.wifiQuality

    val manualQualityActive: Boolean
        get() = controller?.currentMediaItem?.localConfiguration?.uri?.getQueryParameter("manual") == "1"

    /** 播放地址里请求的档位，用于和实际档位比对判断是否被平台降级。 */
    fun requestedStreamQualityLevel(): String? =
        controller?.currentMediaItem?.localConfiguration?.uri?.getQueryParameter("quality")

    /**
     * 把档位名转成显示用的枚举。官方档位名直接匹配；私有音源档位名（128k、320k、flac 等）走 LX 档位表换算。
     * 两边都不认识时返回 null，由调用方直接显示原始档位名。
     */
    private fun streamQualityOf(level: String): btm.m.auraplayer.playback.StreamQuality? =
        btm.m.auraplayer.playback.StreamQuality.entries.firstOrNull { it.level == level }
            // 私有音源档位名（128k、320k、flac 等）走 LX 档位表换算；表里也没有的名字由 of() 兜底，此处只认已知档位。
            ?: btm.m.auraplayer.data.LxQualities.knownLevels[level]?.stream

    /**
     * 实际播放的档位。解码器出声后以它读到的编码和码率为准，否则退回解析结果。
     * 平台可能静默降级（请求无损实际给 320k），解析结果不一定是真实档位。
     * 返回值 first 为枚举，second 为无法映射到枚举时的原始档位名。
     */
    fun actualStreamQuality(): Pair<btm.m.auraplayer.playback.StreamQuality?, String?> {
        val resolvedLevel = streamInfo?.level?.takeIf { it.isNotBlank() }
        val resolved = resolvedLevel?.let(::streamQualityOf)
        val format = audioFormat ?: return resolved to resolvedLevel?.takeIf { resolved == null }
        val mime = format.sampleMimeType
        val bitrate = format.averageBitrate
        // 无损编码直接判定为无损档；有损编码需要可信码率才能分档，码率为 0 时不参与判断。
        val measured = when {
            mime == "audio/flac" || mime == "audio/alac" -> btm.m.auraplayer.playback.StreamQuality.LOSSLESS
            bitrate > 0 -> when {
                bitrate >= 256_000 -> btm.m.auraplayer.playback.StreamQuality.HIGH
                bitrate >= 160_000 -> btm.m.auraplayer.playback.StreamQuality.HIGHER
                else -> btm.m.auraplayer.playback.StreamQuality.STANDARD
            }
            else -> null
        } ?: return resolved to resolvedLevel?.takeIf { resolved == null }
        // 只有实测明显低于解析档位时才采信实测；解析档位不低于实测时保留解析结果，避免把 Hi-Res 误判成降级。
        val resolvedIndex = resolved?.let { btm.m.auraplayer.playback.StreamQuality.entries.indexOf(it) } ?: -1
        val measuredIndex = btm.m.auraplayer.playback.StreamQuality.entries.indexOf(measured)
        return if (measuredIndex < resolvedIndex) measured to null else resolved to resolvedLevel?.takeIf { resolved == null }
    }

    fun currentResolvedChannel(): ResolvedAudioChannel {
        val resolvedBy = streamInfo?.resolvedBy.orEmpty()
        if (resolvedBy.contains("私有")) return ResolvedAudioChannel.PRIVATE
        return if (current?.isLx == true) ResolvedAudioChannel.PRIVATE else ResolvedAudioChannel.OFFICIAL
    }

    fun currentLxQualityOptions(): List<LxQuality> {
        val song = current ?: return emptyList()
        val platform = when {
            song.isLx -> song.lxPlatformFromUri()
            song.isQq -> LxPlatforms.QQ
            song.isBodian -> LxPlatforms.KUWO
            else -> LxPlatforms.NETEASE
        }
        return app.lxSources.supportedQualities(platform).map(LxQualities::of)
    }

    fun currentLxSourceName(): String {
        val song = current ?: return ""
        val platform = when {
            song.isLx -> song.lxPlatformFromUri()
            song.isQq -> LxPlatforms.QQ
            song.isBodian -> LxPlatforms.KUWO
            else -> LxPlatforms.NETEASE
        }
        return app.lxSources.resolvingSource(platform)?.name.orEmpty()
    }

    private fun reloadCurrentQuality(
        quality: btm.m.auraplayer.playback.StreamQuality?,
        channel: ResolvedAudioChannel?,
        manual: Boolean,
    ) {
        val player = controller ?: return
        val song = current ?: return
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val resume = player.playWhenReady
        if (song.isQq) btm.m.auraplayer.playback.PlaybackStreams.qqRecords.remove(song.qqMid())
        else if (song.netease) btm.m.auraplayer.playback.PlaybackStreams.records.remove(song.id)
        streamInfo = null
        player.replaceMediaItem(
            index,
            mediaItem(song, manualQuality = manual, qualityOverride = quality, forcedChannel = channel),
        )
        player.prepare()
        player.playWhenReady = resume
        position.takeIf { it > 0 }?.let { player.seekTo(index, it) }
    }

    /** 管理页点选：本次强制对应通道与档位，不被 Wi-Fi 期望或全局路由模式改写。 */
    fun selectQualityForCurrent(value: btm.m.auraplayer.playback.StreamQuality, channel: ResolvedAudioChannel) {
        reloadCurrentQuality(value, channel, manual = true)
    }

    fun setWifiQuality(value: btm.m.auraplayer.playback.StreamQuality?) {
        playbackPreferences.wifiQuality = value
        val player = controller ?: return
        if (btm.m.auraplayer.data.NetworkTrafficPolicy.isMetered(app)) return
        if (player.currentMediaItem?.localConfiguration?.uri?.getQueryParameter("manual") == "1") return
        reloadCurrentQuality(null, null, manual = false)
    }

    fun selectQuality(value: btm.m.auraplayer.playback.StreamQuality) {
        val player = controller
        val activeSong = current
        val activeIsQq = activeSong?.isQq == true
        val activeDefault = when {
            activeIsQq -> qqQuality
            activeSong?.isLx == true -> lxQuality
            else -> neteaseQuality
        }
        val currentUriQuality = player?.currentMediaItem?.localConfiguration?.uri?.getQueryParameter("quality")
        val actualLevel = streamInfo?.level
        val metered = btm.m.auraplayer.data.NetworkTrafficPolicy.isMetered(app)
        val cappedByCellular = metered && cellularQuality != null && value.ordinal > cellularQuality!!.ordinal
        val needsReload = activeDefault != value ||
            (activeSong?.cloud == true && (currentUriQuality != value.level || (actualLevel != null && actualLevel != value.level))) ||
            cappedByCellular
        if (!needsReload) return
        if (activeIsQq) {
            qqQuality = value
            playbackPreferences.qqQuality = value
        } else if (activeSong?.isLx == true) {
            lxQuality = value
            playbackPreferences.lxQuality = value
        } else {
            neteaseQuality = value
            playbackPreferences.neteaseQuality = value
        }
        if (player == null) return
        activeSong?.let { active ->
            if (active.isQq) btm.m.auraplayer.playback.PlaybackStreams.qqRecords.remove(active.qqMid())
            else if (active.netease) btm.m.auraplayer.playback.PlaybackStreams.records.remove(active.id)
            streamInfo = null
        }
        val index = player.currentMediaItemIndex
        val pos = player.currentPosition
        val resume = player.playWhenReady
        // Replace cloud URIs so ExoPlayer resolves the newly requested level, preserving queue/time.
        val items = (0 until player.mediaItemCount).map { i ->
            val itemSong = songFor(player.getMediaItemAt(i))
            mediaItem(itemSong, manualQuality = itemSong.isQq == activeIsQq, qualityOverride = if (itemSong.isQq == activeIsQq) value else null)
        }
        if (items.isNotEmpty()) { player.setMediaItems(items, index.coerceIn(items.indices), pos); player.prepare(); player.playWhenReady = resume }
    }
    fun changeNeteaseQuality(value: btm.m.auraplayer.playback.StreamQuality) {
        if (neteaseQuality == value) return
        neteaseQuality = value
        playbackPreferences.neteaseQuality = value
        applyDefaultQualityToQueue(targetIsQq = false, value = value)
    }
    fun changeQqQuality(value: btm.m.auraplayer.playback.StreamQuality) {
        if (qqQuality == value) return
        qqQuality = value
        playbackPreferences.qqQuality = value
        applyDefaultQualityToQueue(targetIsQq = true, value = value)
    }
    private fun applyDefaultQualityToQueue(targetIsQq: Boolean, value: btm.m.auraplayer.playback.StreamQuality) {
        val player = controller ?: return
        if (player.mediaItemCount == 0) return
        val index = player.currentMediaItemIndex
        val currentSong = player.currentMediaItem?.let(::songFor)
        val currentMatches = currentSong?.cloud == true && currentSong.isQq == targetIsQq
        if (currentMatches) {
            currentSong?.let { active ->
                if (active.isQq) btm.m.auraplayer.playback.PlaybackStreams.qqRecords.remove(active.qqMid())
                else if (active.netease) btm.m.auraplayer.playback.PlaybackStreams.records.remove(active.id)
                streamInfo = null
            }
            val pos = player.currentPosition
            val resume = player.playWhenReady
            val items = (0 until player.mediaItemCount).map { i -> mediaItem(songFor(player.getMediaItemAt(i))) }
            player.setMediaItems(items, index.coerceIn(items.indices), pos)
            player.prepare()
            player.playWhenReady = resume
        } else {
            for (i in 0 until player.mediaItemCount) {
                val itemSong = songFor(player.getMediaItemAt(i))
                if (itemSong.cloud && itemSong.isQq == targetIsQq) {
                    player.replaceMediaItem(i, mediaItem(itemSong, qualityOverride = value))
                }
            }
        }
    }
    fun changeCellularQuality(value: btm.m.auraplayer.playback.StreamQuality?) {
        cellularQuality = value
        playbackPreferences.cellularQuality = value
    }
    fun changeWifiOnlyMotionCover(enabled: Boolean) {
        wifiOnlyMotionCover = enabled
        playbackPreferences.wifiOnlyMotionCover = enabled
    }
    fun changeAudioCacheMaxMb(mb: Int) {
        val clamped = mb.coerceIn(512, 8192)
        audioCacheMaxMb = clamped
        playbackPreferences.audioCacheMaxMb = clamped
        viewModelScope.launch(Dispatchers.IO) {
            btm.m.auraplayer.playback.PlaybackAudioCache.trimToLimit(app, clamped * 1024L * 1024L)
        }
    }
    fun togglePlayback() { controller?.let { if (it.playWhenReady) it.pause() else it.play() } }
    fun pausePlayback() { controller?.let { if (it.playWhenReady || it.isPlaying) it.pause() } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun enqueueNext(song: Song) {
        val player = controller ?: run { error = tr("player_connecting", "播放服务正在连接，请稍后重试"); return }
        if (player.mediaItemCount == 0) { play(listOf(song)); return }
        knownSongs[song.key] = song
        player.addMediaItem((player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount), mediaItem(song))
    }
    fun enqueue(song: Song) {
        val player = controller ?: run { error = tr("player_connecting", "播放服务正在连接，请稍后重试"); return }
        knownSongs[song.key] = song
        player.addMediaItem(mediaItem(song))
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }
    fun enqueueAll(tracks: List<Song>): Boolean {
        if (tracks.isEmpty()) return false
        val player = controller ?: run { error = tr("player_connecting", "播放服务正在连接，请稍后重试"); return false }
        knownSongs.putAll(tracks.associateBy { it.key })
        player.addMediaItems(tracks.map(::mediaItem))
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        return true
    }
    fun refreshDownloadedSongs() {
        downloadRefreshJob?.cancel()
        downloadRefreshJob = viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                btm.m.auraplayer.download.MusicDownloads.downloadedSongs(app) to
                    btm.m.auraplayer.download.MusicDownloads.downloadedMarkerKeys(app)
            }
            downloadedSongs = snapshot.first
            downloadedMarkerKeys = snapshot.second
        }
    }

    fun isDownloadedMarked(song: Song): Boolean =
        if (song.cloud) song.key in downloadedMarkerKeys else song.uri in downloadedMarkerKeys

    fun localDownloadFor(song: Song): btm.m.auraplayer.download.LocalDownload? =
        btm.m.auraplayer.download.MusicDownloads.findLocal(app, song)

    fun localDownloadForCurrent(): btm.m.auraplayer.download.LocalDownload? {
        val song = current ?: return null
        // 读取状态，确保下载完成刷新列表时 Compose 能重新计算本地音频标识。
        downloadedSongs.size
        if (!song.cloud) return btm.m.auraplayer.download.MusicDownloads.findLocal(app, song)
        val local = btm.m.auraplayer.download.MusicDownloads.findLocal(app, song) ?: return null
        if (manualQualityActive) {
            val requested = requestedStreamQualityLevel()
            if (requested != null && btm.m.auraplayer.download.MusicDownloads.qualityRank(requested) >
                btm.m.auraplayer.download.MusicDownloads.qualityRank(local.quality)) return null
        }
        return local
    }

    private fun expectedDownloadQuality(song: Song): StreamQuality {
        val downloadPreferences = btm.m.auraplayer.download.DownloadPreferences(app)
        val base = downloadPreferences.targetQualityOrNull() ?: when {
            song.isQq -> qqQuality
            song.isLx -> lxQuality
            else -> neteaseQuality
        }
        val metered = btm.m.auraplayer.data.NetworkTrafficPolicy.isMetered(app)
        return playbackPreferences.effectiveQuality(base, metered)
    }

    private val pendingDownloadKeys: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * 只负责建任务和唤醒下载队列，音源解析、下载、转码全部交给后台队列。
     * 退出页面或进程被杀后任务仍保留在下载管理里。
     */
    fun enqueueDownloads(
        tracks: List<Song>,
        quality: StreamQuality?,
        onFinished: (succeeded: Int, failed: Int, skipped: Int) -> Unit = { _, _, _ -> },
    ) {
        val unique = tracks.filter { it.cloud }.distinctBy { it.key }
        val queued = mutableListOf<Song>()
        var skipped = tracks.size - unique.size
        for (song in unique) {
            if (pendingDownloadKeys.add(song.key)) queued += song else skipped++
        }
        if (queued.isEmpty()) {
            onFinished(0, 0, skipped)
            return
        }
        viewModelScope.launch {
            var succeeded = 0
            var failed = 0
            try {
                withContext(Dispatchers.IO) {
                    queued.forEach { song ->
                        try {
                            val target = quality ?: expectedDownloadQuality(song)
                            btm.m.auraplayer.download.MusicDownloads.begin(app, song, target)
                            succeeded++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed++
                        }
                    }
                }
                if (succeeded > 0) btm.m.auraplayer.download.DownloadCoordinator.ensurePump(app)
            } finally {
                queued.forEach { pendingDownloadKeys.remove(it.key) }
                refreshDownloadedSongs()
            }
            onFinished(succeeded, failed, skipped)
        }
    }

    fun pauseDownloadTask(id: Long) = btm.m.auraplayer.download.MusicDownloads.pause(app, id)
    fun resumeDownloadTask(id: Long) = btm.m.auraplayer.download.MusicDownloads.resume(app, id)
    fun cancelDownloadTask(id: Long) = btm.m.auraplayer.download.MusicDownloads.cancel(app, id)
    fun pauseAllDownloads() = btm.m.auraplayer.download.MusicDownloads.pauseAll(app)
    fun resumeAllDownloads() = btm.m.auraplayer.download.MusicDownloads.resumeAll(app)
    fun cancelAllDownloads() = btm.m.auraplayer.download.MusicDownloads.cancelAll(app)
    fun retryDownloadTask(task: btm.m.auraplayer.download.DownloadTask) =
        btm.m.auraplayer.download.MusicDownloads.retry(app, task.id)
    fun removeFailedDownloadTask(id: Long) = btm.m.auraplayer.download.MusicDownloads.removeFailed(app, id)

    fun deleteDownloadedRecord(record: btm.m.auraplayer.download.LocalDownload) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                btm.m.auraplayer.download.MusicDownloads.deleteCompleted(app, listOf(record))
            }
            refreshDownloadedSongs()
        }
    }

    fun cleanupDuplicateDownloads(records: List<btm.m.auraplayer.download.LocalDownload>) {
        if (records.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                btm.m.auraplayer.download.MusicDownloads.deleteCompleted(app, records)
            }
            refreshDownloadedSongs()
        }
    }

    fun clearCompletedDownloads() {
        viewModelScope.launch {
            val records = withContext(Dispatchers.IO) {
                btm.m.auraplayer.download.MusicDownloads.completedRecords(app)
            }
            withContext(Dispatchers.IO) {
                btm.m.auraplayer.download.MusicDownloads.deleteCompleted(app, records)
            }
            refreshDownloadedSongs()
        }
    }

    fun changePlaybackSpeed(value: Float) {
        if (value !in listOf(.5f, .75f, 1f, 1.5f, 2f, 3f)) return
        controller?.setPlaybackSpeed(value)
        playbackPreferences.speed = value; playbackSpeed = value
    }
    fun setSleepTimer(minutes: Int) {
        val service = PlaybackService.activeInstance
        if (service != null) {
            service.setSleepCountdown(minutes)
            sleepTimerEnd = service.sleepTimerEnd
            sleepTimerPendingTrack = service.sleepTimerPendingTrack
        } else {
            sleepTimerEnd = null
            sleepTimerPendingTrack = false
            playbackPreferences.sleepMinutes = minutes
            playbackPreferences.sleepPendingTrack = false
            playbackPreferences.sleepDeadline =
                if (minutes > 0) android.os.SystemClock.elapsedRealtime() + minutes * 60_000L else 0L
        }
        sleepRemaining = (playbackPreferences.sleepDeadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }
    internal fun setSleepTimerEnd(target: SleepTimerEnd) {
        val service = PlaybackService.activeInstance ?: return
        service.setSleepTimerEnd(target)
        sleepTimerEnd = service.sleepTimerEnd
        sleepTimerPendingTrack = service.sleepTimerPendingTrack
        sleepRemaining = (playbackPreferences.sleepDeadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }
    fun download(song: Song, quality: btm.m.auraplayer.playback.StreamQuality, complete: (Boolean) -> Unit) {
        enqueueDownloads(listOf(song), quality) { succeeded, _, _ -> complete(succeeded > 0) }
    }
    fun downloadSongs(
        tracks: List<Song>,
        quality: btm.m.auraplayer.playback.StreamQuality,
        complete: (succeeded: Int, failed: Int) -> Unit,
    ) {
        enqueueDownloads(tracks, quality) { succeeded, failed, _ -> complete(succeeded, failed) }
    }
    fun openSongAlbum(song: Song) = openSongCatalog(song, false)
    fun openSongArtist(song: Song) = openSongCatalog(song, true)
    fun openSongArtist(song: Song, artist: SongArtist) {
        if (song.netease && artist.artwork.isNotBlank()) artistArtworkCache[artist.id] = artist.artwork
        openSongArtist(song.copy(artist = artist.name, artistId = artist.id, artists = listOf(artist)))
    }
    fun rememberSongForCredits(song: Song) {
        if (song.cloud && song.id > 0L) cloudCreditsSongSeeds[song.id] = song
    }
    fun findCloudSongForCredits(songId: Long): Song? {
        if (songId <= 0L) return null
        return cloudCreditsSongSeeds[songId]
            ?: current?.takeIf { it.cloud && it.id == songId }
            ?: knownSongs["cloud:$songId"]
            ?: queue.firstOrNull { it.cloud && it.id == songId }
            ?: collection?.songs?.firstOrNull { it.cloud && it.id == songId }
            ?: cloudCollection?.songs?.firstOrNull { it.cloud && it.id == songId }
            ?: cloudRecentSongs.firstOrNull { it.cloud && it.id == songId }
            ?: cloudRankPreviewSongs.firstOrNull { it.cloud && it.id == songId }
    }
    suspend fun loadSongCredits(songId: Long, forceRefresh: Boolean = false): SongCreditsData {
        if (!forceRefresh) songCreditsCache[songId]?.let { return it }
        if (findCloudSongForCredits(songId)?.isQq == true) throw java.io.IOException("UNSUPPORTED")
        val data = app.api.songCredits(songId, findCloudSongForCredits(songId))
        songCreditsCache[songId] = data
        return data
    }
    suspend fun resolveSongArtists(song: Song): List<SongArtist> = coroutineScope {
        if (song.isQq) return@coroutineScope song.creditedArtists()
        val credits = if (song.cloud) songArtistCache[song.key] ?: song.artists.ifEmpty {
            try { app.api.songArtists(song.id) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        }.ifEmpty { song.creditedArtists() }.also { if (it.all { artist -> artist.id > 0 }) songArtistCache[song.key] = it }
        else song.creditedArtists()
        credits.map { artist -> async {
            if (!song.cloud) {
                val local = songs.firstOrNull { it.artist.equals(artist.name, ignoreCase = true) }
                artist.copy(id = local?.artistId ?: artist.id, artwork = local?.artwork.orEmpty())
            } else {
                val cached = artistArtworkCache[artist.id]
                val artwork = cached ?: artist.artwork.takeIf(String::isNotBlank) ?: if (artist.id > 0) try {
                    app.api.artistArtwork(artist.id)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { "" } else ""
                if (artwork.isNotBlank()) {
                    artistArtworkCache[artist.id] = artwork
                    if (prefetchedArtists.add(artist.id)) SingletonImageLoader.get(app).enqueue(
                        ImageRequest.Builder(app).data(artwork).size(512).build())
                }
                artist.copy(artwork = artwork)
            }
        } }.awaitAll()
    }
    private fun openSongCatalog(song: Song, artist: Boolean) {
        val id = if (artist) song.artistId else song.albumId
        val credit = if (artist && song.isQq) song.artists.firstOrNull { it.id == id } else null
        val title = if (artist) credit?.name ?: song.artist else song.album
        val source = if (artist) "artist" else "album"
        val nextKey = "${if (song.cloud) "cloud:" else ""}$source:${if (song.isQq) "qq:" else ""}$id"
        if (collection?.key == nextKey || song.cloud && (!cloudEnabled || id <= 0)) return
        if (!song.cloud) {
            val tracks = songs.filter { if (artist) if (id > 0) it.artistId == id else it.creditedArtists().any { credit -> credit.name.equals(title, true) }
                else if (id > 0) it.albumId == id else it.album == title }
            pushCollection(MusicCollection(nextKey, title, song.artist, tracks, song.artwork), null)
        } else if (id > 0) {
            val artwork = when {
                !artist -> song.artwork
                song.isQq -> credit?.artwork.orEmpty()
                else -> artistArtworkCache[id].orEmpty()
            }
            val remoteId = if (artist) credit?.remoteId.orEmpty() else song.albumRemoteId
            val content = CloudPlaylistContent(CloudPlaylist(id, title, 0, artwork, provider = song.provider), source, remoteId)
            pushCollection(MusicCollection(nextKey, title, song.artist, emptyList(), artwork), content)
            loadCloudSongs(content)
        }
    }
    private fun pushCollection(value: MusicCollection, content: CloudPlaylistContent?) {
        val id = ++collectionSerial
        collectionDestinations[id] = CollectionDestination(id, value, content)
        collection = value; cloudCollection = content; activeCollectionId = id
    }
    fun openCollection(value: MusicCollection) { pushCollection(value, null) }
    fun closeCollection(id: Long) {
        val removed = collectionDestinations.remove(id)
        val cloud = removed?.cloud
        if (cloud != null && collectionDestinations.values.none { it.cloud === cloud }) {
            cloud.albumsJob?.cancel()
            cloud.albumTracksJob?.cancel()
            if (cloud !== cloudQueue && cloud.source != "playlist") cloud.job?.cancel()
        }
        val previous = collectionDestinations.maxByOrNull { it.key }?.value
        collection = previous?.collection; cloudCollection = previous?.cloud; activeCollectionId = previous?.id ?: 0L
    }
    fun openDirectory(value: MusicDirectory) { directory = value }
    fun closeDirectory() { directory = null }
    /** QQ 与波点都用负数键避开网易云的正数 ID，两者再用不同的偏移区分。 */
    private fun contentKey(playlist: CloudPlaylist) = when (playlist.provider) {
        PROVIDER_QQ -> -playlist.id
        PROVIDER_BODIAN -> -(playlist.id + 10_000_000_000L)
        else -> playlist.id
    }
    fun openCloudPlaylist(playlist: CloudPlaylist) {
        if (!cloudEnabled) return
        val contentKey = contentKey(playlist)
        cloudContents[contentKey]?.let { old ->
            if (!old.loading && (old.playlist.count != playlist.count ||
                    old.loadedAt > 0 && System.currentTimeMillis() - old.loadedAt > CloudMetadataCache.FRESH_MS)) {
                cloudContents.remove(contentKey)
            }
        }
        val content = cloudContents.getOrPut(contentKey) { CloudPlaylistContent(playlist) }
        // Keep only a few visited playlists in RAM. Their pages remain in the disk cache.
        while (cloudContents.size > 8) {
            val old = cloudContents.entries.firstOrNull { it.value !== content && it.value !== cloudQueue } ?: break
            old.value.job?.cancel(); cloudContents.remove(old.key)
        }
        pushCollection(MusicCollection(
            when {
                playlist.provider == PROVIDER_QQ -> "cloud:qq:${playlist.id}"
                playlist.provider == PROVIDER_BODIAN -> "cloud:bodian:${playlist.id}"
                else -> "cloud:${playlist.id}"
            },
            playlist.name, "", content.songs, playlist.artwork,
        ), content)
        if (content.songs.isEmpty() && !content.failed) loadCloudSongs(content)
    }

    fun openCloudHomeItem(item: CloudHomeItem) {
        if (item.actionId <= 0L) return
        when (item.actionType.ifBlank { item.kind }) {
            "playlist" -> openCloudPlaylist(CloudPlaylist(item.actionId, item.title, 0, item.artwork))
            "album" -> openSongAlbum(Song(item.actionId, "", "", item.title, albumId = item.actionId, uri = "", artwork = item.artwork, cloud = true))
            "artist" -> openSongArtist(Song(item.actionId, "", item.title, "", artistId = item.actionId, uri = "", artwork = item.artwork, cloud = true))
            "song" -> viewModelScope.launch { runCatching { app.api.songDetail(item.actionId) }.getOrNull()?.let { play(listOf(it)) } }
        }
    }
    fun playCloudHomeItem(item: CloudHomeItem) {
        if (!cloudEnabled) return
        when (item.actionType.ifBlank { item.kind }) {
            "playlist" -> {
                val playlist = CloudPlaylist(item.actionId, item.title, 0, item.artwork)
                val key = contentKey(playlist)
                val cached = cloudContents[key]?.takeIf {
                    it.songs.isNotEmpty() && !(it.loadedAt > 0 && System.currentTimeMillis() - it.loadedAt > CloudMetadataCache.FRESH_MS)
                }
                if (cached != null) {
                    playCollection(cached.songs, 0, cached)
                    return
                }
                val content = CloudPlaylistContent(playlist)
                cloudContents[key] = content
                val generation = cloudGeneration
                cloudHomePlayJob?.cancel()
                cloudHomePlayJob = viewModelScope.launch {
                    try {
                        val page = app.api.playlistSongs(playlist.id)
                        ensureActive()
                        if (generation != cloudGeneration) return@launch
                        content.songs = page.items
                        content.offset = page.nextOffset
                        content.loadedAt = System.currentTimeMillis()
                        content.hasMore = page.hasMore
                        page.total?.let { content.total = it }
                        if (page.total == null) content.total = maxOf(content.total, content.songs.size)
                        knownSongs.putAll(page.items.associateBy { it.key })
                        if (page.items.isNotEmpty()) playCollection(page.items, 0, content)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { if (generation == cloudGeneration) cloudFailure(e) }
                }
            }
            "album" -> {
                val generation = cloudGeneration
                cloudHomePlayJob?.cancel()
                cloudHomePlayJob = viewModelScope.launch {
                    try {
                        val catalog = app.api.albumPage(item.actionId)
                        ensureActive()
                        if (generation == cloudGeneration && catalog.page.items.isNotEmpty()) play(catalog.page.items, 0)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { if (generation == cloudGeneration) cloudFailure(e) }
                }
            }
            "song" -> {
                val generation = cloudGeneration
                cloudHomePlayJob?.cancel()
                cloudHomePlayJob = viewModelScope.launch {
                    runCatching { app.api.songDetail(item.actionId) }.getOrNull()?.let {
                        if (generation == cloudGeneration) play(listOf(it))
                    }
                }
            }
        }
    }
    fun openCloudChart(chart: NeteaseChartItem, title: String) {
        if (!cloudEnabled) return
        val resolvedTitle = title.ifBlank { chart.spec.defaultTitle }
        when (chart.spec.source) {
            NeteaseChartSource.PLAYLIST -> {
                openCloudPlaylist(CloudPlaylist(chart.spec.id, resolvedTitle, 0, chart.artwork))
            }
            NeteaseChartSource.STYLE_TAG -> {
                val playlist = CloudPlaylist(chart.spec.id, resolvedTitle, 0, chart.artwork)
                val cacheKey = -(1_000_000_000_000L + chart.spec.id)
                cloudContents[cacheKey]?.let { old ->
                    if (!old.loading && old.loadedAt > 0 && System.currentTimeMillis() - old.loadedAt > CloudMetadataCache.FRESH_MS) {
                        cloudContents.remove(cacheKey)
                    }
                }
                val content = cloudContents.getOrPut(cacheKey) { CloudPlaylistContent(playlist, source = "style_chart") }
                while (cloudContents.size > 8) {
                    val old = cloudContents.entries.firstOrNull { it.value !== content && it.value !== cloudQueue } ?: break
                    old.value.job?.cancel(); cloudContents.remove(old.key)
                }
                pushCollection(
                    MusicCollection("cloud:style:${chart.spec.id}", resolvedTitle, "", content.songs, chart.artwork),
                    content,
                )
                if (content.songs.isEmpty() && !content.failed) loadCloudSongs(content)
            }
        }
    }

    fun playCloudChart(chart: NeteaseChartItem, title: String) {
        if (!cloudEnabled) return
        val resolvedTitle = title.ifBlank { chart.spec.defaultTitle }
        when (chart.spec.source) {
            NeteaseChartSource.PLAYLIST -> {
                playCloudHomeItem(
                    CloudHomeItem(
                        id = chart.spec.id,
                        title = resolvedTitle,
                        artwork = chart.artwork,
                        kind = "playlist",
                        actionType = "playlist",
                        actionId = chart.spec.id,
                    ),
                )
            }
            NeteaseChartSource.STYLE_TAG -> {
                val playlist = CloudPlaylist(chart.spec.id, resolvedTitle, 0, chart.artwork)
                val cacheKey = -(1_000_000_000_000L + chart.spec.id)
                val cached = cloudContents[cacheKey]?.takeIf {
                    it.songs.isNotEmpty() && !(it.loadedAt > 0 && System.currentTimeMillis() - it.loadedAt > CloudMetadataCache.FRESH_MS)
                }
                if (cached != null) {
                    playCollection(cached.songs, 0, cached)
                    return
                }
                val content = CloudPlaylistContent(playlist, source = "style_chart")
                cloudContents[cacheKey] = content
                val generation = cloudGeneration
                cloudHomePlayJob?.cancel()
                cloudHomePlayJob = viewModelScope.launch {
                    try {
                        val page = app.api.styleChartSongs(chart.spec.id)
                        ensureActive()
                        if (generation != cloudGeneration) return@launch
                        content.songs = page.items
                        content.offset = page.nextOffset
                        content.loadedAt = System.currentTimeMillis()
                        content.hasMore = page.hasMore
                        page.total?.let { content.total = it }
                        if (page.total == null) content.total = maxOf(content.total, content.songs.size)
                        knownSongs.putAll(page.items.associateBy { it.key })
                        if (page.items.isNotEmpty()) playCollection(page.items, 0, content)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { if (generation == cloudGeneration) cloudFailure(e) }
                }
            }
        }
    }

    fun loadMoreCloudSongs() { cloudCollection?.let { loadCloudSongs(it) } }
    fun loadMoreCloudSongsFor(content: CloudPlaylistContent) { loadCloudSongs(content) }
    private fun qqChartContent(chart: QqChart) = CloudPlaylistContent(chart.playlist, "qq_chart", chart.period)

    internal fun playQqChart(chart: QqChart) = playQqHomeCollection(qqChartContent(chart))

    internal fun playQqHomePlaylist(playlist: CloudPlaylist) = playQqHomeCollection(CloudPlaylistContent(playlist))

    private fun playQqHomeCollection(content: CloudPlaylistContent) {
        if (!cloudEnabled) return
        qqHomePlayJob?.cancel()
        loadCloudSongs(content, onLoaded = { tracks -> playCollection(tracks, 0, content) })
        qqHomePlayJob = content.job
    }

    internal fun openQqChart(chart: QqChart) {
        if (!cloudEnabled) return
        val playlist = chart.playlist
        val content = qqChartContent(chart)
        pushCollection(MusicCollection("cloud:qq:chart:${playlist.id}", playlist.name, "", emptyList(), playlist.artwork), content)
        loadCloudSongs(content)
    }
    fun refreshCloudSongs() {
        val destination = collectionDestinations[activeCollectionId] ?: return
        refreshCloudSongs(destination)
    }
    private fun refreshCloudSongs(destination: CollectionDestination, force: Boolean = false) {
        val old = destination.cloud ?: return
        if ((!force && old.loading) || old.source == "qq_spotlight") return
        val content = CloudPlaylistContent(old.playlist, old.source, old.remoteId)
        if (old.source == "playlist") cloudContents[contentKey(old.playlist)] = content
        else if (old.source == "style_chart") cloudContents[-(1_000_000_000_000L + old.playlist.id)] = content
        if (old !== cloudQueue) old.job?.cancel()
        destination.cloud = content
        if (destination.id == activeCollectionId) cloudCollection = content
        loadCloudSongs(content, refresh = true)
    }
    private fun loadCloudSongs(
        content: CloudPlaylistContent,
        refresh: Boolean = false,
        onLoaded: ((List<Song>) -> Unit)? = null,
    ) {
        if (!cloudEnabled || content.loading || !content.hasMore) return
        if (content.source == NETEASE_CLOUD_DRIVE_SOURCE && account?.userId != content.playlist.id) return
        val generation = cloudGeneration
        val isQq = content.playlist.provider == PROVIDER_QQ
        val isBodian = content.playlist.provider == PROVIDER_BODIAN
        val qqSessionGeneration = qqGeneration
        val remoteId = content.remoteId.ifBlank { content.playlist.id.toString() }
        val rankType = if (listeningRankWeek) 1 else 0
        content.loading = true; content.failed = false
        content.job = viewModelScope.launch {
            try {
                val catalog = when (content.source) {
                    "album" -> if (isQq) app.qq.albumPage(remoteId, content.offset, refresh) else app.api.albumPage(content.playlist.id)
                    "artist" -> if (isQq) app.qq.artistPage(remoteId, content.offset, refresh) else app.api.artistPage(content.playlist.id, content.offset)
                    else -> null
                }
                val page = catalog?.page ?: when (content.source) {
                    "rank" -> app.api.listeningRank(content.playlist.id, rankType).let { CloudPage(it, it.size, false, it.size) }
                    "recent" -> app.api.recentSongs(limit = 100).let { CloudPage(it, it.size, false, it.size) }
                    NETEASE_CLOUD_DRIVE_SOURCE -> app.api.cloudDriveSongs(content.offset)
                    "radio" -> app.api.radioPrograms(content.playlist.id, content.offset)
                    "style_chart" -> app.api.styleChartSongs(content.playlist.id, content.offset, refresh = refresh)
                    "qq_chart" -> app.qq.chartSongs(content.playlist.id, content.remoteId, content.offset, refresh)
                    else -> when {
                        isBodian -> {
                            val source = bodianPlaylistSource(content.playlist)
                            app.bodian.playlistTracks(remoteId, source, content.offset)
                                .let { bodianPage ->
                                    // total 用接口给的真实总数，不能拿本页条数顶替，否则详情页会少显示后面的歌。
                                    CloudPage(
                                        bodianPage.songs,
                                        content.offset + bodianPage.songs.size,
                                        bodianPage.hasMore,
                                        bodianPage.total,
                                    )
                                }
                        }
                        isQq -> app.qq.playlistSongs(content.playlist.id, content.offset, refresh = refresh)
                        else -> app.api.playlistSongs(content.playlist.id, content.offset, refresh = refresh)
                    }
                }
                ensureActive()
                if (generation != cloudGeneration || isQq && qqSessionGeneration != qqGeneration) return@launch
                if (content.source == "rank" && rankType == 0) cloudRankPreviewSongs = page.items
                if (content.source == "recent") cloudRecentSongs = page.items
                if (catalog != null) collectionDestinations.values.filter { it.cloud === content }.forEach { destination ->
                    destination.collection = destination.collection.copy(
                        title = catalog.title.ifBlank { destination.collection.title }, artwork = catalog.artwork.ifBlank { destination.collection.artwork })
                    if (destination.id == activeCollectionId) collection = destination.collection
                }
                catalog?.info?.let { content.catalog = it }
                val existing = content.songs.mapTo(hashSetOf()) { it.key }
                val newSongs = page.items.distinctBy { it.key }.filterNot { it.key in existing }
                content.songs = content.songs + newSongs
                content.offset = page.nextOffset
                content.loadedAt = System.currentTimeMillis()
                content.hasMore = page.hasMore
                page.total?.let { content.total = it }
                if (page.total == null) content.total = maxOf(content.total, content.songs.size)
                // 波点歌单数量以接口实时总数为准，回写给外层卡片，避免卡片和详情页对不上。
                if (isBodian) {
                    val counted = content.total
                    if (bodianPlaylists.any { it.id == content.playlist.id && it.count != counted }) {
                        bodianPlaylists = bodianPlaylists.map {
                            if (it.id == content.playlist.id) it.copy(count = counted) else it
                        }
                    }
                }
                knownSongs.putAll(newSongs.associateBy { it.key })
                if (content.source == "album" && !page.hasMore && content.songs.isNotEmpty()) {
                    albumTracksCache[content.playlist.provider to content.playlist.id] = content.songs
                    val update = mapOf(content.playlist.id to content.songs)
                    collectionDestinations.values.mapNotNull { it.cloud }
                        .filter { it.source == "artist" && it.playlist.provider == content.playlist.provider }
                        .distinct()
                        .forEach { applyAlbumTracksBatch(it, update) }
                } else if (content.source == "artist" && catalog?.info != null) {
                    hydrateArtistAlbumTracks(content)
                }
                if (originalHeartbeatQueue == null && cloudQueue === content && newSongs.isNotEmpty()) {
                    val srcId = content.playlist.id.takeIf { content.source in setOf("playlist", "album") } ?: 0L
                    controller?.addMediaItems(newSongs.map { mediaItem(it, srcId) })
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation == cloudGeneration && (!isQq || qqSessionGeneration == qqGeneration)) {
                    content.failed = true
                    if (isQq) error = tr("qq_request_failed", "QQ音乐请求失败，请检查网络或服务地址") else cloudFailure(e)
                }
            }
            finally { content.loading = false }
            if (!content.failed && content.songs.isNotEmpty()) onLoaded?.invoke(content.songs)
            // An unavailable slice can be empty despite further IDs being available.
            if (!content.failed && content.hasMore && (content.songs.isEmpty() ||
                    cloudQueue === content && queueIndex >= queue.size - 5)) {
                loadCloudSongs(content, onLoaded = onLoaded.takeIf { content.songs.isEmpty() })
            }
        }
    }
    fun playCollection(
        tracks: List<Song>,
        index: Int = 0,
        content: CloudPlaylistContent? = cloudCollection,
        shuffle: Boolean = false,
    ) {
        val sourceId = content?.playlist?.id?.takeIf { content.source in setOf("playlist", "album") } ?: 0L
        play(tracks, index, shuffle = shuffle, sourceId = sourceId)
        if (controller != null && tracks.isNotEmpty() && content != null) {
            cloudQueue = content
            val activeIndex = controller?.currentMediaItemIndex ?: index
            if (shuffle || activeIndex >= tracks.size - 5) loadCloudSongs(content)
        }
    }
    /** Cloud search uses its own provider preference, independent of the Cloud tab's display. */
    private suspend fun cloudSearch(query: String, category: SearchCategory, offset: Int, source: String): CloudPage<MusicSearchHit> {
        if (!cloudEnabled) return CloudPage(emptyList(), 0, false)
        val searchLyrics = settings.value.search.searchLyrics
        return when {
            source == PROVIDER_LX -> {
                // LX custom sources never implement search. Use Aura's catalog API for the
                // selected platform and hand the exact platform ids to the source on playback.
                if (category != SearchCategory.ALL && category != SearchCategory.SONG) {
                    CloudPage(emptyList(), offset, false)
                } else {
                    val platform = settings.value.lxSearchPlatform
                    val songs = when (platform) {
                        LxPlatforms.QQ -> qqApiSnapshot().search(query, offset).items
                        LxPlatforms.KUWO -> app.bodian.search(query, offset)
                        else -> app.api.search(query, offset)
                    }.filter { it.cloud }
                    CloudPage(
                        songs.map { catalogSong ->
                            val lxSong = catalogSong.toLxSong(platform)
                            MusicSearchHit(lxSong.id, SearchCategory.SONG, lxSong.title, lxSong.artist, lxSong.artwork, lxSong)
                        },
                        offset + songs.size,
                        songs.isNotEmpty(),
                        songs.size,
                    )
                }
            }
            source == PROVIDER_QQ -> qqApiSnapshot().searchCategory(query, category, offset, searchLyrics)
            source == PROVIDER_BODIAN -> {
                // 波点只有单曲搜索，其余分类直接返回空页，避免拿分类参数去请求。
                if (category != SearchCategory.ALL && category != SearchCategory.SONG) {
                    CloudPage(emptyList(), offset, false)
                } else {
                    val songs = app.bodian.search(query, offset)
                    CloudPage(
                        songs.map { MusicSearchHit(it.id, SearchCategory.SONG, it.title, it.artist, it.artwork, it) },
                        offset + songs.size,
                        songs.isNotEmpty(),
                        songs.size,
                    )
                }
            }
            else -> app.api.searchCategory(query, category, offset, searchLyrics)
        }
    }
    private suspend fun localSearch(request: MusicSearchRequest): CloudPage<MusicSearchHit> {
        val library = songs
        val config = settings.value.search
        return withContext(Dispatchers.IO) {
            localMusicSearch(library, request, config) { song, matches ->
                ensureActive()
                lyricRepository.matchLocalLyrics(song, matches)
            }
        }
    }

    fun search(query: String) { if (query != searchQuery) { searchQuery = query; submitSearch() } }
    /**
     * 搜索源覆盖：从落雪音源界面进来的搜索强制走落雪（统一曲库搜索 + 落雪解析），
     * 其他入口传 null，恢复成设置里的「云端搜索内容」。
     */
    private var searchSourceOverride by mutableStateOf<String?>(null)
    val activeSearchSource: String
        get() = searchSourceOverride ?: settings.value.cloudSearchSource

    fun onSearchOpened(sourceOverride: String? = null) {
        searchSourceOverride = sourceOverride
        val cfg = settings.value.search
        val queryCleared = !cfg.rememberQuery && searchQuery.isNotEmpty()
        if (queryCleared) searchQuery = ""
        val changed = syncSearchStateToSettings(
            forceScope = false,
            forceCategory = !cfg.rememberFilters,
        )
        // 波点和落雪只有云端内容，选中它们作为搜索源时直接落在云端页签，否则搜的是本地库。
        if (activeSearchSource in setOf(PROVIDER_BODIAN, PROVIDER_LX) && !searchCloud) {
            searchCloud = true
            submitSearch()
            return
        }
        if (queryCleared || (changed && searchQuery.isNotBlank())) submitSearch()
    }
    private fun syncSearchStateToSettings(forceScope: Boolean, forceCategory: Boolean): Boolean {
        val cfg = settings.value.search
        val allowed = cfg.effectiveSources(settings.value.cloudDisabled)
        val wantedCloud = when {
            allowed.size == 1 -> SearchContentScope.CLOUD in allowed
            forceScope -> cfg.effectiveDefaultScope(settings.value.cloudDisabled) == SearchContentScope.CLOUD
            else -> searchCloud && cloudEnabled && SearchContentScope.CLOUD in allowed
        }
        val category = if (forceCategory) cfg.defaultCategory else searchCategory
        val wantedCategory = availableSearchCategory(category, wantedCloud)
        val changed = wantedCloud != searchCloud || wantedCategory != searchCategory
        searchCloud = wantedCloud
        searchCategory = wantedCategory
        return changed
    }
    fun recordSearchHistory(query: String = searchQuery) {
        val trimmed = query.trim()
        val cfg = settings.value.search
        if (!cfg.historyEnabled || trimmed.isEmpty()) return
        val updated = (listOf(trimmed) + searchHistory.filterNot { it.equals(trimmed, ignoreCase = true) })
            .take(cfg.historyLimit)
        if (updated != searchHistory) {
            searchHistory = updated
            history.saveSearchHistory(updated)
        }
    }
    fun removeSearchHistoryItem(query: String) {
        val updated = searchHistory.filterNot { it == query }
        if (updated != searchHistory) {
            searchHistory = updated
            history.saveSearchHistory(updated)
        }
    }
    fun clearSearchHistory() {
        if (searchHistory.isNotEmpty()) {
            searchHistory = emptyList()
            history.saveSearchHistory(emptyList())
        }
    }
    fun changeSearchScope(cloud: Boolean) {
        val allowed = settings.value.search.effectiveSources(settings.value.cloudDisabled)
        val nextCloud = cloud && cloudEnabled && SearchContentScope.CLOUD in allowed
        searchCloud = if (SearchContentScope.LOCAL !in allowed && cloudEnabled) true else nextCloud
        searchCategory = availableSearchCategory(searchCategory, searchCloud)
        val scope = if (searchCloud) SearchContentScope.CLOUD else SearchContentScope.LOCAL
        if (settings.value.search.defaultScope != scope) {
            updateSettings { it.copy(search = it.search.copy(defaultScope = scope)) }
        }
        submitSearch()
    }

    /** 搜索页第二排的平台切换：写回默认检索源，并立即用当前关键词重搜。 */
    fun changeSearchSource(source: String) {
        if (!cloudEnabled) return
        if (!searchCloud) searchCloud = true
        val activeBefore = activeSearchSource
        val storedBefore = settings.value.cloudSearchSource
        searchSourceOverride = null
        searchCategory = availableSearchCategory(searchCategory, true)
        val scopeChanged = settings.value.search.defaultScope != SearchContentScope.CLOUD
        if (storedBefore != source || scopeChanged) {
            // 平台选择与云端范围一起写回默认，设置变更走既有链路重新提交搜索。
            updateSettings {
                it.copy(
                    cloudSearchSource = source,
                    search = it.search.copy(defaultScope = SearchContentScope.CLOUD),
                )
            }
        } else if (activeBefore != source) {
            submitSearch()
        }
    }
    private fun availableSearchCategory(category: SearchCategory, cloud: Boolean): SearchCategory {
        val appearance = settings.value
        val scope = if (cloud) SearchContentScope.CLOUD else SearchContentScope.LOCAL
        return category.takeIf { it in appearance.search.categories(scope, appearance.cloudSearchSource) } ?: SearchCategory.ALL
    }
    fun changeSearchCategory(category: SearchCategory) {
        searchCategory = availableSearchCategory(category, searchCloud)
        submitSearch()
    }
    internal suspend fun refreshSearch() {
        if (searchQuery.isBlank() || searching) return
        submitSearch(keepResults = true)
        val request = queries.value
        combine(queries, snapshotFlow { searching }) { current, loading ->
            current != request || !loading
        }.first { it }
    }

    private fun submitSearch(keepResults: Boolean = false) {
        searchJob?.cancel()
        if (!keepResults) {
            searchHits = emptyList()
            searchResults = emptyList()
            searchHasMore = false
        }
        searching = searchQuery.isNotBlank()
        android.util.Log.d("AuraLx", "搜索 source=$activeSearchSource cloud=$searchCloud q=\"$searchQuery\"")
        queries.value = MusicSearchRequest(searchQuery, searchCloud, searchCategory, activeSearchSource, ++searchRevision)
    }
    fun loadMoreSearch() {
        if (searching || !searchHasMore || !searchCloud) return
        val request = queries.value
        searchJob = viewModelScope.launch {
            searching = true
            try {
                val page = cloudSearch(request.query, request.category, cloudSearchOffset, request.source)
                if (request == queries.value) {
                    cloudSearchOffset = page.nextOffset; searchHasMore = page.hasMore
                    searchHits = (searchHits + page.items).distinctBy { it.key }
                    searchResults = searchHits.filter { it.kind == SearchCategory.SONG || it.kind == SearchCategory.LYRICS }.mapNotNull { it.song }
                    knownSongs.putAll(searchResults.associateBy { it.key })
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = tr("cloud_search_failed", "云端搜索失败，请重试") }
            finally { if (queries.value == request) searching = false }
        }
    }
    fun openSearchHit(hit: MusicSearchHit) {
        recordSearchHistory(searchQuery)
        when (hit.kind) {
            SearchCategory.SONG, SearchCategory.LYRICS -> hit.song?.let { song -> play(searchResults, searchResults.indexOf(song)) }
            SearchCategory.ALBUM -> openSongAlbum(hit.song ?: Song(0, "", hit.subtitle, hit.title, hit.id, hit.artistId, uri = "", artwork = hit.artwork, cloud = hit.cloud))
            SearchCategory.ARTIST -> openSongArtist(hit.song ?: Song(0, "", hit.title, "", artistId = hit.id, uri = "", artwork = hit.artwork, cloud = hit.cloud))
            SearchCategory.VOICE -> viewModelScope.launch { try { app.api.voiceSong(hit.id)?.let { play(listOf(it)) } }
                catch (e: CancellationException) { throw e } catch (e: Exception) { cloudFailure(e) } }
            SearchCategory.BLOG -> {
                val content = CloudPlaylistContent(CloudPlaylist(hit.id, hit.title, 0, hit.artwork), "radio")
                pushCollection(MusicCollection("cloud:radio:${hit.id}", hit.title, hit.subtitle, emptyList(), hit.artwork), content)
                loadCloudSongs(content)
            }
            else -> Unit
        }
    }
    fun isFavorite(song: Song): Boolean = when {
        song.netease -> song.id in cloudLikedIds
        else -> song.key in history.favorites()
    }
    fun toggleFavorite(song: Song) {
        if (!song.netease) {
            history.toggle(song)
            // 只有波点和落雪写进「我的收藏」歌单；QQ 保持原有的本地收藏行为。
            if (song.isBodian || song.isLx) syncFavoritesPlaylist(song)
            return
        }
        val user = account ?: run { error = tr("login_required", "请先登录网易云音乐"); return }
        if (!liking.add(song.id)) return
        val generation = cloudGeneration
        viewModelScope.launch {
            try {
                likesJob?.join()
                if (generation != cloudGeneration || account?.userId != user.userId) return@launch
                if (!cloudLikesReady) { cloudLikedIds = app.api.likedSongIds(user.userId); cloudLikesReady = true }
                if (generation != cloudGeneration || account?.userId != user.userId) return@launch
                val like = song.id !in cloudLikedIds
                app.api.likeSong(song.id, like)
                if (generation != cloudGeneration || account?.userId != user.userId) return@launch
                cloudLikedIds = if (like) cloudLikedIds + song.id else cloudLikedIds - song.id
                val liked = cloudPlaylists.firstOrNull { it.specialType == 5 && it.creatorId == user.userId }
                if (liked != null) {
                    cloudPlaylists = cloudPlaylists.map { if (it.id == liked.id) it.copy(count = (it.count + if (like) 1 else -1).coerceAtLeast(0)) else it }
                    cloudContents.remove(liked.id)
                    collectionDestinations.values.mapNotNull { it.cloud }.filter { it.source == "playlist" && it.playlist.id == liked.id }.distinct().forEach { content ->
                        content.songs = if (like) (listOf(song) + content.songs).distinctBy { it.key } else content.songs.filterNot { it.id == song.id }
                        content.total = (content.total + if (like) 1 else -1).coerceAtLeast(0)
                    }
                    withContext(Dispatchers.IO) { app.api.invalidatePlaylist(liked.id) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (generation == cloudGeneration) cloudFailure(e) }
            finally { liking.remove(song.id) }
        }
    }
    /**
     * 波点和落雪没有网易云那样的红心歌单，收藏统一落到本地歌单「我的收藏」，
     * 这样落雪首页的「我的歌单」里能直接看到，也不需要先下载到本地。
     */
    private fun syncFavoritesPlaylist(song: Song) =
        updateFavoritesPlaylist(listOf(song), song.key in history.favorites())

    fun addSongsToLocalFavorites(tracks: List<Song>) {
        if (tracks.isEmpty()) return
        history.addFavorites(tracks)
        updateFavoritesPlaylist(tracks, add = true)
    }

    private fun updateFavoritesPlaylist(songs: List<Song>, add: Boolean) {
        if (songs.isEmpty()) return
        val playlistId = "local-favorites"
        val keys = songs.map { it.key }.distinct()
        if (add) history.rememberCloudSongs(songs)
        val playlists = history.playlists()
        val target = playlists.firstOrNull { it.id == playlistId }
        val updated = when {
            target == null && !add -> return
            target == null -> playlists + LocalPlaylist(playlistId, tr("favorites_playlist", "我的收藏"), keys)
            add -> playlists.map {
                if (it.id == playlistId) it.copy(songKeys = (keys + it.songKeys).distinct()) else it
            }
            else -> playlists.map {
                if (it.id == playlistId) it.copy(songKeys = it.songKeys.filterNot { key -> key in keys }) else it
            }
        }
        history.savePlaylists(updated)
    }

    fun isArtistFollowed(artistId: Long): Boolean? = followedArtistStates[artistId]
    suspend fun refreshArtistFollowed(artistId: Long): Boolean? {
        val user = account ?: return null
        if (!cloudEnabled || artistId <= 0L) return null
        val generation = cloudGeneration
        return try {
            val followed = app.api.artistFollowed(artistId)
            if (generation == cloudGeneration && account?.userId == user.userId) {
                followedArtistStates = followedArtistStates + (artistId to followed)
                followed
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    fun toggleArtistFollow(artistId: Long, targetFollow: Boolean, onResult: (Boolean) -> Unit = {}) {
        val user = account ?: run { onResult(false); return }
        if (!cloudEnabled || artistId <= 0L) { onResult(false); return }
        if (!followingArtists.add(artistId)) return
        val generation = cloudGeneration
        viewModelScope.launch {
            try {
                app.api.followArtist(artistId, targetFollow)
                if (generation != cloudGeneration || account?.userId != user.userId) {
                    onResult(false)
                    return@launch
                }
                followedArtistStates = followedArtistStates + (artistId to targetFollow)
                onResult(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == cloudGeneration) cloudFailure(e)
                onResult(false)
            } finally {
                followingArtists.remove(artistId)
            }
        }
    }
    fun addSongToCloudPlaylist(playlist: CloudPlaylist, song: Song, complete: (Boolean) -> Unit = {}) {
        addSongsToCloudPlaylist(playlist, listOf(song), complete)
    }

    fun addSongsToCloudPlaylist(playlist: CloudPlaylist, tracks: List<Song>, complete: (Boolean) -> Unit = {}) {
        val user = account ?: run { complete(false); return }
        val neteaseSongs = tracks.filter { it.netease && it.id > 0L }.distinctBy { it.key }
        val songIds = neteaseSongs.map { it.id }.distinct()
        if (songIds.isEmpty() || playlist.creatorId != user.userId || playlist.specialType == 5) {
            complete(false)
            return
        }
        val generation = cloudGeneration
        viewModelScope.launch {
            try {
                app.api.addSongsToPlaylist(playlist.id, songIds)
                if (generation != cloudGeneration) { complete(false); return@launch }
                cloudContents.remove(contentKey(playlist))
                collectionDestinations.values.mapNotNull { it.cloud }
                    .filter { it.source == "playlist" && it.playlist.id == playlist.id }
                    .distinct()
                    .forEach { content ->
                        val existingKeys = content.songs.mapTo(hashSetOf()) { it.key }
                        val appended = neteaseSongs.filterNot { it.key in existingKeys }
                        if (appended.isNotEmpty()) {
                            content.songs = appended + content.songs
                            content.total += appended.size
                        }
                    }
                cloudPlaylists = cloudPlaylists.map { entry ->
                    if (entry.id == playlist.id) entry.copy(count = entry.count + songIds.size) else entry
                }
                complete(true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                complete(false)
            }
        }
    }

    fun removeSongsFromCloudPlaylist(playlist: CloudPlaylist, tracks: List<Song>, complete: (Boolean) -> Unit = {}) {
        val user = account ?: run { complete(false); return }
        val ownerId = playlist.creatorId.takeIf { it > 0L }
            ?: cloudPlaylists.firstOrNull { it.id == playlist.id }?.creatorId
            ?: 0L
        val songIds = tracks.filter { it.netease && it.id > 0L }.map { it.id }.distinct()
        if (songIds.isEmpty() || ownerId != user.userId || playlist.provider == PROVIDER_QQ) {
            complete(false)
            return
        }
        val idSet = songIds.toHashSet()
        val generation = cloudGeneration
        viewModelScope.launch {
            try {
                app.api.removeSongsFromPlaylist(playlist.id, songIds)
                if (generation != cloudGeneration) { complete(false); return@launch }
                cloudContents.remove(contentKey(playlist))
                collectionDestinations.values.mapNotNull { it.cloud }
                    .filter { it.source == "playlist" && it.playlist.id == playlist.id }
                    .distinct()
                    .forEach { content ->
                        val before = content.songs.size
                        content.songs = content.songs.filterNot { it.id in idSet }
                        val removedCount = (before - content.songs.size).coerceAtLeast(songIds.size)
                        content.total = (content.total - removedCount).coerceAtLeast(content.songs.size)
                    }
                cloudPlaylists = cloudPlaylists.map { entry ->
                    if (entry.id == playlist.id) entry.copy(count = (entry.count - songIds.size).coerceAtLeast(0)) else entry
                }
                if (playlist.specialType == 5) {
                    cloudLikedIds = cloudLikedIds - idSet
                }
                complete(true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                complete(false)
            }
        }
    }

    fun isOwnedNeteasePlaylist(content: CloudPlaylistContent?): Boolean {
        val user = account ?: return false
        if (content == null || content.source != "playlist" || content.playlist.provider == PROVIDER_QQ) return false
        val ownerId = content.playlist.creatorId.takeIf { it > 0L }
            ?: cloudPlaylists.firstOrNull { it.id == content.playlist.id }?.creatorId
            ?: 0L
        return ownerId == user.userId && ownerId > 0L
    }

    fun reorderCloudPlaylist(content: CloudPlaylistContent, orderedSongs: List<Song>) {
        val user = account ?: return
        if (content.source != "playlist" || content.playlist.provider == PROVIDER_QQ) return
        val ownerId = content.playlist.creatorId.takeIf { it > 0L }
            ?: cloudPlaylists.firstOrNull { it.id == content.playlist.id }?.creatorId
            ?: 0L
        if (ownerId != user.userId) return
        val uniqueOrdered = orderedSongs.distinctBy { it.key }
        val previousSongs = content.songs
        content.songs = uniqueOrdered
        cloudContents[contentKey(content.playlist)]?.let { cached ->
            if (cached !== content) cached.songs = uniqueOrdered
        }
        val generation = cloudGeneration
        viewModelScope.launch {
            try {
                val orderedIds = uniqueOrdered.map { it.id }.filter { it > 0L }
                val allIds = if (!content.hasMore) {
                    orderedIds
                } else {
                    val fullIds = app.api.playlistTrackIds(content.playlist.id)
                    if (fullIds.isEmpty()) orderedIds
                    else {
                        val orderedSet = orderedIds.toHashSet()
                        orderedIds + fullIds.filterNot { it in orderedSet }
                    }
                }
                app.api.updatePlaylistSongOrder(content.playlist.id, allIds)
                if (generation != cloudGeneration) return@launch
                cloudContents.remove(contentKey(content.playlist))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == cloudGeneration) {
                    content.songs = previousSongs
                    cloudFailure(e)
                }
            }
        }
    }

    /**
     * 本地歌单的曲目：本地曲库优先，其次是保存下来的云端引用。
     * 波点、落雪这类歌曲不会下载到本地，但依然要能在歌单里显示和播放。
     */
    @Volatile private var localSongIndexCache: Pair<List<Song>, Map<String, Song>>? = null
    @Volatile private var cloudRefsCache: Pair<Int, Map<String, Song>>? = null

    private fun localSongIndex(): Map<String, Song> {
        val snapshot = songs
        localSongIndexCache?.let { (source, index) -> if (source === snapshot) return index }
        return snapshot.associateBy { it.key }.also { localSongIndexCache = snapshot to it }
    }

    private fun cloudRefsCached(): Map<String, Song> {
        val revision = history.revision
        cloudRefsCache?.let { (sourceRevision, refs) -> if (sourceRevision == revision) return refs }
        return history.cloudRefs().also { cloudRefsCache = revision to it }
    }

    fun localPlaylistTracks(keys: List<String>): List<Song> {
        if (keys.isEmpty()) return emptyList()
        val local = localSongIndex()
        val refs = cloudRefsCached()
        return keys.mapNotNull { key -> local[key] ?: refs[key] }.distinctBy { it.key }
    }

    @Volatile private var localPlaylistRowsCache:
        Triple<List<Song>, Int, List<Pair<LocalPlaylist, List<Song>>>>? = null

    /** 歌单选择器一次取走全部行摘要，避免在弹层动画的每一帧重复解析曲库。 */
    fun localPlaylistRows(): List<Pair<LocalPlaylist, List<Song>>> {
        val snapshot = songs
        val revision = history.revision
        localPlaylistRowsCache?.let { (source, sourceRevision, rows) ->
            if (source === snapshot && sourceRevision == revision) return rows
        }
        return history.playlists().map { playlist ->
            playlist to localPlaylistTracks(playlist.songKeys)
        }.also { localPlaylistRowsCache = Triple(snapshot, revision, it) }
    }

    fun addSongsToLocalPlaylist(playlistId: String, tracks: List<Song>) {
        val keys = tracks.map { it.key }.distinct()
        if (keys.isEmpty()) return
        history.rememberCloudSongs(tracks)
        history.savePlaylists(history.playlists().map { playlist ->
            if (playlist.id == playlistId) playlist.copy(songKeys = (playlist.songKeys + keys).distinct()) else playlist
        })
    }

    fun createLocalPlaylistWithSongs(name: String, tracks: List<Song>) {
        val trimmed = name.trim()
        val keys = tracks.map { it.key }.distinct()
        if (trimmed.isEmpty()) return
        history.rememberCloudSongs(tracks)
        history.savePlaylists(history.playlists() + LocalPlaylist(java.util.UUID.randomUUID().toString(), trimmed, keys))
    }

    /** 把云端歌单完整抓取一次并复制成本地歌单，只做单向快照，不跟随云端变化。 */
    fun copyCloudPlaylistToLocal(content: CloudPlaylistContent, onDone: ((Boolean, Int) -> Unit)? = null) {
        if (!cloudEnabled || content.source != "playlist") return
        val generation = cloudGeneration
        val isQq = content.playlist.provider == PROVIDER_QQ
        val isBodian = content.playlist.provider == PROVIDER_BODIAN
        val qqSessionGeneration = qqGeneration
        val remoteId = content.remoteId.ifBlank { content.playlist.id.toString() }
        val bodianSource = bodianPlaylistSource(content.playlist)
        viewModelScope.launch {
            try {
                val all = mutableListOf<Song>()
                var offset = 0
                var pages = 0
                while (pages++ < 50) {
                    val page = when {
                        isBodian -> app.bodian.playlistTracks(remoteId, bodianSource, offset)
                            .let { bodianPage ->
                                CloudPage(
                                    bodianPage.songs,
                                    offset + bodianPage.songs.size,
                                    bodianPage.hasMore,
                                    bodianPage.total,
                                )
                            }
                        isQq -> app.qq.playlistSongs(content.playlist.id, offset)
                        else -> app.api.playlistSongs(content.playlist.id, offset)
                    }
                    all += page.items
                    if (!page.hasMore || page.items.isEmpty() || page.nextOffset <= offset) break
                    offset = page.nextOffset
                }
                if (generation != cloudGeneration || isQq && qqSessionGeneration != qqGeneration) return@launch
                val tracks = all.distinctBy { it.key }
                if (tracks.isEmpty()) {
                    Toast.makeText(app, tr("copy_playlist_empty", "歌单没有可复制的歌曲"), Toast.LENGTH_SHORT).show()
                    onDone?.invoke(false, 0)
                    return@launch
                }
                val baseName = content.playlist.name.ifBlank { tr("cloud_playlist", "云端歌单") }
                val existing = history.playlists().mapTo(hashSetOf()) { it.name }
                var target = baseName
                var suffix = 2
                while (target in existing) {
                    target = "$baseName ($suffix)"
                    suffix++
                }
                createLocalPlaylistWithSongs(target, tracks)
                Toast.makeText(
                    app,
                    tr("copy_playlist_done", "已复制「%s」，共 %d 首歌曲").format(target, tracks.size),
                    Toast.LENGTH_SHORT,
                ).show()
                onDone?.invoke(true, tracks.size)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(app, tr("copy_playlist_failed", "复制歌单失败，请稍后重试"), Toast.LENGTH_SHORT).show()
                onDone?.invoke(false, 0)
            }
        }
    }

    fun removeSongsFromLocalPlaylist(playlistId: String, songKeys: Set<String>) {
        if (songKeys.isEmpty()) return
        history.savePlaylists(history.playlists().map { playlist ->
            if (playlist.id == playlistId) playlist.copy(songKeys = playlist.songKeys.filterNot { it in songKeys }) else playlist
        })
    }

    fun reorderLocalPlaylist(playlistId: String, orderedSongKeys: List<String>) {
        val orderedSet = orderedSongKeys.toSet()
        history.savePlaylists(history.playlists().map { playlist ->
            if (playlist.id == playlistId) {
                val hiddenKeys = playlist.songKeys.filterNot { it in orderedSet }
                playlist.copy(songKeys = orderedSongKeys + hiddenKeys)
            } else playlist
        })
    }

    /**
     * 本地歌单改名。歌单 id 与歌曲列表都不动，收藏、去重、排序、复制全部按 id 匹配，
     * 所以改名不影响任何引用关系，只换显示名。
     */
    fun renameLocalPlaylist(playlistId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        val playlists = history.playlists()
        val target = playlists.firstOrNull { it.id == playlistId } ?: return
        if (target.name == trimmed) return
        if (playlists.any { it.id != playlistId && it.name.equals(trimmed, ignoreCase = true) }) {
            Toast.makeText(app, tr("playlist_name_exists", "已有同名歌单"), Toast.LENGTH_SHORT).show()
            return
        }
        history.savePlaylists(playlists.map { if (it.id == playlistId) it.copy(name = trimmed) else it })
    }

    /** 清掉自定义封面，回到第一首歌的封面。 */
    fun clearLocalPlaylistArtwork(playlistId: String) {
        history.savePlaylists(history.playlists().map { if (it.id == playlistId) it.copy(artwork = "") else it })
    }

    /**
     * 换封面。系统选择器给的是临时授权的 content Uri，重启后可能失效，
     * 所以先复制进私有目录再存文件路径，并顺手清掉这张歌单的旧封面文件。
     */
    fun setLocalPlaylistArtwork(playlistId: String, uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val path = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(app.filesDir, "playlist_covers").apply { mkdirs() }
                    val safeId = playlistId.filter { it.isLetterOrDigit() }.take(32).ifEmpty { "playlist" }
                    val prefix = "cover_${safeId}_"
                    val target = File(dir, "$prefix${System.currentTimeMillis()}.jpg")
                    val input = app.contentResolver.openInputStream(uri) ?: return@withContext null
                    input.use { source -> target.outputStream().use { sink -> source.copyTo(sink) } }
                    dir.listFiles()?.filter { file -> file.name.startsWith(prefix) && file.name != target.name }
                        ?.forEach { it.delete() }
                    target.absolutePath
                }
            }.getOrNull()
            if (path.isNullOrBlank()) {
                Toast.makeText(app, tr("cover_import_failed", "封面保存失败"), Toast.LENGTH_SHORT).show()
                return@launch
            }
            history.savePlaylists(history.playlists().map { if (it.id == playlistId) it.copy(artwork = path) else it })
        }
    }

    fun deleteLocalPlaylist(playlistId: String) {
        val target = history.playlists().firstOrNull { it.id == playlistId }
        history.savePlaylists(history.playlists().filterNot { it.id == playlistId })
        target?.artwork?.takeIf { it.isNotBlank() }?.let { path -> runCatching { File(path).delete() } }
    }

    suspend fun refreshCloudDailyCollectionNow() {
        if (!cloudEnabled || account == null) return
        val generation = cloudGeneration
        val tracks = fetchCloudDailySongs(refresh = true)
        if (generation != cloudGeneration) return
        val artwork = tracks.firstOrNull { it.artwork.isNotBlank() }?.artwork.orEmpty()
        collectionDestinations.values.filter { it.collection.key == "cloud:daily" }.forEach { destination ->
            destination.collection = destination.collection.copy(
                songs = tracks,
                artwork = artwork.ifBlank { destination.collection.artwork },
            )
            if (destination.id == activeCollectionId) collection = destination.collection
        }
    }

    fun refreshCloudDailyCollection() {
        viewModelScope.launch { refreshCloudDailyCollectionNow() }
    }
    fun openListeningRank() {
        val user = account ?: return
        listeningRankWeek = false
        val content = CloudPlaylistContent(CloudPlaylist(user.userId, tr("listening_rank", "听歌排行"), 0, ""), "rank")
        pushCollection(MusicCollection("cloud:rank:${user.userId}", content.playlist.name, "", emptyList(), content.playlist.artwork), content)
        loadCloudSongs(content)
    }
    internal fun openNeteaseCloudDrive() {
        val user = account?.takeIf { cloudEnabled } ?: return
        val playlist = CloudPlaylist(user.userId, tr("netease_cloud_drive", "音乐云盘"), 0, "")
        val content = CloudPlaylistContent(playlist, NETEASE_CLOUD_DRIVE_SOURCE)
        pushCollection(MusicCollection("cloud:drive:${user.userId}", playlist.name, "", emptyList()), content)
        loadCloudSongs(content)
    }

    internal fun uploadLocalSongsToNetease(songs: List<Song>): Boolean {
        if (!showLocalCloudUpload) return false
        return uploadToNeteaseCloud(songs.filterNot(Song::cloud).map { Uri.parse(it.uri) to it })
    }

    internal fun uploadFilesToNeteaseCloud(uris: List<Uri>) {
        uploadToNeteaseCloud(uris.map { it to null })
    }

    private fun uploadToNeteaseCloud(files: List<Pair<Uri, Song?>>): Boolean {
        val tracks = files.distinctBy { it.first }
        if (!cloudEnabled || tracks.isEmpty() || neteaseCloudUploadJob?.isCompleted == false) return false
        val user = account ?: run {
            error = tr("login_required", "请先登录网易云音乐")
            return false
        }
        val uploader = app.api.cloudUploader(app)
        neteaseCloudUploadProgress = 1 to tracks.size
        Toast.makeText(app, tr("netease_cloud_upload_started", "开始上传 %d 首歌曲到音乐云盘").format(tracks.size), Toast.LENGTH_SHORT).show()
        neteaseCloudUploadJob = viewModelScope.launch {
            var succeeded = 0
            try {
                tracks.forEachIndexed { index, (uri, song) ->
                    ensureActive()
                    neteaseCloudUploadProgress = index + 1 to tracks.size
                    try {
                        uploader.upload(uri, song)
                        succeeded++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e is CloudApiException && e.status == 301) {
                            cloudFailure(e)
                            return@launch
                        }
                    }
                }
                if (succeeded > 0) {
                    refreshCloudDriveArtwork(force = true)
                    collectionDestinations.values.filter {
                        it.cloud?.source == NETEASE_CLOUD_DRIVE_SOURCE && it.cloud?.playlist?.id == user.userId
                    }.forEach { refreshCloudSongs(it, force = true) }
                }
                val message = when (succeeded) {
                    tracks.size -> tr("netease_cloud_upload_success", "已上传 %d 首歌曲到音乐云盘").format(succeeded)
                    0 -> tr("netease_cloud_upload_failed", "上传到音乐云盘失败，请重试")
                    else -> tr("netease_cloud_upload_partial", "已上传 %1\$d 首歌曲，%2\$d 首上传失败")
                        .format(succeeded, tracks.size - succeeded)
                }
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                neteaseCloudUploadProgress = null
            }
        }
        return true
    }

    fun openCloudRecent() {
        val user = account ?: return
        val initialSongs = cloudRecentSongs
        val artwork = initialSongs.firstOrNull()?.artwork.orEmpty()
        val content = CloudPlaylistContent(CloudPlaylist(user.userId, tr("recent_played", "最近播放"), initialSongs.size, artwork), "recent")
        if (initialSongs.isNotEmpty()) {
            content.songs = initialSongs
            content.total = initialSongs.size
            content.hasMore = false
        }
        pushCollection(MusicCollection("cloud:recent:${user.userId}", content.playlist.name, "", initialSongs, artwork), content)
        if (initialSongs.isEmpty()) loadCloudSongs(content)
    }
    fun playCloudPlaylist(playlist: CloudPlaylist) {
        if (!cloudEnabled) return
        val key = contentKey(playlist)
        val cached = cloudContents[key]?.takeIf {
            it.songs.isNotEmpty() && !(it.loadedAt > 0 && System.currentTimeMillis() - it.loadedAt > CloudMetadataCache.FRESH_MS)
        }
        if (cached != null) {
            playCollection(cached.songs, 0, cached)
            return
        }
        val content = CloudPlaylistContent(playlist)
        cloudContents[key] = content
        val generation = cloudGeneration
        val isQq = playlist.provider == PROVIDER_QQ
        // 此前波点歌单也走网易云接口取曲目，必然取不到，这里按来源分流。
        val isBodian = playlist.provider == PROVIDER_BODIAN
        val bodianSource = bodianPlaylistSource(playlist)
        val qqGen = qqGeneration
        cloudHomePlayJob?.cancel()
        cloudHomePlayJob = viewModelScope.launch {
            try {
                val page = when {
                    isBodian -> app.bodian.playlistTracks(playlist.id.toString(), bodianSource, 0)
                        .let { bodianPage ->
                            CloudPage(
                                bodianPage.songs,
                                bodianPage.songs.size,
                                bodianPage.hasMore,
                                bodianPage.total,
                            )
                        }
                    isQq -> app.qq.playlistSongs(playlist.id)
                    else -> app.api.playlistSongs(playlist.id)
                }
                ensureActive()
                if (generation != cloudGeneration || (isQq && qqGen != qqGeneration)) return@launch
                content.songs = page.items
                content.offset = page.nextOffset
                content.loadedAt = System.currentTimeMillis()
                content.hasMore = page.hasMore
                page.total?.let { content.total = it }
                if (page.items.isNotEmpty()) playCollection(page.items, 0, content)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == cloudGeneration) error = tr("cloud_play_failed", "播放失败，请稍后重试")
            }
        }
    }
    fun changeListeningRankPeriod(week: Boolean) {
        if (listeningRankWeek == week) return
        val old = cloudCollection?.takeIf { it.source == "rank" } ?: return
        listeningRankWeek = week
        old.job?.cancel()
        val content = CloudPlaylistContent(old.playlist, old.source)
        cloudCollection = content
        collectionDestinations[activeCollectionId]?.cloud = content
        loadCloudSongs(content)
    }
    private fun cancelHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        heartbeatLoading = false
    }
    private fun enterHeartbeat(player: MediaController) {
        val user = account ?: return
        val startingItem = player.currentMediaItem ?: return
        val generation = cloudGeneration
        heartbeatLoading = true
        heartbeatJob = viewModelScope.launch {
            try {
                var liked = cloudPlaylists.firstOrNull { it.specialType == 5 && it.creatorId == user.userId }
                if (liked == null) liked = app.api.playlists(user.userId).items.firstOrNull { it.specialType == 5 && it.creatorId == user.userId }
                val likedIds = if (liked != null) app.api.likedSongIds(user.userId) else emptySet()
                val seed = current?.id?.takeIf { it in likedIds } ?: likedIds.randomOrNull()
                if (liked == null || seed == null) {
                    error = tr("heartbeat_needs_likes", "先收藏几首喜欢的音乐，再试试心动模式")
                    setListRepeat(player)
                    return@launch
                }
                val tracks = app.api.heartbeatSongs(liked.id, seed)
                ensureActive()
                if (generation != cloudGeneration || originalHeartbeatQueue != null || !settings.value.heartbeatEnabled ||
                    player.currentMediaItem != startingItem || player.repeatMode != Player.REPEAT_MODE_ONE) return@launch
                if (tracks.isEmpty()) {
                    error = tr("heartbeat_empty", "暂时没有心动推荐")
                    setListRepeat(player)
                    return@launch
                }
                originalHeartbeatQueue = HeartbeatQueue(List(player.mediaItemCount, player::getMediaItemAt),
                    player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0), cloudQueue)
                cloudQueue = null
                playbackMode = HEARTBEAT_PLAYBACK_MODE
                setListRepeat(player)
                knownSongs.putAll(tracks.associateBy { it.key })
                player.setMediaItems(tracks.map(::mediaItem), 0, 0L)
                player.prepare()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation == cloudGeneration) { setListRepeat(player); cloudFailure(e) }
            }
            finally {
                if (generation == cloudGeneration && isActive) { heartbeatJob = null; heartbeatLoading = false }
            }
        }
    }
    private fun leaveHeartbeat() {
        cancelHeartbeat()
        val original = originalHeartbeatQueue ?: return
        val player = controller ?: return
        originalHeartbeatQueue = null
        val content = original.content ?: cloudQueue
        cloudQueue = content
        playbackMode = 0
        setListRepeat(player)
        val savedIds = original.items.mapTo(hashSetOf()) { it.mediaId }
        val loadedWhileAway = content?.songs.orEmpty().filter { it.key !in savedIds }.map(::mediaItem)
        player.setMediaItems(original.items + loadedWhileAway, original.index, original.positionMs)
        player.prepare()
    }
    fun refreshRoamingPreview() {
        if (!cloudEnabled || account == null) return
        val generation = cloudGeneration
        viewModelScope.launch {
            val songs = cloudSection { app.api.personalFmSongs() }.orEmpty()
            if (generation != cloudGeneration || songs.isEmpty()) return@launch
            roamingBatch = songs
            roamingPreviewSong = songs.firstOrNull()
        }
    }
    fun startRoamingMode() {
        val player = controller ?: run { error = tr("player_connecting", "播放服务正在连接，请稍后重试"); return }
        if (!cloudEnabled || account == null) return
        val generation = cloudGeneration
        roamingRefreshJob?.cancel()
        roamingLoadMoreJob?.cancel()
        viewModelScope.launch {
            val tracks = roamingBatch.ifEmpty { cloudSection { app.api.personalFmSongs() }.orEmpty() }
            if (generation != cloudGeneration) return@launch
            if (tracks.isEmpty()) {
                error = tr("roaming_empty", "暂时没有漫游推荐")
                return@launch
            }
            cancelHeartbeat()
            originalHeartbeatQueue = null
            cloudQueue = null
            roamingModeActive = true
            lastExitedRoamingAtMs = 0L
            playbackMode = ROAMING_PLAYBACK_MODE
            setListRepeat(player)
            knownSongs.putAll(tracks.associateBy { it.key })
            player.setMediaItems(tracks.map(::mediaItem), 0, 0L)
            player.prepare()
            player.play()
            roamingBatch = emptyList()
            roamingRefreshJob = viewModelScope.launch {
                delay(30_000L)
                if (generation == cloudGeneration) {
                    refreshRoamingPreview()
                }
            }
        }
    }
    private fun loadMoreRoamingSongs(player: Player) {
        if (roamingLoadMoreJob?.isActive == true || !cloudEnabled || account == null) return
        val generation = cloudGeneration
        roamingLoadMoreJob = viewModelScope.launch {
            try {
                val tracks = cloudSection { app.api.personalFmSongs() }.orEmpty()
                if (generation != cloudGeneration || !roamingModeActive || tracks.isEmpty()) return@launch
                val existingIds = (0 until player.mediaItemCount).mapTo(hashSetOf()) { player.getMediaItemAt(it).mediaId }
                val fresh = tracks.filter { it.key !in existingIds }
                if (fresh.isNotEmpty()) {
                    knownSongs.putAll(fresh.associateBy { it.key })
                    player.addMediaItems(fresh.map(::mediaItem))
                }
            } finally {
                if (generation == cloudGeneration) roamingLoadMoreJob = null
            }
        }
    }
    fun openCatalogAlbum(album: CatalogAlbum, cloud: Boolean = true) = openSongAlbum(
        Song(0, "", album.artist, album.title, album.id, album.artistId, uri = "", artwork = album.artwork, cloud = cloud,
            provider = album.provider, albumRemoteId = album.remoteId),
    )
    fun loadMoreSubscribedAlbums(reset: Boolean = false) {
        if (subscribedAlbumsLoading || !reset && !subscribedAlbumsHasMore) return
        val user = account ?: return
        val generation = cloudGeneration
        subscribedAlbumsLoading = true; subscribedAlbumsFailed = false
        subscribedAlbumJob = viewModelScope.launch {
            try {
                val page = app.api.subscribedAlbums(if (reset) 0 else subscribedAlbumOffset)
                if (generation == cloudGeneration && user.userId == account?.userId) {
                    subscribedAlbums = ((if (reset) emptyList() else subscribedAlbums) + page.items).distinctBy { it.id }
                    subscribedAlbumOffset = page.nextOffset; subscribedAlbumsHasMore = page.hasMore
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (generation == cloudGeneration) { subscribedAlbumsFailed = true; cloudFailure(e) } }
            finally { if (generation == cloudGeneration) subscribedAlbumsLoading = false }
        }
    }
    fun isAlbumFavorite(collectionKey: String, albumId: Long, isQq: Boolean): Boolean {
        val rev = app.history.revision
        subscribedAlbumStates[collectionKey]?.let { return it }
        if (!isQq && albumId > 0L && subscribedAlbums.any { it.id == albumId }) return true
        return rev >= 0 && collectionKey in app.history.favoriteAlbums()
    }
    suspend fun refreshAlbumFavorite(collectionKey: String, albumId: Long, isQq: Boolean): Boolean? {
        if (isQq || albumId <= 0L || !cloudEnabled) return null
        val user = account ?: return null
        val generation = cloudGeneration
        return try {
            val subscribed = app.api.albumSubscribed(albumId)
            if (generation == cloudGeneration && account?.userId == user.userId) {
                subscribedAlbumStates = subscribedAlbumStates + (collectionKey to subscribed)
                app.history.setFavoriteAlbum(collectionKey, subscribed)
                subscribed
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    fun toggleAlbumFavorite(
        collection: MusicCollection,
        albumId: Long,
        isQq: Boolean,
        tracks: List<Song> = emptyList(),
        onResult: (Boolean) -> Unit = {},
    ) {
        val key = collection.key
        val target = !isAlbumFavorite(key, albumId, isQq)
        if (!isQq && albumId > 0L && account != null && cloudEnabled) {
            if (!subscribingAlbums.add(key)) return
            val generation = cloudGeneration
            val user = account
            viewModelScope.launch {
                try {
                    app.api.subscribeAlbum(albumId, target)
                    if (generation == cloudGeneration && account?.userId == user?.userId) {
                        subscribedAlbumStates = subscribedAlbumStates + (key to target)
                        app.history.setFavoriteAlbum(key, target)
                        subscribedAlbums = if (target) {
                            (listOf(CatalogAlbum(albumId, collection.title, collection.artwork, artistId = tracks.firstOrNull()?.artistId ?: 0L, artist = tracks.firstOrNull()?.artist.orEmpty())) + subscribedAlbums).distinctBy { it.id }
                        } else {
                            subscribedAlbums.filterNot { it.id == albumId }
                        }
                        onResult(true)
                    } else onResult(false)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { if (generation == cloudGeneration) cloudFailure(e); onResult(false) }
                finally { subscribingAlbums.remove(key) }
            }
            return
        }
        if (isQq && qqAccount != null && cloudEnabled) {
            val remoteId = collectionDestinations.values.firstOrNull { it.collection.key == key }?.cloud?.remoteId
                ?.takeIf(String::isNotBlank)
            val numericId = albumId.takeIf { it > 0L }?.toString()
            val midOrId = if (app.qq.usingCustomEndpoint) remoteId ?: numericId else numericId ?: remoteId
            if (midOrId != null) {
                if (!subscribingAlbums.add(key)) return
                val generation = qqGeneration
                val api = qqApiSnapshot()
                viewModelScope.launch {
                    try {
                        api.subscribeAlbum(midOrId, target)
                        if (generation != qqGeneration) { onResult(false); return@launch }
                        subscribedAlbumStates = subscribedAlbumStates + (key to target)
                        app.history.setFavoriteAlbum(key, target)
                        onResult(true)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        if (generation == qqGeneration) error = tr("qq_request_failed", "QQ音乐请求失败，请检查网络或服务地址")
                        onResult(false)
                    }
                    finally { subscribingAlbums.remove(key) }
                }
                return
            }
        }
        app.history.setFavoriteAlbum(key, target)
        subscribedAlbumStates = subscribedAlbumStates + (key to target)
        onResult(true)
    }
    fun loadMoreArtistAlbums(content: CloudPlaylistContent) {
        if (!cloudEnabled || content.albumsLoading || !content.albumsHasMore) return
        val isQq = content.playlist.provider == PROVIDER_QQ
        content.albumsLoading = true; content.albumsFailed = false
        content.albumsJob = viewModelScope.launch {
            try {
                val page = if (isQq) app.qq.artistAlbums(content.remoteId.ifBlank { content.playlist.id.toString() }, content.albumsOffset)
                    else app.api.artistAlbums(content.playlist.id, content.albumsOffset)
                content.albums = applyCachedTracksToAlbums((content.albums + page.items).distinctBy { it.id })
                content.albumsOffset = page.nextOffset; content.albumsHasMore = page.hasMore
                hydrateArtistAlbumTracks(content)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                content.albumsFailed = true
                if (isQq) error = tr("qq_request_failed", "QQ音乐请求失败，请检查网络或服务地址") else cloudFailure(e)
            }
            finally { content.albumsLoading = false }
        }
    }

    private fun applyCachedTracksToAlbums(albums: List<CatalogAlbum>): List<CatalogAlbum> = albums.map { album ->
        if (album.tracks.isEmpty()) {
            albumTracksCache[album.provider to album.id]?.let { tracks ->
                album.copy(tracks = tracks, count = album.count.takeIf { it > 0 } ?: tracks.size)
            } ?: album
        } else {
            album
        }
    }

    private fun applyAlbumTracksBatch(content: CloudPlaylistContent, batch: Map<Long, List<Song>>) {
        if (batch.isEmpty()) return
        fun enrich(albums: List<CatalogAlbum>): List<CatalogAlbum>? {
            var changed = false
            val updated = albums.map { album ->
                val tracks = batch[album.id]
                if (tracks != null && tracks.isNotEmpty() && album.tracks != tracks) {
                    changed = true
                    album.copy(tracks = tracks, count = album.count.takeIf { it > 0 } ?: tracks.size)
                } else {
                    album
                }
            }
            return if (changed) updated else null
        }
        content.catalog?.let { info -> enrich(info.albums)?.let { content.catalog = info.copy(albums = it) } }
        if (content.albums.isNotEmpty()) enrich(content.albums)?.let { content.albums = it }
    }

    private fun hydrateArtistAlbumTracks(content: CloudPlaylistContent) {
        if (!cloudEnabled || content.source != "artist") return
        content.catalog?.let { info ->
            val enriched = applyCachedTracksToAlbums(info.albums)
            if (enriched != info.albums) content.catalog = info.copy(albums = enriched)
        }
        if (content.albums.isNotEmpty()) {
            val enriched = applyCachedTracksToAlbums(content.albums)
            if (enriched != content.albums) content.albums = enriched
        }
        val combined = (content.albums + content.catalog?.albums.orEmpty()).distinctBy { it.id }
        val indexById = combined.withIndex().associate { it.value.id to it.index }
        val pending = combined.filter {
            val key = it.provider to it.id
            it.id > 0L &&
                it.tracks.isEmpty() &&
                !albumTracksCache.containsKey(key) &&
                key !in attemptedAlbumTrackIds
        }
        if (pending.isEmpty()) return
        val prioritized = pending.sortedWith(
            compareBy<CatalogAlbum>(
                { it.count != 0 && it.count !in 1..12 },
                { indexById[it.id] ?: Int.MAX_VALUE },
            )
        ).take(12)
        content.albumTracksJob?.cancel()
        val generation = cloudGeneration
        content.albumTracksJob = viewModelScope.launch {
            for (chunk in prioritized.chunked(4)) {
                ensureActive()
                if (generation != cloudGeneration) return@launch
                val results = chunk.map { album ->
                    async(Dispatchers.IO) {
                        val fetched = try {
                            if (album.provider == PROVIDER_QQ) app.qq.albumTracks(album.remoteId.ifBlank { album.id.toString() })
                            else app.api.albumTracks(album.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                        album.id to fetched
                    }
                }.awaitAll()
                ensureActive()
                if (generation != cloudGeneration) return@launch
                val batch = mutableMapOf<Long, List<Song>>()
                for ((albumId, tracks) in results) {
                    val key = content.playlist.provider to albumId
                    attemptedAlbumTrackIds.add(key)
                    if (tracks.isNotEmpty()) {
                        albumTracksCache[key] = tracks
                        batch[albumId] = tracks
                    }
                }
                if (batch.isNotEmpty()) {
                    applyAlbumTracksBatch(content, batch)
                }
            }
        }
    }
    fun configureApi(value: String): Boolean = runCatching {
        cloudGeneration++
        cloudJob?.cancel()
        val changed = app.endpoint != NeteaseApi.normalizeEndpoint(value)
        if (changed) clearCloudQueue()
        app.saveEndpoint(value)
        syncSavedAccounts()
        if (changed) { account = null; cloudPlaylists = emptyList() }
        loginMessage = tr("api_saved", "服务地址已保存")
    }.onFailure { loginMessage = tr("invalid_api", "请输入 HTTPS 地址；自建局域网服务可使用 HTTP") }.isSuccess

    private fun cloudAction(block: suspend () -> Unit) {
        cloudJob?.cancel()
        cloudJob = viewModelScope.launch {
            cloudBusy = true
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { cloudFailure(e) }
            finally { cloudBusy = false }
        }
    }
    private fun cloudFailure(e: Exception) {
        if (e is CloudApiException && e.status == 301) {
            cloudGeneration++
            resetCloudPaging()
            app.clearCookie(); syncSavedAccounts(); account = null; cloudPlaylists = emptyList()
        }
        val message = when {
            e is CloudApiException && e.status == 301 -> tr("session_expired", "登录已过期，请重新登录")
            e is CloudApiException -> tr("cloud_request_failed", "网易云请求失败") + " (${e.status})"
            else -> tr("cloud_network_error", "连接失败，请检查网络后重试")
        }
        loginMessage = message; error = message
    }
    private fun resetCloudPaging() {
        neteaseCloudUploadJob?.cancel()
        neteaseCloudUploadProgress = null
        cloudDriveArtworkJob?.cancel()
        cloudDriveArtwork = null
        likesJob?.cancel(); subscribedAlbumJob?.cancel()
        cloudHomeJob?.cancel(); cloudChartsJob?.cancel(); cloudHomePlayJob?.cancel(); dailySongsJob?.cancel(); rankPreviewJob?.cancel(); tasteProfileJob?.cancel(); discoverAlbumsJob?.cancel(); leaveHeartbeat()
        dailySongsJob = null; dailySongsUserId = null
        cloudHomeLoadedAtMs = 0L
        cloudRecommendedSinglesCache = emptyList(); cloudRecommendedSinglesUserId = null
        tasteProfile = null; tasteProfileJob = null; tasteProfileKey = null; tasteProfileStoreRevision = -1
        cloudDiscoverAlbumsRefreshing = false
        cloudHomeLoading = false
        cloudChartsLoading = false; cloudChartsFailed = false; cloudChartsHydrated = false
        cloudLikedIds = emptySet(); cloudLikesReady = false; liking.clear()
        followedArtistStates = emptyMap(); followingArtists.clear()
        cloudHomeItems = emptyList(); cloudDiscoverAlbums = emptyList(); cloudHomeCharts = NeteaseChartCatalog.defaultHomeItems(); cloudChartsByGroup = NeteaseChartCatalog.defaultGroupedItems(); cloudRecommendedPlaylists = emptyList(); cloudFollowedAlbums = emptyList(); cloudRecentSongs = emptyList(); cloudRankPreviewSongs = emptyList(); cloudDailySongs = emptyList(); cloudPublicBanners = emptyList(); cloudHomeFailed = false
        cloudVipInfo = CloudVipInfo()
        cloudPurchasedAlbumsJob?.cancel(); cloudPurchasedSongsJob?.cancel(); cloudHubExtrasJob?.cancel()
        cloudHubExtrasUserId = null
        cloudPurchasedAlbums = emptyList(); cloudPurchasedAlbumsOffset = 0; cloudPurchasedAlbumsLoading = false; cloudPurchasedAlbumsFailed = false; cloudPurchasedAlbumsHasMore = false; cloudPurchasedAlbumsTotal = 0
        cloudPurchasedSongs = emptyList(); cloudPurchasedSongsOffset = 0; cloudPurchasedSongsLoading = false; cloudPurchasedSongsFailed = false; cloudPurchasedSongsHasMore = false; cloudPurchasedSongsTotal = 0
        cloudFollowsPreview = emptyList(); cloudFollowsTotal = 0
        roamingPreviewSong = null; roamingBatch = emptyList(); roamingRefreshJob?.cancel(); roamingLoadMoreJob?.cancel()
        subscribedAlbums = emptyList(); subscribedAlbumOffset = 0; subscribedAlbumsLoading = false
        subscribedAlbumsHasMore = false; subscribedAlbumsFailed = false
        collectionDestinations.values.forEach {
            it.cloud?.albumsJob?.cancel()
            it.cloud?.albumTracksJob?.cancel()
        }
        albumTracksCache.clear()
        attemptedAlbumTrackIds.clear()
        cloudPlaylistJob?.cancel()
        cloudContents.values.forEach { it.job?.cancel() }
        val cloudIds = collectionDestinations.filterValues { it.cloud != null }.keys.toList()
        cloudIds.forEach { collectionDestinations[it]?.cloud?.job?.cancel(); collectionDestinations.remove(it) }
        cloudCollection?.job?.cancel()
        cloudQueue?.job?.cancel()
        cloudQueue = null; cloudCollection = null; cloudContents.clear()
        cloudPlaylistOffset = 0; cloudPlaylistsLoading = false
        cloudPlaylistRetryReset = false; cloudPlaylistRetryRefresh = false
        cloudPlaylistsFailed = false; cloudPlaylistsHasMore = false
        val previous = collectionDestinations.maxByOrNull { it.key }?.value
        collection = previous?.collection; cloudCollection = previous?.cloud; activeCollectionId = previous?.id ?: 0L
    }
    private fun syncSavedAccounts() {
        savedAccounts = app.savedAccounts()
    }
    private fun restoreAccount() {
        syncSavedAccounts()
        syncSavedQqAccounts()
        if (!cloudEnabled) return
        app.activeStoredAccount()?.let { account = it.toAccount() }
        if (app.cookie.isNotBlank()) cloudAction {
            val generation = cloudGeneration
            val user = app.api.account()
            currentCoroutineContext().ensureActive()
            if (generation != cloudGeneration) return@cloudAction
            app.saveAccountSession(user, app.cookie)
            syncSavedAccounts()
            account = user
            loadCloudPlaylists(reset = true)
        }
        qqAccount = app.savedQqAccount()
        if (app.qqCookie.isNotBlank() || (app.qqEndpoint.isNotBlank() && app.qqUin.isNotBlank())) {
            validateQqAccount()
        }
    }
    fun refreshCloud() {
        if (!cloudEnabled) return
        loadCloudPlaylists(reset = true, refresh = true); refreshQq()
    }
    private fun applyToplistMeta(
        specs: List<NeteaseChartSpec>,
        metaMap: Map<Long, NeteaseToplistMeta>,
        existing: Map<String, NeteaseChartItem> = emptyMap(),
    ): List<NeteaseChartItem> = specs.map { spec ->
        val key = "${spec.group.name}:${spec.source.name}:${spec.id}"
        val prev = existing[key]
        if (spec.source == NeteaseChartSource.PLAYLIST) {
            val meta = metaMap[spec.id]
            NeteaseChartItem(
                spec = spec,
                artwork = meta?.artwork?.takeIf { it.isNotBlank() } ?: prev?.artwork.orEmpty(),
                topSongArtwork = meta?.topSongArtwork?.takeIf { it.isNotBlank() } ?: prev?.topSongArtwork.orEmpty(),
                updateFrequency = meta?.updateFrequency?.takeIf { it.isNotBlank() }
                    ?: prev?.updateFrequency?.takeIf { it.isNotBlank() }
                    ?: spec.defaultFrequency,
                tracks = meta?.tracks?.takeIf { it.isNotEmpty() } ?: prev?.tracks.orEmpty(),
            )
        } else {
            prev ?: NeteaseChartItem(spec)
        }
    }

    private suspend fun fetchCloudTasteProfile(forceRefresh: Boolean = false): NeteaseTasteProfile? {
        val user = account ?: return null
        if (!cloudEnabled) return null
        val generation = cloudGeneration
        val key = generation to user.userId
        val storeRev = app.neteaseListenStore.revision
        val staleByRevision = tasteProfileStoreRevision != storeRev
        val cached = tasteProfile?.takeIf {
            !forceRefresh && !staleByRevision && tasteProfileKey == key &&
                System.currentTimeMillis() - it.loadedAtMs < 120_000L
        }
        if (cached != null) return cached
        val inFlight = if (!forceRefresh && !staleByRevision && tasteProfileKey == key) {
            tasteProfileJob?.takeIf { it.isActive }
        } else null
        if (inFlight != null) return inFlight.await()
        tasteProfileKey = key
        tasteProfileStoreRevision = storeRev
        val likedSnapshot = if (cloudLikesReady) cloudLikedIds else null
        val likedPid = cloudPlaylists.firstOrNull { it.specialType == 5 && it.creatorId == user.userId }?.id
        val recentSnapshot = if (!forceRefresh && !staleByRevision) cloudRecentSongs.takeIf { it.isNotEmpty() } else null
        val job = viewModelScope.async {
            cloudSection {
                NeteaseHomeRecommendations.loadTasteProfile(
                    api = app.api,
                    store = app.neteaseListenStore,
                    userId = user.userId,
                    cachedLikedIds = likedSnapshot,
                    cachedLikedPlaylistId = likedPid,
                    cachedRecentSongs = recentSnapshot,
                )
            }
        }
        tasteProfileJob = job
        val profile = job.await()
        if (generation == cloudGeneration && account?.userId == user.userId && profile != null) {
            tasteProfile = profile
        }
        return profile
    }

    suspend fun loadCloudRecommendedSingles(refresh: Boolean, previousKeys: Set<String> = emptySet()): List<Song> {
        if (!cloudEnabled) return emptyList()
        val user = account
        if (!refresh && cloudRecommendedSinglesUserId == user?.userId && cloudRecommendedSinglesCache.isNotEmpty()) {
            return cloudRecommendedSinglesCache
        }
        val profile = if (user != null) fetchCloudTasteProfile(forceRefresh = false) else null
        return NeteaseHomeRecommendations.loadRecommendedSingles(
            api = app.api,
            profile = profile,
            targetCount = 25,
            refresh = refresh,
            previousKeys = previousKeys,
            fallbackPlaylists = cloudRecommendedPlaylists.filter { it.section == "recommended" },
            dailySongsProvider = { force -> fetchCloudDailySongs(force) },
        ).also { loaded ->
            if (loaded.isNotEmpty()) {
                cloudRecommendedSinglesUserId = user?.userId
                cloudRecommendedSinglesCache = loaded
            }
        }
    }

    fun refreshCloudDiscoverAlbums() {
        if (!cloudEnabled || cloudDiscoverAlbumsRefreshing) return
        val user = account
        val generation = cloudGeneration
        val previousIds = cloudDiscoverAlbums.mapTo(hashSetOf()) { it.id }
        val homeAlbumItems = cloudHomeItems.filter { it.kind == "album" }
        cloudDiscoverAlbumsRefreshing = true
        discoverAlbumsJob?.cancel()
        discoverAlbumsJob = viewModelScope.launch {
            try {
                val profile = if (user != null) fetchCloudTasteProfile(forceRefresh = false) else null
                val albums = cloudSection {
                    NeteaseHomeRecommendations.loadDiscoverAlbums(
                        api = app.api,
                        profile = profile,
                        limit = 16,
                        refresh = true,
                        previousIds = previousIds,
                        homeAlbumItems = homeAlbumItems,
                    )
                }.orEmpty()
                ensureActive()
                if (generation == cloudGeneration && account?.userId == user?.userId && albums.isNotEmpty()) {
                    cloudDiscoverAlbums = albums
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (generation == cloudGeneration && isActive) {
                    cloudDiscoverAlbumsRefreshing = false
                }
            }
        }
    }

    fun refreshCloudHome(force: Boolean = false) {
        if (!cloudEnabled) return
        val user = account
        if (cloudHomeLoading && cloudHomeUserId == user?.userId) return
        if (!force && cloudHomeUserId == user?.userId &&
            (cloudHomeItems.isNotEmpty() || cloudRecommendedPlaylists.isNotEmpty()) &&
            System.currentTimeMillis() - cloudHomeLoadedAtMs < 10 * 60 * 1000L
        ) {
            return
        }
        cloudHomeUserId = user?.userId
        cloudHomeLoading = true; cloudHomeFailed = false
        val generation = cloudGeneration
        cloudHomeJob?.cancel()
        cloudHomeJob = viewModelScope.launch {
            try {
                if (force) withContext(Dispatchers.IO) { app.api.invalidateHomeCaches() }
                val home = async { cloudSection { app.api.homeItems() } }
                val recommended = async { cloudSection { app.api.recommendedPlaylists(personalized = user != null) } }
                val daily = async { if (user != null) fetchCloudDailySongs() else emptyList() }
                val followed = async { if (user != null) cloudSection { app.api.followedArtistAlbums() } else null }
                val banners = async { cloudSection { app.api.publicBanners() } }
                val toplistMetaDeferred = async { cloudSection { app.api.toplistMetaMap() } }
                val tasteProfileDeferred = async { if (user != null) fetchCloudTasteProfile() else null }
                val homeItems = home.await()
                val homeAlbumItems = homeItems.orEmpty().filter { it.kind == "album" }
                val profile = tasteProfileDeferred.await()
                val discoveredAlbums = cloudSection {
                    NeteaseHomeRecommendations.loadDiscoverAlbums(
                        api = app.api,
                        profile = profile,
                        limit = 16,
                        refresh = false,
                        homeAlbumItems = homeAlbumItems,
                    )
                }
                val recommendations = recommended.await()
                daily.await()
                val recentTracks = profile?.recentSongs
                val toplistMeta = toplistMetaDeferred.await().orEmpty()
                ensureActive()
                if (generation == cloudGeneration && account?.userId == user?.userId) {
                    cloudHomeItems = homeItems.orEmpty()
                    if (!discoveredAlbums.isNullOrEmpty()) cloudDiscoverAlbums = discoveredAlbums
                    if (toplistMeta.isNotEmpty()) {
                        val existingHome = cloudHomeCharts.associateBy { it.stableKey }
                        val existingAll = cloudChartsByGroup.values.flatten().associateBy { it.stableKey }
                        cloudHomeCharts = applyToplistMeta(NeteaseChartCatalog.homeSpecs, toplistMeta, existingHome)
                        cloudChartsByGroup = NeteaseChartCatalog.specsByGroup.mapValues { (_, specs) ->
                            applyToplistMeta(specs, toplistMeta, existingAll)
                        }
                    }
                    val playlists = (recommendations.orEmpty() + homeItems.orEmpty().filter { it.kind == "playlist" })
                        .sortedBy { it.section == "recommended" }.distinctBy { it.id }
                    cloudRecommendedPlaylists = playlists
                    if (user == null) cloudRecentSongs = emptyList()
                    else recentTracks?.let { cloudRecentSongs = it }
                    cloudPublicBanners = banners.await()
                        .orEmpty()
                    cloudFollowedAlbums = followed.await().orEmpty()
                    cloudHomeFailed = homeItems == null && recommendations == null && discoveredAlbums.isNullOrEmpty() && toplistMeta.isEmpty()
                    if (!cloudHomeFailed) cloudHomeLoadedAtMs = System.currentTimeMillis()
                    val covers = playlists.filter { it.section == "radar" }.take(6).map { radar ->
                        async { radar.id to cloudSection { app.api.playlistSongs(radar.id, limit = 1).items.firstOrNull()?.artwork } }
                    }.awaitAll().toMap()
                    val homeChartPreviews = cloudHomeCharts.filter { it.tracks.isEmpty() }.map { chart ->
                        async {
                            chart.spec.id to cloudSection {
                                app.api.playlistSongs(chart.spec.id, limit = 3).items
                            }
                        }
                    }.awaitAll().toMap()
                    ensureActive()
                    cloudRecommendedPlaylists = playlists.map { item ->
                        covers[item.id]?.takeIf(String::isNotBlank)?.let { item.copy(artwork = it) } ?: item
                    }
                    if (homeChartPreviews.isNotEmpty()) {
                        cloudHomeCharts = cloudHomeCharts.map { chart ->
                            val previewSongs = homeChartPreviews[chart.spec.id].orEmpty()
                            if (previewSongs.isEmpty()) chart
                            else chart.copy(
                                artwork = chart.artwork.ifBlank { previewSongs.firstOrNull()?.artwork.orEmpty() },
                                tracks = previewSongs.take(3).map { NeteaseChartTrackPreview(it.title, it.artist) },
                            )
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (generation == cloudGeneration) cloudHomeFailed = true }
            finally { if (generation == cloudGeneration && isActive) cloudHomeLoading = false }
        }
    }

    fun refreshCloudCharts(force: Boolean = false) {
        if (!cloudEnabled) return
        if (cloudChartsLoading && !force) return
        if (!force && cloudChartsHydrated && cloudChartsByGroup.values.flatten().any { it.artwork.isNotBlank() }) return
        val generation = cloudGeneration
        cloudChartsLoading = true
        cloudChartsFailed = false
        cloudChartsJob?.cancel()
        cloudChartsJob = viewModelScope.launch {
            try {
                val meta = cloudSection { app.api.toplistMetaMap(refresh = force) }.orEmpty()
                ensureActive()
                if (generation != cloudGeneration) return@launch
                if (meta.isNotEmpty()) {
                    val existingAll = cloudChartsByGroup.values.flatten().associateBy { it.stableKey }
                    val existingHome = cloudHomeCharts.associateBy { it.stableKey }
                    cloudChartsByGroup = NeteaseChartCatalog.specsByGroup.mapValues { (_, specs) ->
                        applyToplistMeta(specs, meta, existingAll)
                    }
                    cloudHomeCharts = applyToplistMeta(NeteaseChartCatalog.homeSpecs, meta, existingHome)
                }
                val styleHydration = NeteaseChartCatalog.styleSpecs.map { spec ->
                    async {
                        spec.id to cloudSection { app.api.styleChartSongs(spec.id, cursor = 0, size = 3, refresh = force).items }
                    }
                }.awaitAll().toMap()
                ensureActive()
                if (generation != cloudGeneration) return@launch
                val currentById = cloudChartsByGroup.values.flatten().associateBy { it.spec.id }
                val playlistsNeedingTopSong = NeteaseChartCatalog.topSongCoverPlaylistSpecs.filter { spec ->
                    force || currentById[spec.id]?.let { it.topSongArtwork.isBlank() || it.tracks.isEmpty() } != false
                }
                val playlistTopSongHydration = playlistsNeedingTopSong.map { spec ->
                    async {
                        spec.id to cloudSection { app.api.playlistSongs(spec.id, offset = 0, limit = 1, refresh = force).items.firstOrNull() }
                    }
                }.awaitAll().toMap()
                ensureActive()
                if (generation != cloudGeneration) return@launch
                cloudChartsByGroup = cloudChartsByGroup.mapValues { (_, list) ->
                    list.map { item ->
                        when (item.spec.source) {
                            NeteaseChartSource.STYLE_TAG -> {
                                val songs = styleHydration[item.spec.id].orEmpty()
                                if (songs.isEmpty()) item
                                else {
                                    val cover = songs.firstOrNull { it.artwork.isNotBlank() }?.artwork
                                        ?.replaceFirst("http://", "https://")
                                        ?: item.artwork
                                    item.copy(
                                        artwork = cover,
                                        topSongArtwork = cover,
                                        tracks = songs.take(3).map { NeteaseChartTrackPreview(it.title, it.artist) },
                                    )
                                }
                            }
                            NeteaseChartSource.PLAYLIST -> {
                                val topSong = playlistTopSongHydration[item.spec.id]
                                if (topSong == null) item
                                else {
                                    val topCover = topSong.artwork.replaceFirst("http://", "https://")
                                    item.copy(
                                        topSongArtwork = topCover.ifBlank { item.topSongArtwork },
                                        tracks = if (item.tracks.isNotEmpty()) item.tracks else listOf(NeteaseChartTrackPreview(topSong.title, topSong.artist)),
                                    )
                                }
                            }
                        }
                    }
                }
                val anyHydrated = meta.isNotEmpty() || styleHydration.values.any { !it.isNullOrEmpty() } || playlistTopSongHydration.values.any { it != null }
                cloudChartsHydrated = anyHydrated
                cloudChartsFailed = !anyHydrated
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == cloudGeneration) cloudChartsFailed = true
            } finally {
                if (generation == cloudGeneration && isActive) cloudChartsLoading = false
            }
        }
    }
    suspend fun fetchCloudDailySongs(refresh: Boolean = false): List<Song> {
        val user = account ?: return emptyList()
        if (!cloudEnabled) return emptyList()
        if (!refresh && dailySongsUserId == user.userId && cloudDailySongs.isNotEmpty()) return cloudDailySongs
        // 冷启动时先把上次成功拉取的快照顶上，避免首页卡片空窗；网络结果回来后会整条覆盖。
        if (!refresh && cloudDailySongs.isEmpty()) {
            val cached = app.dailyCache.load(user.userId)
            if (cached.isNotEmpty()) {
                dailySongsUserId = user.userId
                cloudDailySongs = cached
            }
        }
        val inFlight = if (!refresh && dailySongsUserId == user.userId) dailySongsJob?.takeIf { it.isActive } else null
        if (inFlight != null) return inFlight.await().orEmpty()
        val generation = cloudGeneration
        dailySongsUserId = user.userId
        val job = viewModelScope.async { cloudSection { app.api.dailySongs(refresh) } }
        dailySongsJob = job
        val tracks = job.await()
        if (generation == cloudGeneration && account?.userId == user.userId && tracks != null) {
            cloudDailySongs = tracks
            app.dailyCache.save(user.userId, tracks)
        }
        return tracks.orEmpty()
    }
    fun refreshListeningRankPreview() {
        val user = account ?: return
        if (!cloudEnabled || cloudRankPreviewSongs.isNotEmpty() || rankPreviewJob?.isActive == true) return
        val generation = cloudGeneration
        rankPreviewJob = viewModelScope.launch {
            val tracks = cloudSection { app.api.listeningRank(user.userId) }
            ensureActive()
            if (generation == cloudGeneration && tracks != null) cloudRankPreviewSongs = tracks
        }
    }
    private fun refreshCloudDriveArtwork(force: Boolean) {
        val user = account ?: return
        if (!cloudEnabled || !force && (cloudDriveArtwork != null || cloudDriveArtworkJob?.isActive == true)) return
        val generation = cloudGeneration
        cloudDriveArtworkJob?.cancel()
        cloudDriveArtworkJob = viewModelScope.launch {
            val page = cloudSection { app.api.cloudDriveSongs(offset = 0, limit = 1) } ?: return@launch
            ensureActive()
            val song = page.items.firstOrNull()
            val artwork = song?.artwork?.takeUnless { it.isBlank() || it == "null" }
                ?: song?.let { cloudSection { app.api.songDetail(it.id) }?.artwork }
            ensureActive()
            if (generation == cloudGeneration && account?.userId == user.userId) {
                cloudDriveArtwork = artwork?.takeUnless { it == "null" }.orEmpty()
            }
        }
    }
    fun refreshCloudHubExtras(force: Boolean = false) {
        val user = account ?: return
        if (!cloudEnabled) return
        refreshCloudDriveArtwork(force)
        if (!force && cloudHubExtrasUserId == user.userId && cloudHubExtrasJob?.isActive == true) return
        if (!force && cloudHubExtrasUserId == user.userId && (cloudVipInfo.label.isNotEmpty() || cloudRecentSongs.isNotEmpty())) return
        val generation = cloudGeneration
        cloudHubExtrasUserId = user.userId
        cloudHubExtrasJob?.cancel()
        cloudHubExtrasJob = viewModelScope.launch {
            val vipDeferred = async { cloudSection { app.api.vipInfo(user.userId, refresh = force) } }
            val recentDeferred = async {
                if (!force && cloudRecentSongs.isNotEmpty()) cloudRecentSongs
                else cloudSection { app.api.recentSongs(limit = 100) }
            }
            val rankDeferred = async {
                if (!force && cloudRankPreviewSongs.isNotEmpty()) cloudRankPreviewSongs
                else cloudSection { app.api.listeningRank(user.userId) }
            }
            val followsDeferred = async {
                if (!force && cloudFollowsPreview.isNotEmpty()) null
                else cloudSection { app.api.follows(user.userId, offset = 0, limit = 10) }
            }
            val albumsDeferred = async {
                if (!force && cloudPurchasedAlbums.isNotEmpty()) null
                else cloudSection { app.api.purchasedAlbums(offset = 0, limit = 30, refresh = force) }
            }
            val songsDeferred = async {
                if (!force && cloudPurchasedSongs.isNotEmpty()) null
                else cloudSection { app.api.purchasedSongs(offset = 0, limit = 30, refresh = force) }
            }
            val vip = vipDeferred.await()
            val recent = recentDeferred.await()
            val rank = rankDeferred.await()
            val follows = followsDeferred.await()
            val boughtAlbums = albumsDeferred.await()
            val boughtSongs = songsDeferred.await()
            ensureActive()
            if (generation != cloudGeneration || account?.userId != user.userId) return@launch
            if (vip != null) cloudVipInfo = vip
            if (recent != null) cloudRecentSongs = recent
            if (rank != null) cloudRankPreviewSongs = rank
            if (follows != null) {
                cloudFollowsPreview = follows.items
                cloudFollowsTotal = follows.total ?: follows.items.size
            }
            if (boughtAlbums != null) {
                cloudPurchasedAlbums = boughtAlbums.items
                cloudPurchasedAlbumsOffset = boughtAlbums.nextOffset
                cloudPurchasedAlbumsHasMore = boughtAlbums.hasMore
                cloudPurchasedAlbumsTotal = boughtAlbums.total ?: boughtAlbums.items.size
                cloudPurchasedAlbumsFailed = false
            }
            if (boughtSongs != null) {
                cloudPurchasedSongs = boughtSongs.items
                cloudPurchasedSongsOffset = boughtSongs.nextOffset
                cloudPurchasedSongsHasMore = boughtSongs.hasMore
                cloudPurchasedSongsTotal = boughtSongs.total ?: boughtSongs.items.size
                cloudPurchasedSongsFailed = false
            }
        }
    }
    fun refreshCloudPurchased(force: Boolean = true) {
        loadCloudPurchasedAlbums(reset = true, refresh = force)
        loadCloudPurchasedSongs(reset = true, refresh = force)
    }
    fun loadMoreCloudPurchasedAlbums() = loadCloudPurchasedAlbums(reset = false, refresh = false)
    fun loadMoreCloudPurchasedSongs() = loadCloudPurchasedSongs(reset = false, refresh = false)
    private fun loadCloudPurchasedAlbums(reset: Boolean, refresh: Boolean) {
        val user = account ?: return
        if (!cloudEnabled || cloudPurchasedAlbumsLoading || (!reset && !cloudPurchasedAlbumsHasMore)) return
        val generation = cloudGeneration
        val offset = if (reset) 0 else cloudPurchasedAlbumsOffset
        cloudPurchasedAlbumsLoading = true
        cloudPurchasedAlbumsFailed = false
        cloudPurchasedAlbumsJob?.cancel()
        cloudPurchasedAlbumsJob = viewModelScope.launch {
            try {
                val page = app.api.purchasedAlbums(offset = offset, limit = 30, refresh = refresh)
                ensureActive()
                if (generation != cloudGeneration || account?.userId != user.userId) return@launch
                cloudPurchasedAlbums = if (reset) page.items else (cloudPurchasedAlbums + page.items).distinctBy { it.id }
                cloudPurchasedAlbumsOffset = page.nextOffset
                cloudPurchasedAlbumsHasMore = page.hasMore
                cloudPurchasedAlbumsTotal = page.total ?: cloudPurchasedAlbums.size
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == cloudGeneration) cloudPurchasedAlbumsFailed = true
            } finally {
                if (generation == cloudGeneration) cloudPurchasedAlbumsLoading = false
            }
        }
    }
    private fun loadCloudPurchasedSongs(reset: Boolean, refresh: Boolean) {
        val user = account ?: return
        if (!cloudEnabled || cloudPurchasedSongsLoading || (!reset && !cloudPurchasedSongsHasMore)) return
        val generation = cloudGeneration
        val offset = if (reset) 0 else cloudPurchasedSongsOffset
        cloudPurchasedSongsLoading = true
        cloudPurchasedSongsFailed = false
        cloudPurchasedSongsJob?.cancel()
        cloudPurchasedSongsJob = viewModelScope.launch {
            try {
                val page = app.api.purchasedSongs(offset = offset, limit = 30, refresh = refresh)
                ensureActive()
                if (generation != cloudGeneration || account?.userId != user.userId) return@launch
                cloudPurchasedSongs = if (reset) page.items else (cloudPurchasedSongs + page.items).distinctBy { it.id }
                cloudPurchasedSongsOffset = page.nextOffset
                cloudPurchasedSongsHasMore = page.hasMore
                cloudPurchasedSongsTotal = page.total ?: cloudPurchasedSongs.size
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == cloudGeneration) cloudPurchasedSongsFailed = true
            } finally {
                if (generation == cloudGeneration) cloudPurchasedSongsLoading = false
            }
        }
    }
    suspend fun loadNeteaseListenReport(period: ListenReportPeriod, periodOffset: Int = 0): NeteaseListenReportData? {
        val user = account ?: return null
        if (!cloudEnabled) return null
        return NeteaseListenReportBuilder.load(app.api, app.neteaseListenStore, user.userId, period, periodOffset)
    }
    private fun refreshCloudExtras() {
        val user = account ?: return
        val generation = cloudGeneration
        likesJob?.cancel()
        likesJob = viewModelScope.launch {
            try { val ids = app.api.likedSongIds(user.userId)
                if (generation == cloudGeneration && account?.userId == user.userId) { cloudLikedIds = ids; cloudLikesReady = true }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (generation == cloudGeneration) cloudFailure(e) }
        }
        loadMoreSubscribedAlbums(reset = true)
    }
    fun loadMoreCloudPlaylists() {
        loadCloudPlaylists(reset = cloudPlaylistsFailed && cloudPlaylistRetryReset,
            refresh = cloudPlaylistsFailed && cloudPlaylistRetryRefresh)
    }
    fun forgetCloudMetadataCache(categories: Set<CloudCacheCategory>) {
        if (CloudCacheCategory.METADATA in categories) {
            cloudContents.clear()
            cloudHomeLoadedAtMs = 0L
            cloudRecommendedSinglesCache = emptyList()
            lyricRepository.clear()
        }
    }
    private fun loadCloudPlaylists(reset: Boolean = false, refresh: Boolean = false) {
        val user = account ?: return
        if (!cloudEnabled || cloudPlaylistsLoading || !reset && !cloudPlaylistsHasMore) return
        if (reset) refreshCloudExtras()
        val generation = cloudGeneration
        val offset = if (reset) 0 else cloudPlaylistOffset
        cloudPlaylistRetryReset = reset; cloudPlaylistRetryRefresh = refresh
        cloudPlaylistsLoading = true; cloudPlaylistsFailed = false
        cloudPlaylistJob = viewModelScope.launch {
            try {
                val page = app.api.playlists(user.userId, offset, refresh = refresh)
                ensureActive()
                if (generation != cloudGeneration || account?.userId != user.userId) return@launch
                cloudPlaylists = ((if (reset) emptyList() else cloudPlaylists) + page.items).distinctBy { it.id }.sortedByDescending { it.specialType == 5 && it.creatorId == user.userId }
                cloudPlaylistOffset = page.nextOffset; cloudPlaylistsHasMore = page.hasMore
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation == cloudGeneration) { cloudPlaylistsFailed = true; cloudFailure(e) }
            }
            finally { if (generation == cloudGeneration) cloudPlaylistsLoading = false }
        }
    }
    fun sendCaptcha(phone: String, country: String) {
        if (smsRemaining > 0 || phone.isBlank() || country.isBlank()) return
        cloudAction {
            app.api.sendCaptcha(phone.trim(), country.trim().removePrefix("+"))
            loginMessage = tr("captcha_sent", "验证码已发送")
            viewModelScope.launch { smsRemaining = 60; while (smsRemaining > 0) { delay(1000); smsRemaining-- } }
        }
    }
    fun login(phone: String, country: String, captcha: String, onSuccess: () -> Unit = {}) = cloudAction {
        val generation = cloudGeneration
        val (cookie, user) = app.api.login(phone.trim(), country.trim().removePrefix("+"), captcha.trim())
        currentCoroutineContext().ensureActive()
        if (generation != cloudGeneration) return@cloudAction
        val previousUserId = account?.userId
        if (previousUserId != null && previousUserId != user.userId) clearCloudQueue() else resetCloudPaging()
        cloudPlaylists = emptyList()
        app.saveAccountSession(user, cookie)
        syncSavedAccounts()
        account = user
        loginMessage = tr("login_success", "登录成功")
        loadCloudPlaylists(reset = true)
        if (settings.value.homeContent == "netease") refreshCloudHome()
        onSuccess()
    }
    fun completeOfficialLogin(sessionCookie: String, onSuccess: () -> Unit = {}) {
        if (cloudBusy || app.endpoint.isNotBlank()) return
        cloudAction {
            val generation = cloudGeneration
            val user = withContext(Dispatchers.IO) { NeteaseApi({ "" }, { sessionCookie }).account() }
            currentCoroutineContext().ensureActive()
            if (generation != cloudGeneration) return@cloudAction
            val previousUserId = account?.userId
            if (previousUserId != null && previousUserId != user.userId) clearCloudQueue() else resetCloudPaging()
            cloudPlaylists = emptyList()
            app.saveAccountSession(user, sessionCookie)
            syncSavedAccounts()
            account = user
            loginMessage = tr("login_success", "登录成功")
            loadCloudPlaylists(reset = true)
            if (settings.value.homeContent == "netease") refreshCloudHome()
            onSuccess()
        }
    }
    fun switchCloudAccount(userId: Long) {
        if (account?.userId == userId && app.cookie.isNotBlank()) return
        cloudGeneration++
        cloudJob?.cancel()
        clearCloudQueue()
        val selected = app.switchAccount(userId)
        syncSavedAccounts()
        cloudPlaylists = emptyList()
        cloudDailySongs = emptyList()
        app.dailyCache.clear()
        account = selected?.toAccount()
        if (selected == null) return
        loadCloudPlaylists(reset = true)
        if (settings.value.homeContent == "netease") refreshCloudHome()
        cloudAction {
            val generation = cloudGeneration
            val refreshed = app.api.account()
            currentCoroutineContext().ensureActive()
            if (generation == cloudGeneration && refreshed.userId == userId) {
                app.saveAccountSession(refreshed, app.cookie)
                syncSavedAccounts()
                account = refreshed
            }
        }
    }
    fun deleteCloudAccount(userId: Long) {
        val wasActive = account?.userId == userId || app.activeStoredAccount()?.userId == userId
        val nextActive = app.removeAccount(userId)
        syncSavedAccounts()
        if (wasActive) {
            cloudGeneration++
            cloudJob?.cancel()
            clearCloudQueue()
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            cloudPlaylists = emptyList()
            cloudDailySongs = emptyList()
            app.dailyCache.clear()
            cloudBusy = false
            account = nextActive?.toAccount()
            if (nextActive != null) {
                loadCloudPlaylists(reset = true)
                if (settings.value.homeContent == "netease") refreshCloudHome()
            } else {
                loginMessage = tr("logged_out", "已退出登录")
            }
        }
    }
    fun useOfficialService() {
        cloudGeneration++
        cloudJob?.cancel()
        clearCloudQueue()
        app.useOfficialService()
        syncSavedAccounts()
        cloudDailySongs = emptyList()
        app.dailyCache.clear()
        account = null; cloudPlaylists = emptyList(); cloudBusy = false; loginMessage = ""
    }
    fun logout() {
        cloudGeneration++
        cloudJob?.cancel()
        clearCloudQueue()
        app.clearCookie()
        syncSavedAccounts()
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        account = null
        cloudPlaylists = emptyList()
        cloudDailySongs = emptyList()
        app.dailyCache.clear()
        cloudBusy = false
        loginMessage = tr("logged_out", "已退出登录")
    }
    private fun clearCloudQueue() {
        resetCloudPaging()
        controller?.let { player ->
            if (player.currentMediaItem?.mediaId?.startsWith("cloud:") == true) player.pause()
            for (index in player.mediaItemCount - 1 downTo 0) {
                if (player.getMediaItemAt(index).mediaId.startsWith("cloud:")) player.removeMediaItem(index)
            }
        }
    }
    override fun onCleared() {
        downloadsPreferences.unregisterOnSharedPreferenceChangeListener(downloadsListener)
        app.contentResolver.unregisterContentObserver(observer)
        controller?.removeListener(listener)
        MediaController.releaseFuture(future)
        super.onCleared()
    }
}
