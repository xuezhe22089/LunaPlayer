package btm.m.auraplayer

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import btm.m.auraplayer.data.*
import btm.m.auraplayer.ui.I18n
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

class AuraApplication : Application(), SingletonImageLoader.Factory {
    internal val globalMaterial by lazy { btm.m.auraplayer.ui.GlobalMaterialStore(this) }
    internal val hdrCoverDatabase by lazy { HdrCoverDatabase(this) }

    internal val localArtworkThumbnailCache by lazy {
        DiskCache.Builder()
            .directory(noBackupFilesDir.resolve(LocalArtworkThumbnail.CACHE_DIRECTORY).toOkioPath())
            .maxSizeBytes(128L * 1024 * 1024)
            .build()
    }
    lateinit var nowPlaying: btm.m.auraplayer.playback.NowPlayingSettings; private set
    lateinit var rearScreen: btm.m.auraplayer.rear.RearScreenSettings; private set
    lateinit var llmTranslation: btm.m.auraplayer.lyrics.LlmTranslationSettings; private set
    lateinit var rearPrivilege: btm.m.auraplayer.rear.RearScreenPrivilegeManager; private set
    lateinit var effects: btm.m.auraplayer.audio.EffectsStore; private set
    lateinit var auraSing: btm.m.auraplayer.sing.AuraSingEngine; private set
    lateinit var auraMix: btm.m.auraplayer.auramix.AuraMixSettings; private set
    lateinit var settings: AuraSettings; private set
    lateinit var cutoutRing: CutoutRingSettings; private set
    lateinit var desktopWidget: DesktopWidgetSettings; private set
    lateinit var cutoutRingController: btm.m.auraplayer.ui.CutoutRingOverlayController; private set
    lateinit var lyricLibrary: btm.m.auraplayer.lyrics.LyricLibraryStore; private set
    lateinit var lyricsRepository: btm.m.auraplayer.lyrics.LyricsRepository; private set
    lateinit var floatingLyrics: FloatingLyricsSettings; private set
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var floatingLyricsController: btm.m.auraplayer.ui.FloatingLyricsOverlayController; private set
    lateinit var hyperIslandLyrics: HyperIslandLyricsSettings; private set
    lateinit var lyriconProviderController: btm.m.auraplayer.playback.LyriconProviderController; private set
    lateinit var hyperIslandLyricsController: btm.m.auraplayer.playback.HyperIslandLyricsController; private set
    internal lateinit var navigationMaterial: btm.m.auraplayer.ui.navigation.NavigationMaterialStore; private set
    lateinit var history: LibraryHistory; private set
    internal lateinit var dailyCache: CloudDailyCache; private set
    internal lateinit var bodianDiscoverCache: BodianDiscoverCache; private set
    lateinit var lyricBookmarks: LyricBookmarkStore; private set
    lateinit var neteaseListenStore: NeteaseListenStore; private set
    lateinit var listeningProfileStore: ListeningProfileStore; private set
    lateinit var session: SecureSession; private set
    lateinit var api: NeteaseApi; private set
    lateinit var qq: QqMusicApi; private set
    lateinit var bodian: BodianApi; private set
    /** Imported LX custom sources; playback resolution uses them as a fallback for catalog songs. */
    lateinit var lxSources: LxSourceManager; private set
    /** 统一四档音源路由器，串联官方通道与私有 .js 音源。 */
    lateinit var audioRouter: AudioSourceRouter; private set
    @Volatile var bodianSession: BodianSession = BodianSession.EMPTY; private set
    @Volatile var qqEndpoint: String = ""; private set
    @Volatile var qqUin: String = ""; private set
    @Volatile var qqCookie: String = ""; private set
    @Volatile var qqAccountsState: MultiAccountState = MultiAccountState(); private set
    @Volatile var accountsState: MultiAccountState = MultiAccountState(); private set
    @Volatile var cookie: String = ""; private set
    @Volatile var endpoint: String = ""; private set
    override fun onCreate() {
        super.onCreate()
        settings = AuraSettings(this)
        navigationMaterial = btm.m.auraplayer.ui.navigation.NavigationMaterialStore(this)
        nowPlaying = btm.m.auraplayer.playback.NowPlayingSettings(this)
        rearScreen = btm.m.auraplayer.rear.RearScreenSettings(this)
        llmTranslation = btm.m.auraplayer.lyrics.LlmTranslationSettings(this)
        rearPrivilege = btm.m.auraplayer.rear.RearScreenPrivilegeManager(this)
        effects = btm.m.auraplayer.audio.EffectsStore(this)
        effects.registerProcessUsbMonitor()
        auraSing = btm.m.auraplayer.sing.AuraSingEngine(this)
        auraMix = btm.m.auraplayer.auramix.AuraMixSettings(this)
        history = LibraryHistory(this)
        dailyCache = CloudDailyCache(this)
        bodianDiscoverCache = BodianDiscoverCache(this)
        lyricBookmarks = LyricBookmarkStore(this)
        neteaseListenStore = NeteaseListenStore(this)
        listeningProfileStore = ListeningProfileStore(this)
        session = SecureSession(this)
        accountsState = MultiAccountStateCodec.decode(session.read())
        cookie = accountsState.activeCookie
        endpoint = getSharedPreferences("aura.cloud", MODE_PRIVATE).getString("endpoint", "").orEmpty()
        val sharedMetadataCache = CloudMetadataCache(cacheDir.resolve("cloud-metadata"))
        api = NeteaseApi({ endpoint }, { cookie }, metadataCache = sharedMetadataCache)
        getSharedPreferences("aura.cloud", MODE_PRIVATE).let {
            qqEndpoint = it.getString("qqEndpoint", "").orEmpty(); qqUin = it.getString("qqUin", "").orEmpty()
        }
        val qqPrefs = getSharedPreferences("aura.cloud", MODE_PRIVATE)
        val legacyQq = qqPrefs.getLong("qqUserId", 0L).takeIf { it > 0L }?.let { id ->
            CloudAccount(id, qqPrefs.getString("qqNickname", "").orEmpty().ifBlank { "QQ $id" },
                qqPrefs.getString("qqAvatar", "").orEmpty())
        }
        qqAccountsState = MultiAccountStateCodec.migrateLegacyAccount(MultiAccountStateCodec.decode(session.readQq()), legacyQq)
        qqCookie = qqAccountsState.activeCookie
        qqAccountsState.activeAccount?.let { qqUin = it.userId.toString() }
        session.saveQq(MultiAccountStateCodec.encode(qqAccountsState))
        qqPrefs.edit().remove("qqUserId").remove("qqNickname").remove("qqAvatar").apply()
        qq = QqMusicApi({ qqEndpoint }, { qqUin }, { qqCookie }, metadataCache = sharedMetadataCache)
        bodianSession = BodianSession.decode(session.readBodian())
        bodian = BodianApi(deviceId = ::bodianDeviceId, session = { bodianSession })
        lxSources = LxSourceManager(this)
        seedBuiltinLxSource()
        audioRouter = AudioSourceRouter(
            modeProvider = { settings.value.audioSourceRoutingMode },
            neteaseApi = { api },
            qqApi = { qq },
            bodianApi = { bodian },
            lxSources = { lxSources },
        )
        lyricsRepository = btm.m.auraplayer.lyrics.LyricsRepository(
            context = this,
            llmConfigProvider = { llmTranslation.current },
            llmApiKeyProvider = { llmTranslation.apiKeyFor() },
            preferEmbeddedLyricsProvider = { nowPlaying.state.value.preferEmbeddedLyrics },
            lyricLibraryProvider = { lyricLibrary },
            preferLyricLibraryProvider = { nowPlaying.state.value.preferLyricLibrary },
            lxLyricProvider = { song ->
                if (!song.isLx) null else lxSources.lyric(song.lxPlatformFromUri(), song.lxMusicInfoFromUri())
            },
        )
        I18n.initialize(this, settings.value.language)
        cutoutRing = CutoutRingSettings(this)
        desktopWidget = DesktopWidgetSettings(this)
        cutoutRingController = btm.m.auraplayer.ui.CutoutRingOverlayController(this, cutoutRing)
        lyricLibrary = btm.m.auraplayer.lyrics.LyricLibraryStore(this)
        floatingLyrics = FloatingLyricsSettings(this)
        floatingLyricsController = btm.m.auraplayer.ui.FloatingLyricsOverlayController(this, floatingLyrics)
        hyperIslandLyrics = HyperIslandLyricsSettings(this)
        lyriconProviderController = btm.m.auraplayer.playback.LyriconProviderController(this)
        hyperIslandLyricsController = btm.m.auraplayer.playback.HyperIslandLyricsController(this, hyperIslandLyrics)
        btm.m.auraplayer.download.MusicDownloads.resumePending(this)
        if (btm.m.auraplayer.widget.WidgetUpdateCoordinator.hasActiveWidgets(this)) {
            btm.m.auraplayer.widget.WidgetUpdateCoordinator.requestUpdate(this)
        }
    }

    /** 自用版内置 HelloWorld 音源；已有同名源时只跳过，避免重复导入。不接入音源的构建不执行。 */
    private fun seedBuiltinLxSource() {
        if (!BuildConfig.BUILTIN_LX_SOURCE) return
        ioScope.launch {
            runCatching {
                val script = assets.open("lx/helloworld.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val builtinName = LxScriptMeta.parse(script)["name"].orEmpty()
                if (builtinName.isNotBlank() && lxSources.all().any { it.name == builtinName }) return@launch
                lxSources.import(script, "builtin://helloworld.js", "HelloWorld")
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        cutoutRingController.onConfigurationChanged()
        floatingLyricsController.onConfigurationChanged()
        if (btm.m.auraplayer.widget.WidgetUpdateCoordinator.hasActiveWidgets(this)) {
            btm.m.auraplayer.widget.WidgetUpdateCoordinator.requestUpdate(this)
        }
    }
    override fun newImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(CloudImageResizeInterceptor())
            add(OkHttpNetworkFetcherFactory(callFactory = { CloudHttpClient.media }))
            add(LocalAudioArtworkFetcher.Factory(context))
            add(LocalArtworkThumbnail.Factory { localArtworkThumbnailCache })
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, .15).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("artwork").toOkioPath()).maxSizeBytes(256L * 1024 * 1024).build() }
        .build()
    private fun persistAccounts(next: MultiAccountState) {
        accountsState = next
        cookie = next.activeCookie
        val encoded = MultiAccountStateCodec.encode(next)
        if (encoded.isEmpty()) session.clear() else session.save(encoded)
    }
    fun savedAccounts(): List<StoredCloudAccount> = accountsState.accounts
    fun activeStoredAccount(): StoredCloudAccount? = accountsState.activeAccount
    fun neteaseAudioCacheScope(): String {
        activeStoredAccount()?.userId?.takeIf { it > 0L }?.let { return "u$it" }
        val activeCookie = cookie.trim()
        return if (activeCookie.isNotEmpty()) "c${CloudMetadataCache.digest(activeCookie).take(12)}" else "guest"
    }
    fun qqAudioCacheScope(): String {
        activeStoredQqAccount()?.userId?.takeIf { it > 0L }?.let { return "q$it" }
        val uin = qqUin.trim()
        if (uin.isNotEmpty() && uin != "0") return "q$uin"
        val activeCookie = qqCookie.trim()
        return if (activeCookie.isNotEmpty()) "c${CloudMetadataCache.digest(activeCookie).take(12)}" else "guest"
    }
    fun saveAccountSession(user: CloudAccount, cookieValue: String) =
        persistAccounts(MultiAccountStateCodec.upsertAndActivate(accountsState, user, cookieValue))
    fun switchAccount(userId: Long): StoredCloudAccount? {
        persistAccounts(MultiAccountStateCodec.switchActive(accountsState, userId))
        return accountsState.activeAccount
    }
    fun removeAccount(userId: Long): StoredCloudAccount? {
        persistAccounts(MultiAccountStateCodec.removeAccount(accountsState, userId))
        return accountsState.activeAccount
    }
    fun saveCookie(value: String) {
        persistAccounts(MultiAccountState(legacyCookie = value.trim()))
    }
    fun clearCookie() {
        persistAccounts(MultiAccountStateCodec.deactivateActive(accountsState))
    }
    fun useOfficialService() {
        if (endpoint.isNotBlank()) clearCookie()
        endpoint = ""
        getSharedPreferences("aura.cloud", MODE_PRIVATE).edit().remove("endpoint").apply()
    }
    fun saveBodianSession(value: BodianSession) {
        bodianSession = value
        session.saveBodian(value.encode())
    }

    fun clearBodianSession() {
        bodianSession = BodianSession.EMPTY
        session.clearBodian()
    }

    /** 波点用 devid/qimei36 识别设备，生成一次后必须持久化复用，每次换新会触发风控。 */
    private fun bodianDeviceId(): String {
        val prefs = getSharedPreferences("aura.cloud", MODE_PRIVATE)
        prefs.getString("bodianDeviceId", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val bytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val id = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("bodianDeviceId", id).apply()
        return id
    }

    /** Saves the self-hosted QQMusicApi address, QQ number and optional y.qq.com cookie. A blank endpoint uses official QQ endpoints. */
    fun saveQq(endpointValue: String, uin: String, cookieValue: String) {
        val normalized = endpointValue.trim().takeIf { it.isNotEmpty() }?.let { NeteaseApi.normalizeEndpoint(it) }.orEmpty()
        qqEndpoint = normalized
        persistQqAccounts(qqAccountsState.copy(activeUserId = 0L, legacyCookie = cookieValue.trim()))
        qqUin = QqSession.normalizeUin(uin).ifEmpty { QqSession(qqCookie).uin() }
        getSharedPreferences("aura.cloud", MODE_PRIVATE).edit()
            .putString("qqEndpoint", qqEndpoint).putString("qqUin", qqUin).apply()
    }
    fun useQqOfficialService() {
        if (qqEndpoint.isNotBlank()) clearQqSession()
        qqEndpoint = ""
        getSharedPreferences("aura.cloud", MODE_PRIVATE).edit().remove("qqEndpoint").apply()
    }
    fun saveQqAccount(user: CloudAccount, cookieValue: String) {
        persistQqAccounts(MultiAccountStateCodec.upsertAndActivate(qqAccountsState, user, cookieValue))
    }
    private fun persistQqAccounts(next: MultiAccountState) {
        qqAccountsState = next
        qqCookie = next.activeCookie
        qqUin = next.activeAccount?.userId?.toString() ?: QqSession(qqCookie).uin()
        session.saveQq(MultiAccountStateCodec.encode(next))
        getSharedPreferences("aura.cloud", MODE_PRIVATE).edit().putString("qqUin", qqUin).apply()
    }
    fun savedQqAccounts(): List<StoredCloudAccount> = qqAccountsState.accounts
    fun activeStoredQqAccount(): StoredCloudAccount? = qqAccountsState.activeAccount
    fun savedQqAccount(): CloudAccount? = qqAccountsState.activeAccount?.toAccount()
    fun switchQqAccount(userId: Long): StoredCloudAccount? {
        persistQqAccounts(MultiAccountStateCodec.switchActive(qqAccountsState, userId))
        return qqAccountsState.activeAccount
    }
    fun removeQqAccount(userId: Long): StoredCloudAccount? {
        persistQqAccounts(MultiAccountStateCodec.removeAccount(qqAccountsState, userId))
        return qqAccountsState.activeAccount
    }
    fun clearQqSession() = persistQqAccounts(MultiAccountStateCodec.deactivateActive(qqAccountsState))
    fun saveEndpoint(value: String) {
        val normalized = NeteaseApi.normalizeEndpoint(value)
        if (endpoint != normalized) clearCookie()
        endpoint = normalized
        getSharedPreferences("aura.cloud", MODE_PRIVATE).edit().putString("endpoint", normalized).apply()
    }
}
