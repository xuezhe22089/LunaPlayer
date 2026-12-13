package btm.m.auraplayer.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

internal val homeContentSources = listOf("local", "netease", PROVIDER_QQ, PROVIDER_BODIAN, PROVIDER_LX)

internal fun normalizeHomeContent(value: String?) = when {
    value == "cloud" || value == "netease" -> "netease"
    value == PROVIDER_QQ -> PROVIDER_QQ
    value == PROVIDER_BODIAN -> PROVIDER_BODIAN
    value == PROVIDER_LX -> PROVIDER_LX
    value == "local" -> "local"
    value != null && value.startsWith("plugin:") && value.length > 7 -> value
    // 新装（prefs 里没有值）或非法值，默认落在波点音乐。
    else -> PROVIDER_BODIAN
}

internal val NAVIGATION_OFFSET_DP_RANGE = -64..96
internal val UI_SCALE_PERCENT_HUNDREDTHS_RANGE = 4_000..20_000
internal const val DEFAULT_UI_SCALE_PERCENT = 100
internal val LOCAL_BANNER_HEIGHT_DP_RANGE = 80..360
internal val HOME_BACKGROUND_BLUR_DP_RANGE = 8..120
internal val HOME_SIDEBAR_WIDTH_PERCENT_RANGE = 76..92
internal val HOME_SIDEBAR_CORNER_DP_RANGE = 0..48
internal val HOME_SIDEBAR_BLUR_OFFSET_RANGE = -64..72
internal val HOME_SIDEBAR_TOP_SONG_LIMITS = listOf(3, 6, 10)
internal val HOME_SIDEBAR_TOP_ALBUM_LIMITS = listOf(2, 4, 6)
internal val SEARCH_DEBOUNCE_MS_RANGE = 100..800
internal val SEARCH_HISTORY_LIMITS = listOf(5, 10, 15, 20)
internal val SEARCH_BACKGROUND_PERCENT_RANGE = -100..100
internal val SEARCH_BACKGROUND_DARKEN_PERCENT_RANGE = 0..100

enum class SearchMaterial(
    val key: String,
    val glassMaterial: AppGlassMaterial?,
) {
    FOLLOW_GLOBAL("follow_global", null),
    HYPER_GLASS("hyper_glass", AppGlassMaterial.HYPER_GLASS),
    LIQUID_GLASS("liquid_glass", AppGlassMaterial.GLASS),
    SOLID("solid", AppGlassMaterial.GLASS);

    companion object {
        fun fromKey(key: String?): SearchMaterial = entries.firstOrNull { it.key == key } ?: FOLLOW_GLOBAL
    }
}

enum class SearchContentScope(val key: String) {
    LOCAL("local"),
    CLOUD("cloud");

    companion object {
        val ALL_SET: Set<SearchContentScope> = entries.toSet()
        fun fromKey(raw: String?): SearchContentScope? = entries.firstOrNull { it.key == raw }
    }
}

enum class LocalSearchField(val key: String) {
    TITLE("title"),
    ARTIST("artist"),
    ALBUM("album"),
    FILENAME("filename");

    companion object {
        val DEFAULT_SET: Set<LocalSearchField> = setOf(TITLE, ARTIST, ALBUM)
        fun fromKey(raw: String?): LocalSearchField? = entries.firstOrNull { it.key == raw }
    }
}

data class SearchSettingsConfig(
    val sources: Set<SearchContentScope> = SearchContentScope.ALL_SET,
    val defaultScope: SearchContentScope = SearchContentScope.LOCAL,
    val showCategoryTabs: Boolean = true,
    val defaultCategory: SearchCategory = SearchCategory.ALL,
    val localFields: Set<LocalSearchField> = LocalSearchField.DEFAULT_SET,
    val multiKeyword: Boolean = true,
    val ignoreCase: Boolean = true,
    val prioritizeTitleMatch: Boolean = true,
    val autoFocusKeyboard: Boolean = true,
    val restoreSearchOnBack: Boolean = true,
    val rememberQuery: Boolean = true,
    val rememberFilters: Boolean = false,
    val historyEnabled: Boolean = true,
    val historyLimit: Int = 10,
    val debounceMs: Int = 300,
    val closeOnPlay: Boolean = false,
    val showResultMore: Boolean = true,
    val material: SearchMaterial = SearchMaterial.FOLLOW_GLOBAL,
    val fullScreenBlurPercent: Int = 0,
    val fullScreenOpacityPercent: Int = 0,
    val fullScreenDarkenPercent: Int = 0,
    val searchLyrics: Boolean = true,
) {

    internal fun categories(scope: SearchContentScope, cloudSource: String): List<SearchCategory> {
        // 波点只有单曲搜索，没有歌词、电台与播客分类。
        val netease = scope == SearchContentScope.CLOUD &&
            cloudSource != PROVIDER_QQ && cloudSource != PROVIDER_BODIAN && cloudSource != PROVIDER_LX
        return SearchCategory.entries.filter { category ->
            when (category) {
                SearchCategory.LYRICS -> searchLyrics && cloudSource != PROVIDER_BODIAN && cloudSource != PROVIDER_LX
                SearchCategory.VOICE, SearchCategory.BLOG -> netease
                else -> true
            }
        }
    }

    fun effectiveSources(cloudDisabled: Boolean): Set<SearchContentScope> =
        if (cloudDisabled) setOf(SearchContentScope.LOCAL)
        else sources.ifEmpty { setOf(SearchContentScope.LOCAL) }

    fun effectiveDefaultScope(cloudDisabled: Boolean): SearchContentScope {
        val allowed = effectiveSources(cloudDisabled)
        return if (defaultScope in allowed) defaultScope else allowed.first()
    }

    fun normalized(): SearchSettingsConfig {
        val safeSources = sources.ifEmpty { setOf(SearchContentScope.LOCAL) }
        val safeDefault = if (defaultScope in safeSources) defaultScope else safeSources.first()
        val safeFields = localFields.ifEmpty { setOf(LocalSearchField.TITLE) }
        val safeDebounce = ((debounceMs.coerceIn(SEARCH_DEBOUNCE_MS_RANGE) + 25) / 50) * 50
        val safeHistoryLimit = if (historyLimit in SEARCH_HISTORY_LIMITS) historyLimit else 10
        return copy(
            sources = safeSources,
            defaultScope = safeDefault,
            localFields = safeFields,
            historyLimit = safeHistoryLimit,
            debounceMs = safeDebounce.coerceIn(SEARCH_DEBOUNCE_MS_RANGE),
            fullScreenBlurPercent = fullScreenBlurPercent.coerceIn(SEARCH_BACKGROUND_PERCENT_RANGE),
            fullScreenOpacityPercent = fullScreenOpacityPercent.coerceIn(SEARCH_BACKGROUND_PERCENT_RANGE),
            fullScreenDarkenPercent = fullScreenDarkenPercent.coerceIn(SEARCH_BACKGROUND_DARKEN_PERCENT_RANGE),
        )
    }
}

enum class SidebarSwipeGesture(val key: String) {
    DISABLED("disabled"),
    LEFT("left"),
    RIGHT("right"),
    BOTH("both");

    companion object {
        fun fromKey(raw: String?): SidebarSwipeGesture = entries.firstOrNull { it.key == raw } ?: DISABLED
    }
}

data class HomeSidebarConfig(
    val enabled: Boolean = true,
    val sources: Set<ListeningSource> = ListeningSource.ALL_SET,
    val defaultPeriod: ArchivePeriod = ArchivePeriod.WEEK,
    val swipeGesture: SidebarSwipeGesture = SidebarSwipeGesture.DISABLED,
    val showHeaderButton: Boolean = true,
    val showDurationCard: Boolean = true,
    val showHeatmap: Boolean = true,
    val showTopSongs: Boolean = true,
    val topSongsLimit: Int = 6,
    val showTopAlbums: Boolean = true,
    val topAlbumsLimit: Int = 4,
    val widthPercent: Int = 86,
    val followScreenCorner: Boolean = true,
    val cornerRadiusDp: Int = 28,
    val showBorder: Boolean = true,
    val sidebarBlurOffset: Int = 0,
    val backdropBlur: Boolean = true,
    val fullScreenBlurOffset: Int = 0,
) {
    fun normalized(): HomeSidebarConfig = copy(
        sources = sources.ifEmpty { setOf(ListeningSource.LOCAL) },
        topSongsLimit = if (topSongsLimit in HOME_SIDEBAR_TOP_SONG_LIMITS) topSongsLimit else 6,
        topAlbumsLimit = if (topAlbumsLimit in HOME_SIDEBAR_TOP_ALBUM_LIMITS) topAlbumsLimit else 4,
        widthPercent = widthPercent.coerceIn(HOME_SIDEBAR_WIDTH_PERCENT_RANGE),
        cornerRadiusDp = cornerRadiusDp.coerceIn(HOME_SIDEBAR_CORNER_DP_RANGE),
        sidebarBlurOffset = sidebarBlurOffset.coerceIn(HOME_SIDEBAR_BLUR_OFFSET_RANGE),
        fullScreenBlurOffset = fullScreenBlurOffset.coerceIn(HOME_SIDEBAR_BLUR_OFFSET_RANGE),
    )
}

enum class LocalBannerStyle {
    NONE,
    ROUNDED_CARD,
    IMMERSIVE,
    IMMERSIVE_GLASS,
    GLASS_POSTER,
    AURORA_AMBIENT,
}

enum class HomeBackgroundStyle {
    DEFAULT,
    COLOR,
    COLOR_BLUR,
}

enum class ColorExtractionMode(val prefValue: String) {
    OFF("off"),
    OKLAB("oklab"),
    MONET("monet");

    companion object {
        fun fromPref(raw: String?, legacyMonet: Boolean = false): ColorExtractionMode = when (raw) {
            "off" -> OFF
            "oklab" -> OKLAB
            "monet" -> MONET
            else -> if (legacyMonet) MONET else OFF
        }
    }
}

enum class BannerMotionPlayMode {
    OFF,
    ONCE,
    REVERSE,
    LOOP,
}

enum class HomeBannerTarget(val imagePrefix: String) {
    LOCAL("banner"),
    NETEASE("netease-banner"),
    QQ("qq-banner"),
}

enum class HomeSectionTarget {
    NETEASE,
    QQ,
}

internal val NETEASE_HOME_SECTION_IDS = listOf(
    "daily_radar",
    "singles",
    "recent",
    "recommend",
    "charts",
    "banners",
    "follow",
    "discover_albums",
)

internal val QQ_HOME_SECTION_IDS = listOf(
    "daily_radar",
    "singles",
    "playlists",
    "charts",
    "discover_albums",
)

internal fun defaultHomeSectionOrder(target: HomeSectionTarget): List<String> = when (target) {
    HomeSectionTarget.NETEASE -> NETEASE_HOME_SECTION_IDS
    HomeSectionTarget.QQ -> QQ_HOME_SECTION_IDS
}

data class HomeSectionLayoutConfig(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
) {
    fun normalized(target: HomeSectionTarget): HomeSectionLayoutConfig {
        val defaults = defaultHomeSectionOrder(target)
        val valid = defaults.toSet()
        val seen = LinkedHashSet<String>(defaults.size)
        if (target == HomeSectionTarget.QQ && "daily_radar" !in order) seen.add("daily_radar")
        order.forEach { if (it in valid) seen.add(it) }
        defaults.forEach { seen.add(it) }
        val normalizedHidden = hidden.filterTo(LinkedHashSet()) { it in valid }
        val visibleOrder = seen.filter { it !in normalizedHidden }
        val hiddenOrder = seen.filter { it in normalizedHidden }
        return HomeSectionLayoutConfig(
            order = visibleOrder + hiddenOrder,
            hidden = normalizedHidden,
        )
    }
}

data class HomeBannerConfig(
    val style: LocalBannerStyle = LocalBannerStyle.NONE,
    val imagePath: String = "",
    val motionPlayMode: BannerMotionPlayMode = BannerMotionPlayMode.LOOP,
    val styleConfigs: Map<LocalBannerStyle, LocalBannerStyleConfig> = emptyMap(),
    val followTarget: HomeBannerTarget? = null,
) {
    fun styleConfig(targetStyle: LocalBannerStyle = style): LocalBannerStyleConfig =
        (styleConfigs[targetStyle] ?: defaultLocalBannerStyleConfig(targetStyle)).normalized()

    fun withStyleConfig(
        targetStyle: LocalBannerStyle = style,
        transform: (LocalBannerStyleConfig) -> LocalBannerStyleConfig,
    ): HomeBannerConfig {
        val updated = transform(styleConfig(targetStyle)).normalized()
        return copy(styleConfigs = styleConfigs + (targetStyle to updated))
    }
}

data class LocalBannerStyleConfig(
    val heightDp: Int = 180,
    val glassRefraction: Int = 100,
    val glassBlur: Int = 100,
    val glassOpacity: Int = 100,
    val glassHighlight: Int = 100,
    val glassCorner: Int = 0,
    val glassDispersion: Boolean = true,
    val backgroundStyle: HomeBackgroundStyle = HomeBackgroundStyle.DEFAULT,
    val backgroundBlurDp: Int = 36,
) {
    fun normalized(): LocalBannerStyleConfig = copy(
        heightDp = heightDp.coerceIn(LOCAL_BANNER_HEIGHT_DP_RANGE),
        glassRefraction = glassRefraction.coerceIn(0, 200),
        glassBlur = glassBlur.coerceIn(0, 300),
        glassOpacity = glassOpacity.coerceIn(0, 250),
        glassHighlight = glassHighlight.coerceIn(0, 200),
        glassCorner = glassCorner.coerceIn(-64, 96),
        backgroundBlurDp = backgroundBlurDp.coerceIn(HOME_BACKGROUND_BLUR_DP_RANGE),
    )
}

internal fun defaultLocalBannerHeightDp(style: LocalBannerStyle): Int = when (style) {
    LocalBannerStyle.NONE -> LOCAL_BANNER_HEIGHT_DP_RANGE.first
    LocalBannerStyle.ROUNDED_CARD -> 180
    LocalBannerStyle.IMMERSIVE -> 210
    LocalBannerStyle.IMMERSIVE_GLASS -> 220
    LocalBannerStyle.GLASS_POSTER -> 206
    LocalBannerStyle.AURORA_AMBIENT -> 96
}

internal fun defaultLocalBannerStyleConfig(style: LocalBannerStyle): LocalBannerStyleConfig =
    LocalBannerStyleConfig(heightDp = defaultLocalBannerHeightDp(style)).normalized()

enum class AppGlassMaterial(val preferenceValue: String) {
    GLASS("glass"),
    HYPER_GLASS("hyper_glass"),
    SOFT_GLASS("soft_glass");

    companion object {
        fun fromPreference(value: String?): AppGlassMaterial =
            entries.firstOrNull { it.preferenceValue == value } ?: GLASS
    }
}

enum class LiquidGlassVersion(val number: Int) {
    V26(26),
    V27(27);

    companion object {
        fun fromPreference(value: Int): LiquidGlassVersion = entries.firstOrNull { it.number == value } ?: V26
    }
}

enum class SettingsIconFamily(val preferenceValue: String) {
    HYPER_OS("hyper_os"),
    IOS("ios");

    companion object {
        fun fromPreference(value: String?): SettingsIconFamily =
            entries.firstOrNull { it.preferenceValue == value } ?: HYPER_OS
    }
}

enum class SettingsIconStyle(val preferenceValue: String) {
    NONE("none"),
    ELEMENT("element"),
    ROUNDED("rounded"),
    CIRCLE("circle"),
    HOLLOW("hollow");

    companion object {
        fun fromPreference(value: String?): SettingsIconStyle =
            entries.firstOrNull { it.preferenceValue == value } ?: ROUNDED
    }
}

enum class UiScalePreset(val percent: Int?) {
    PERCENT_50(50),
    PERCENT_75(75),
    PERCENT_100(DEFAULT_UI_SCALE_PERCENT),
    PERCENT_125(125),
    PERCENT_150(150),
    CUSTOM(null);

    companion object {
        fun fromPreference(value: String?): UiScalePreset =
            entries.firstOrNull { it.name == value } ?: PERCENT_100
    }
}

enum class BottomNavigationTab(val key: String) {
    HOME("home"),
    CLOUD("cloud"),
    LOCAL("local");

    companion object {
        val defaults = entries.toSet()
    }
}

data class Appearance(
    val navigation: String = "hyper_os_floating",
    val appGlassMaterial: AppGlassMaterial = AppGlassMaterial.GLASS,
    val liquidGlassVersion: LiquidGlassVersion = LiquidGlassVersion.V26,
    val settingsIconFamily: SettingsIconFamily = SettingsIconFamily.HYPER_OS,
    val settingsIconStyle: SettingsIconStyle = SettingsIconStyle.ROUNDED,
    val hapticStrength: HapticStrength = HapticStrength.DEFAULT,
    val customHapticStrengthTenths: Int = DEFAULT_HAPTIC_STRENGTH_TENTHS,
    val navigationOffsetDp: Int = 0,
    val uiScalePreset: UiScalePreset = UiScalePreset.PERCENT_100,
    val customUiScalePercentHundredths: Int = DEFAULT_UI_SCALE_PERCENT * 100,
    val labels: String = "icon_and_text",
    val predictive: Boolean = true,
    val maxBackProgress: Float = .9f,
    val theme: String = "system",
    val uiStyle: String = "hyper",
    val colorExtractionMode: ColorExtractionMode = ColorExtractionMode.OFF,
    val color: String = "system",
    val customColor: Int = 0xFF7962D9.toInt(),
    val palette: Int = 0,
    val colorSpec: Int = 0,
    val language: String = "zh",
    /** 新装默认落在波点音乐。 */
    val homeContent: String = PROVIDER_BODIAN,
    val whitelist: Boolean = false,
    val durationFilter: Boolean = false,
    val minimumSeconds: Int = 0,
    val blacklist: Set<String> = emptySet(),
    val filenameBlockRules: FilenameBlockRules = FilenameBlockRules(),
    val disableAdvancedMaterial: Boolean = false,
    val adaptIrregularCovers: Boolean = false,
    val hdrHighlights: Boolean = false,
    val hdrCoverArt: Boolean = false,
    val hdrControlPeakGain: Float = DEFAULT_HDR_PEAK_GAIN,
    /** Which cloud provider(s) the Cloud tab shows: "netease", "qq" or "all". */
    val cloudSource: String = "all",
    /** Cloud search provider, independent of the providers displayed in the Cloud tab. 新装默认波点。 */
    val cloudSearchSource: String = PROVIDER_BODIAN,
    /** Catalog platform used when cloudSearchSource is 落雪音源; LX sources themselves only resolve URLs. */
    val lxSearchPlatform: String = LxPlatforms.KUWO,
    /** 四档音源调度策略（官方优先回退私有 / 仅官方 / 私有优先回退官方 / 仅私有）。 */
    val audioSourceRoutingMode: AudioSourceRoutingMode = AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE,
    /** Pure local player mode: hides and disables every cloud feature. */
    val cloudDisabled: Boolean = false,
    val heartbeatEnabled: Boolean = true,
    val neteaseScrobbleEnabled: Boolean = true,
    val neteaseShowVipBadge: Boolean = false,
    val neteaseShowCloudUpload: Boolean = false,
    val qqShowVipBadge: Boolean = false,
    val cloudShowVipLevel: Boolean = false,
    /** 车载蓝牙歌词：把 MediaMetadata.title 换成当前歌词行。 */
    val bluetoothLyricEnabled: Boolean = true,
    /** 状态栏歌词胶囊：仅 Android 16+ 生效。 */
    val statusBarCapsuleEnabled: Boolean = true,
    /** 胶囊与播放通知合并：只保留一条通知，默认开启。 */
    val statusBarCapsuleMerged: Boolean = true,
    val localAvatarPath: String = "",
    val localUserName: String = "",
    val localHomeSignature: String = "",
    val localBannerStyle: LocalBannerStyle = LocalBannerStyle.NONE,
    val localBannerPath: String = "",
    val localBannerMotionPlayMode: BannerMotionPlayMode = BannerMotionPlayMode.LOOP,
    val localBannerGlassRefraction: Int = 100,
    val localBannerGlassBlur: Int = 100,
    val localBannerGlassOpacity: Int = 100,
    val localBannerGlassHighlight: Int = 100,
    val localBannerGlassCorner: Int = 0,
    val localBannerGlassDispersion: Boolean = true,
    val localBannerStyleConfigs: Map<LocalBannerStyle, LocalBannerStyleConfig> = emptyMap(),
    val localBannerFollowTarget: HomeBannerTarget? = null,
    val neteaseBannerConfig: HomeBannerConfig = HomeBannerConfig(),
    val qqBannerConfig: HomeBannerConfig = HomeBannerConfig(),
    val neteaseHomeLayout: HomeSectionLayoutConfig = HomeSectionLayoutConfig().normalized(HomeSectionTarget.NETEASE),
    val qqHomeLayout: HomeSectionLayoutConfig = HomeSectionLayoutConfig().normalized(HomeSectionTarget.QQ),
    val homeSidebar: HomeSidebarConfig = HomeSidebarConfig(),
    val search: SearchSettingsConfig = SearchSettingsConfig(),
    val bottomNavigationTabs: Set<BottomNavigationTab> = BottomNavigationTab.defaults,
) {
    val monet: Boolean get() = colorExtractionMode == ColorExtractionMode.MONET
    val isOklabColor: Boolean get() = colorExtractionMode == ColorExtractionMode.OKLAB
    val dynamicColorEnabled: Boolean get() = colorExtractionMode != ColorExtractionMode.OFF
    internal val hdrCoverArtEnabled: Boolean get() = hdrHighlights && hdrCoverArt
    internal val uiScale: Float get() = uiScalePreset.percent?.let { it / 100f }
        ?: (customUiScalePercentHundredths / 10_000f)

    fun visibleBottomNavigationTabs(): List<BottomNavigationTab> = BottomNavigationTab.entries.filter { tab ->
        tab in bottomNavigationTabs && !(cloudDisabled && tab == BottomNavigationTab.CLOUD)
    }.ifEmpty { listOf(BottomNavigationTab.HOME) }

    fun bannerStyleConfig(style: LocalBannerStyle): LocalBannerStyleConfig =
        (localBannerStyleConfigs[style] ?: defaultLocalBannerStyleConfig(style)).normalized()

    fun withBannerStyleConfig(
        style: LocalBannerStyle,
        transform: (LocalBannerStyleConfig) -> LocalBannerStyleConfig,
    ): Appearance {
        val updated = transform(bannerStyleConfig(style)).normalized()
        return copy(localBannerStyleConfigs = localBannerStyleConfigs + (style to updated))
    }

    fun bannerConfig(target: HomeBannerTarget): HomeBannerConfig = when (target) {
        HomeBannerTarget.LOCAL -> HomeBannerConfig(
            style = localBannerStyle,
            imagePath = localBannerPath,
            motionPlayMode = localBannerMotionPlayMode,
            styleConfigs = localBannerStyleConfigs,
            followTarget = localBannerFollowTarget,
        )

        HomeBannerTarget.NETEASE -> neteaseBannerConfig
        HomeBannerTarget.QQ -> qqBannerConfig
    }

    internal fun effectiveBannerConfig(target: HomeBannerTarget): HomeBannerConfig =
        bannerConfig(effectiveBannerTarget(target))

    internal fun effectiveBannerTarget(target: HomeBannerTarget): HomeBannerTarget =
        resolveBannerTarget(target, mutableSetOf()) ?: target

    internal fun canFollowBanner(target: HomeBannerTarget, source: HomeBannerTarget?): Boolean =
        source == null || resolveBannerTarget(source, mutableSetOf(target)) != null

    private fun resolveBannerTarget(
        start: HomeBannerTarget,
        visited: MutableSet<HomeBannerTarget>,
    ): HomeBannerTarget? {
        var current = start
        while (visited.add(current)) {
            current = bannerConfig(current).followTarget ?: return current
        }
        return null
    }

    fun withBannerConfig(
        target: HomeBannerTarget,
        transform: (HomeBannerConfig) -> HomeBannerConfig,
    ): Appearance = when (target) {
        HomeBannerTarget.LOCAL -> {
            val next = transform(bannerConfig(HomeBannerTarget.LOCAL))
            copy(
                localBannerStyle = next.style,
                localBannerPath = next.imagePath,
                localBannerMotionPlayMode = next.motionPlayMode,
                localBannerStyleConfigs = next.styleConfigs.mapValues { (_, cfg) -> cfg.normalized() },
                localBannerFollowTarget = next.followTarget,
            )
        }
        HomeBannerTarget.NETEASE -> {
            val next = transform(neteaseBannerConfig)
            copy(neteaseBannerConfig = next.copy(styleConfigs = next.styleConfigs.mapValues { (_, cfg) -> cfg.normalized() }))
        }
        HomeBannerTarget.QQ -> {
            val next = transform(qqBannerConfig)
            copy(qqBannerConfig = next.copy(styleConfigs = next.styleConfigs.mapValues { (_, cfg) -> cfg.normalized() }))
        }
    }

    fun homeLayout(target: HomeSectionTarget): HomeSectionLayoutConfig = when (target) {
        HomeSectionTarget.NETEASE -> neteaseHomeLayout.normalized(HomeSectionTarget.NETEASE)
        HomeSectionTarget.QQ -> qqHomeLayout.normalized(HomeSectionTarget.QQ)
    }

    fun withHomeLayout(
        target: HomeSectionTarget,
        transform: (HomeSectionLayoutConfig) -> HomeSectionLayoutConfig,
    ): Appearance = when (target) {
        HomeSectionTarget.NETEASE -> copy(
            neteaseHomeLayout = transform(homeLayout(HomeSectionTarget.NETEASE)).normalized(HomeSectionTarget.NETEASE),
        )
        HomeSectionTarget.QQ -> copy(
            qqHomeLayout = transform(homeLayout(HomeSectionTarget.QQ)).normalized(HomeSectionTarget.QQ),
        )
    }
}

class AuraSettings(context: Context) {
    private val appContext = context.applicationContext
    var previewColor by mutableStateOf<Int?>(null)
    private val prefs = context.getSharedPreferences("aura.settings", Context.MODE_PRIVATE)
    init {
        // 首次升级到自动歌词显示方案时，默认落到「合并显示」。
        if (!prefs.getBoolean("lyricsDisplayPresetV1", false)) {
            prefs.edit()
                .putBoolean("bluetoothLyricEnabled", true)
                .putBoolean("statusBarCapsuleEnabled", true)
                .putBoolean("statusBarCapsuleMerged", true)
                .putBoolean("lyricsDisplayPresetV1", true)
                .apply()
        }
        // 旧版本默认关闭「保留搜索界面」，导致从搜索结果进专辑后返回落在首页；升级时一次性打开。
        if (!prefs.getBoolean("searchRestoreOnBackV1", false)) {
            val current = decodeSearchSettingsConfig(prefs.getString("searchSettingsConfig", null))
            prefs.edit()
                .putString("searchSettingsConfig", encodeSearchSettingsConfig(current.copy(restoreSearchOnBack = true)))
                .putBoolean("searchRestoreOnBackV1", true)
                .apply()
        }
    }
    var value by mutableStateOf(read()); private set
    private fun read(): Appearance {
        val legacyRefraction = prefs.getInt("localBannerGlassRefraction", 100).coerceIn(0, 200)
        val legacyBlur = prefs.getInt("localBannerGlassBlur", 100).coerceIn(0, 300)
        val legacyOpacity = prefs.getInt("localBannerGlassOpacity", 100).coerceIn(0, 250)
        val legacyHighlight = prefs.getInt("localBannerGlassHighlight", 100).coerceIn(0, 200)
        val legacyCorner = prefs.getInt("localBannerGlassCorner", 0).coerceIn(-64, 96)
        val legacyDispersion = prefs.getBoolean("localBannerGlassDispersion", true)
        val hasLegacyGlassOverrides = prefs.contains("localBannerGlassRefraction") ||
            prefs.contains("localBannerGlassBlur") ||
            prefs.contains("localBannerGlassOpacity") ||
            prefs.contains("localBannerGlassHighlight") ||
            prefs.contains("localBannerGlassCorner") ||
            prefs.contains("localBannerGlassDispersion")
        val legacyGlassTemplate = LocalBannerStyleConfig(
            glassRefraction = legacyRefraction,
            glassBlur = legacyBlur,
            glassOpacity = legacyOpacity,
            glassHighlight = legacyHighlight,
            glassCorner = legacyCorner,
            glassDispersion = legacyDispersion,
        )
        val styleConfigs = decodeBannerStyleConfigs(
            raw = prefs.getString("localBannerStyleConfigs", null),
            legacyGlassTemplate = if (hasLegacyGlassOverrides) legacyGlassTemplate else null,
        )
        val navigationTabKeys = prefs.getStringSet("bottomNavigationTabs", null).orEmpty()
        return Appearance(
            navigation = prefs.getString("navigation", "hyper_os_floating")!!,
            appGlassMaterial = AppGlassMaterial.fromPreference(prefs.getString("navigationGlassMaterial", null)),
            liquidGlassVersion = LiquidGlassVersion.fromPreference(prefs.getInt("liquidGlassVersion", 26)),
            settingsIconFamily = SettingsIconFamily.fromPreference(prefs.getString("settingsIconFamily", null)),
            settingsIconStyle = SettingsIconStyle.fromPreference(prefs.getString("settingsIconStyle", null)),
            hapticStrength = HapticStrength.fromPreference(prefs.getString("hapticStrength", null)),
            customHapticStrengthTenths = prefs.getInt("customHapticStrengthTenths", DEFAULT_HAPTIC_STRENGTH_TENTHS)
                .coerceIn(CUSTOM_HAPTIC_STRENGTH_TENTHS_RANGE),
            navigationOffsetDp = prefs.getInt("navigationOffsetDp", 0).coerceIn(NAVIGATION_OFFSET_DP_RANGE),
            uiScalePreset = UiScalePreset.fromPreference(prefs.getString("uiScalePreset", null)),
            customUiScalePercentHundredths = prefs.getInt("customUiScalePercentHundredths", DEFAULT_UI_SCALE_PERCENT * 100)
                .coerceIn(UI_SCALE_PERCENT_HUNDREDTHS_RANGE),
            labels = prefs.getString("labels", "icon_and_text")!!,
            predictive = prefs.getBoolean("predictive", true),
            maxBackProgress = prefs.getFloat("backMaximum", .9f).coerceIn(.1f, 1f),
            theme = prefs.getString("theme", "system")!!,
            uiStyle = normalizeUiStyle(prefs.getString("uiStyle", "hyper")),
            colorExtractionMode = ColorExtractionMode.fromPref(
                raw = prefs.getString("colorExtractionMode", null),
                legacyMonet = prefs.getBoolean("monet", false),
            ),
            color = prefs.getString("color", "system")!!,
            customColor = prefs.getInt("customColor", 0xFF7962D9.toInt()),
            palette = prefs.getInt("palette", 0), colorSpec = prefs.getInt("colorSpec", 0),
            language = prefs.getString("language", "zh")!!,
            homeContent = normalizeHomeContent(prefs.getString("homeContent", null)),
            whitelist = prefs.getBoolean("whitelist", false),
            durationFilter = prefs.getBoolean("durationFilter", false),
            minimumSeconds = prefs.getInt("minimumSeconds", 0).coerceIn(SCAN_MINIMUM_SECONDS_RANGE),
            blacklist = prefs.getStringSet("blacklist", emptySet())!!.toSet(),
            filenameBlockRules = FilenameBlockRules(
                enabled = prefs.getBoolean("filenameBlockEnabled", true),
                keywords = prefs.getString("filenameBlockKeywords", "").orEmpty(),
                patterns = prefs.getString("filenameBlockPatterns", "").orEmpty(),
            ),
            disableAdvancedMaterial = prefs.getBoolean("disableAdvancedMaterial", false),
            adaptIrregularCovers = prefs.getBoolean("adaptIrregularCovers", false),
            hdrHighlights = prefs.getBoolean("hdrHighlights", false),
            hdrCoverArt = prefs.getBoolean("hdrCoverArt", false),
            hdrControlPeakGain = prefs.getFloat("hdrControlPeakGain", DEFAULT_HDR_PEAK_GAIN)
                .takeIf { it in HDR_PEAK_GAIN_RANGE } ?: DEFAULT_HDR_PEAK_GAIN,
            cloudSource = prefs.getString("cloudSource", "all")!!
                .takeIf { it in setOf("netease", "qq", "bodian", "all") || (it.startsWith("plugin:") && it.length > 7) }
                ?: "all",
            cloudSearchSource = normalizeCloudSearchSource(prefs.getString("cloudSearchSource", null), prefs.getString("cloudSource", "all")),
            lxSearchPlatform = LxPlatforms.normalize(prefs.getString("lxSearchPlatform", null)),
            audioSourceRoutingMode = AudioSourceRoutingMode.fromKey(prefs.getString("audioSourceRoutingMode", null)),
            cloudDisabled = prefs.getBoolean("cloudDisabled", false),
            heartbeatEnabled = prefs.getBoolean("heartbeatEnabled", true),
            neteaseScrobbleEnabled = prefs.getBoolean("neteaseScrobbleEnabled", true),
            neteaseShowVipBadge = prefs.getBoolean("neteaseShowVipBadge", false),
            neteaseShowCloudUpload = !prefs.getBoolean("cloudDisabled", false) &&
                prefs.getBoolean("neteaseShowCloudUpload", false),
            qqShowVipBadge = prefs.getBoolean("qqShowVipBadge", false),
            cloudShowVipLevel = prefs.getBoolean("cloudShowVipLevel", false),
            bluetoothLyricEnabled = prefs.getBoolean("bluetoothLyricEnabled", true),
            statusBarCapsuleEnabled = prefs.getBoolean("statusBarCapsuleEnabled", true),
            statusBarCapsuleMerged = prefs.getBoolean("statusBarCapsuleMerged", true),
            localAvatarPath = prefs.getString("localAvatarPath", "").orEmpty(),
            localUserName = prefs.getString("localUserName", "").orEmpty(),
            localHomeSignature = prefs.getString("localHomeSignature", "").orEmpty(),
            localBannerStyle = LocalBannerStyle.entries.firstOrNull { it.name == prefs.getString("localBannerStyle", null) }
                ?: LocalBannerStyle.NONE,
            localBannerPath = prefs.getString("localBannerPath", "").orEmpty(),
            localBannerMotionPlayMode = BannerMotionPlayMode.entries.firstOrNull {
                it.name == prefs.getString("localBannerMotionPlayMode", null)
            } ?: BannerMotionPlayMode.LOOP,
            localBannerGlassRefraction = legacyRefraction,
            localBannerGlassBlur = legacyBlur,
            localBannerGlassOpacity = legacyOpacity,
            localBannerGlassHighlight = legacyHighlight,
            localBannerGlassCorner = legacyCorner,
            localBannerGlassDispersion = legacyDispersion,
            localBannerStyleConfigs = styleConfigs,
            localBannerFollowTarget = HomeBannerTarget.entries.firstOrNull {
                it.name == prefs.getString("localBannerFollowTarget", null)
            },
            neteaseBannerConfig = decodeHomeBannerConfig(prefs.getString("neteaseBannerConfig", null)),
            qqBannerConfig = decodeHomeBannerConfig(prefs.getString("qqBannerConfig", null)),
            neteaseHomeLayout = decodeHomeSectionLayout(prefs.getString("neteaseHomeLayout", null), HomeSectionTarget.NETEASE),
            qqHomeLayout = decodeHomeSectionLayout(prefs.getString("qqHomeLayout", null), HomeSectionTarget.QQ),
            homeSidebar = decodeHomeSidebarConfig(prefs.getString("homeSidebarConfig", null)),
            search = decodeSearchSettingsConfig(prefs.getString("searchSettingsConfig", null)),
            bottomNavigationTabs = BottomNavigationTab.entries.filter { it.key in navigationTabKeys }.toSet()
                .ifEmpty { BottomNavigationTab.defaults },
        )
    }
    fun update(transform: (Appearance) -> Appearance) {
        val v = transform(value).let {
            it.copy(uiStyle = normalizeUiStyle(it.uiStyle), cloudSearchSource = normalizeCloudSearchSource(it.cloudSearchSource),
                neteaseShowCloudUpload = !it.cloudDisabled && it.neteaseShowCloudUpload,
                navigationOffsetDp = it.navigationOffsetDp.coerceIn(NAVIGATION_OFFSET_DP_RANGE),
                customHapticStrengthTenths = it.customHapticStrengthTenths.coerceIn(CUSTOM_HAPTIC_STRENGTH_TENTHS_RANGE),
                customUiScalePercentHundredths = it.customUiScalePercentHundredths.coerceIn(UI_SCALE_PERCENT_HUNDREDTHS_RANGE),
                bottomNavigationTabs = it.bottomNavigationTabs.ifEmpty { BottomNavigationTab.defaults },
                minimumSeconds = it.minimumSeconds.coerceIn(SCAN_MINIMUM_SECONDS_RANGE),
                localBannerGlassRefraction = it.localBannerGlassRefraction.coerceIn(0, 200),
                localBannerGlassBlur = it.localBannerGlassBlur.coerceIn(0, 300),
                localBannerGlassOpacity = it.localBannerGlassOpacity.coerceIn(0, 250),
                localBannerGlassHighlight = it.localBannerGlassHighlight.coerceIn(0, 200),
                localBannerGlassCorner = it.localBannerGlassCorner.coerceIn(-64, 96),
                localBannerStyleConfigs = it.localBannerStyleConfigs.mapValues { (_, cfg) -> cfg.normalized() },
                neteaseBannerConfig = it.neteaseBannerConfig.copy(
                    styleConfigs = it.neteaseBannerConfig.styleConfigs.mapValues { (_, cfg) -> cfg.normalized() },
                ),
                qqBannerConfig = it.qqBannerConfig.copy(
                    styleConfigs = it.qqBannerConfig.styleConfigs.mapValues { (_, cfg) -> cfg.normalized() },
                ),
                neteaseHomeLayout = it.neteaseHomeLayout.normalized(HomeSectionTarget.NETEASE),
                qqHomeLayout = it.qqHomeLayout.normalized(HomeSectionTarget.QQ),
                homeSidebar = it.homeSidebar.normalized(),
                search = it.search.normalized())
        }
        prefs.edit().putString("navigation", v.navigation).putString("labels", v.labels)
            .putString("navigationGlassMaterial", v.appGlassMaterial.preferenceValue)
            .putInt("liquidGlassVersion", v.liquidGlassVersion.number)
            .putString("settingsIconFamily", v.settingsIconFamily.preferenceValue)
            .putString("settingsIconStyle", v.settingsIconStyle.preferenceValue)
            .putString("hapticStrength", v.hapticStrength.preferenceValue)
            .putInt("customHapticStrengthTenths", v.customHapticStrengthTenths)
            .putInt("navigationOffsetDp", v.navigationOffsetDp)
            .putString("uiScalePreset", v.uiScalePreset.name)
            .putInt("customUiScalePercentHundredths", v.customUiScalePercentHundredths)
            .putStringSet("bottomNavigationTabs", v.bottomNavigationTabs.mapTo(mutableSetOf()) { it.key })
            .putBoolean("predictive", v.predictive).putFloat("backMaximum", v.maxBackProgress)
            .putString("theme", v.theme).putString("uiStyle", v.uiStyle)
            .putString("colorExtractionMode", v.colorExtractionMode.prefValue)
            .putBoolean("monet", v.colorExtractionMode == ColorExtractionMode.MONET)
            .putString("color", v.color)
            .putInt("customColor", v.customColor).putInt("palette", v.palette).putInt("colorSpec", v.colorSpec)
            .putString("language", v.language).putBoolean("whitelist", v.whitelist)
            .putString("homeContent", v.homeContent)
            .putBoolean("durationFilter", v.durationFilter).putInt("minimumSeconds", v.minimumSeconds)
            .putStringSet("blacklist", v.blacklist)
            .putBoolean("filenameBlockEnabled", v.filenameBlockRules.enabled)
            .putString("filenameBlockKeywords", v.filenameBlockRules.keywords)
            .putString("filenameBlockPatterns", v.filenameBlockRules.patterns)
            .putBoolean("disableAdvancedMaterial", v.disableAdvancedMaterial)
            .putBoolean("adaptIrregularCovers", v.adaptIrregularCovers)
            .putBoolean("hdrHighlights", v.hdrHighlights)
            .putBoolean("hdrCoverArt", v.hdrCoverArt)
            .putFloat("hdrControlPeakGain", v.hdrControlPeakGain)
            .putString("cloudSource", v.cloudSource).putString("cloudSearchSource", v.cloudSearchSource)
            .putString("lxSearchPlatform", v.lxSearchPlatform)
            .putString("audioSourceRoutingMode", v.audioSourceRoutingMode.key)
            .putBoolean("cloudDisabled", v.cloudDisabled).putBoolean("heartbeatEnabled", v.heartbeatEnabled)
            .putBoolean("neteaseScrobbleEnabled", v.neteaseScrobbleEnabled)
            .putBoolean("neteaseShowVipBadge", v.neteaseShowVipBadge)
            .putBoolean("neteaseShowCloudUpload", v.neteaseShowCloudUpload)
            .putBoolean("qqShowVipBadge", v.qqShowVipBadge)
            .putBoolean("cloudShowVipLevel", v.cloudShowVipLevel)
            .putBoolean("bluetoothLyricEnabled", v.bluetoothLyricEnabled)
            .putBoolean("statusBarCapsuleEnabled", v.statusBarCapsuleEnabled)
            .putBoolean("statusBarCapsuleMerged", v.statusBarCapsuleMerged)
            .putString("localAvatarPath", v.localAvatarPath)
            .putString("localUserName", v.localUserName)
            .putString("localHomeSignature", v.localHomeSignature)
            .putString("localBannerStyle", v.localBannerStyle.name)
            .putString("localBannerPath", v.localBannerPath)
            .putString("localBannerMotionPlayMode", v.localBannerMotionPlayMode.name)
            .putInt("localBannerGlassRefraction", v.localBannerGlassRefraction)
            .putInt("localBannerGlassBlur", v.localBannerGlassBlur)
            .putInt("localBannerGlassOpacity", v.localBannerGlassOpacity)
            .putInt("localBannerGlassHighlight", v.localBannerGlassHighlight)
            .putInt("localBannerGlassCorner", v.localBannerGlassCorner)
            .putBoolean("localBannerGlassDispersion", v.localBannerGlassDispersion)
            .putString("localBannerStyleConfigs", encodeBannerStyleConfigs(v.localBannerStyleConfigs))
            .putString("localBannerFollowTarget", v.localBannerFollowTarget?.name)
            .putString("neteaseBannerConfig", encodeHomeBannerConfig(v.neteaseBannerConfig))
            .putString("qqBannerConfig", encodeHomeBannerConfig(v.qqBannerConfig))
            .putString("neteaseHomeLayout", encodeHomeSectionLayout(v.neteaseHomeLayout, HomeSectionTarget.NETEASE))
            .putString("qqHomeLayout", encodeHomeSectionLayout(v.qqHomeLayout, HomeSectionTarget.QQ))
            .putString("homeSidebarConfig", encodeHomeSidebarConfig(v.homeSidebar))
            .putString("searchSettingsConfig", encodeSearchSettingsConfig(v.search))
            .apply()
        value = v
        btm.m.auraplayer.widget.WidgetUpdateCoordinator.requestUpdate(appContext)
    }

    companion object {
        internal fun decodeBannerStyleConfigs(
            raw: String?,
            legacyGlassTemplate: LocalBannerStyleConfig? = null,
        ): Map<LocalBannerStyle, LocalBannerStyleConfig> {
            val json = raw?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
            return LocalBannerStyle.entries.filter { it != LocalBannerStyle.NONE }.associateWith { style ->
                val defaults = defaultLocalBannerStyleConfig(style)
                val base = if (legacyGlassTemplate != null &&
                    (style == LocalBannerStyle.GLASS_POSTER || style == LocalBannerStyle.IMMERSIVE_GLASS)
                ) {
                    legacyGlassTemplate.copy(heightDp = defaults.heightDp).normalized()
                } else {
                    defaults
                }
                val item = json?.optJSONObject(style.name) ?: return@associateWith base
                val bgStyle = HomeBackgroundStyle.entries.firstOrNull {
                    it.name == item.optString("backgroundStyle")
                } ?: base.backgroundStyle
                base.copy(
                    heightDp = item.optInt("heightDp", base.heightDp),
                    glassRefraction = item.optInt("glassRefraction", base.glassRefraction),
                    glassBlur = item.optInt("glassBlur", base.glassBlur),
                    glassOpacity = item.optInt("glassOpacity", base.glassOpacity),
                    glassHighlight = item.optInt("glassHighlight", base.glassHighlight),
                    glassCorner = item.optInt("glassCorner", base.glassCorner),
                    glassDispersion = item.optBoolean("glassDispersion", base.glassDispersion),
                    backgroundStyle = bgStyle,
                    backgroundBlurDp = item.optInt("backgroundBlurDp", base.backgroundBlurDp),
                ).normalized()
            }
        }

        internal fun encodeBannerStyleConfigs(configs: Map<LocalBannerStyle, LocalBannerStyleConfig>): String =
            encodeBannerStyleConfigsJson(configs).toString()

        private fun encodeBannerStyleConfigsJson(configs: Map<LocalBannerStyle, LocalBannerStyleConfig>): JSONObject =
            JSONObject().apply {
                LocalBannerStyle.entries.filter { it != LocalBannerStyle.NONE }.forEach { style ->
                    val cfg = (configs[style] ?: defaultLocalBannerStyleConfig(style)).normalized()
                    put(style.name, JSONObject().apply {
                        put("heightDp", cfg.heightDp)
                        put("glassRefraction", cfg.glassRefraction)
                        put("glassBlur", cfg.glassBlur)
                        put("glassOpacity", cfg.glassOpacity)
                        put("glassHighlight", cfg.glassHighlight)
                        put("glassCorner", cfg.glassCorner)
                        put("glassDispersion", cfg.glassDispersion)
                        put("backgroundStyle", cfg.backgroundStyle.name)
                        put("backgroundBlurDp", cfg.backgroundBlurDp)
                    })
                }
            }

        internal fun decodeHomeBannerConfig(raw: String?): HomeBannerConfig {
            val json = raw?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: return HomeBannerConfig()
            val style = LocalBannerStyle.entries.firstOrNull { it.name == json.optString("style") }
                ?: LocalBannerStyle.NONE
            val imagePath = json.optString("imagePath", "")
            val motionPlayMode = BannerMotionPlayMode.entries.firstOrNull {
                it.name == json.optString("motionPlayMode")
            } ?: BannerMotionPlayMode.LOOP
            val styleConfigs = decodeBannerStyleConfigs(json.optJSONObject("styleConfigs")?.toString())
            val followTarget = HomeBannerTarget.entries.firstOrNull { it.name == json.optString("followTarget") }
            return HomeBannerConfig(
                style = style,
                imagePath = imagePath,
                motionPlayMode = motionPlayMode,
                styleConfigs = styleConfigs,
                followTarget = followTarget,
            )
        }

        internal fun encodeHomeBannerConfig(config: HomeBannerConfig): String =
            JSONObject().apply {
                put("style", config.style.name)
                put("imagePath", config.imagePath)
                put("motionPlayMode", config.motionPlayMode.name)
                put("styleConfigs", encodeBannerStyleConfigsJson(config.styleConfigs))
                put("followTarget", config.followTarget?.name)
            }.toString()

        internal fun decodeHomeSectionLayout(raw: String?, target: HomeSectionTarget): HomeSectionLayoutConfig {
            val json = raw?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: return HomeSectionLayoutConfig().normalized(target)
            val orderArray = json.optJSONArray("order")
            val order = buildList {
                if (orderArray != null) {
                    for (i in 0 until orderArray.length()) {
                        orderArray.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            val hiddenArray = json.optJSONArray("hidden")
            val hidden = buildSet {
                if (hiddenArray != null) {
                    for (i in 0 until hiddenArray.length()) {
                        hiddenArray.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            return HomeSectionLayoutConfig(order = order, hidden = hidden).normalized(target)
        }

        internal fun encodeHomeSectionLayout(config: HomeSectionLayoutConfig, target: HomeSectionTarget): String {
            val normalized = config.normalized(target)
            return JSONObject().apply {
                put("order", JSONArray(normalized.order))
                put("hidden", JSONArray(normalized.hidden.toList()))
            }.toString()
        }

        internal fun decodeHomeSidebarConfig(raw: String?): HomeSidebarConfig {
            val json = raw?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: return HomeSidebarConfig()
            val sourcesArray = json.optJSONArray("sources")
            val sources = if (sourcesArray != null) {
                buildSet {
                    for (i in 0 until sourcesArray.length()) {
                        ListeningSource.fromKey(sourcesArray.optString(i))?.let(::add)
                    }
                }.ifEmpty { ListeningSource.ALL_SET }
            } else {
                ListeningSource.ALL_SET
            }
            return HomeSidebarConfig(
                enabled = json.optBoolean("enabled", true),
                sources = sources,
                defaultPeriod = ArchivePeriod.fromKey(json.optString("defaultPeriod", null)),
                swipeGesture = if (json.has("swipeGesture")) {
                    SidebarSwipeGesture.fromKey(json.optString("swipeGesture"))
                } else if (json.optBoolean("swipeLeftToOpen", false)) {
                    SidebarSwipeGesture.LEFT
                } else {
                    SidebarSwipeGesture.DISABLED
                },
                showHeaderButton = json.optBoolean("showHeaderButton", true),
                showDurationCard = json.optBoolean("showDurationCard", true),
                showHeatmap = json.optBoolean("showHeatmap", true),
                showTopSongs = json.optBoolean("showTopSongs", true),
                topSongsLimit = json.optInt("topSongsLimit", 6),
                showTopAlbums = json.optBoolean("showTopAlbums", true),
                topAlbumsLimit = json.optInt("topAlbumsLimit", 4),
                widthPercent = json.optInt("widthPercent", 86),
                followScreenCorner = json.optBoolean("followScreenCorner", true),
                cornerRadiusDp = json.optInt("cornerRadiusDp", 28),
                showBorder = json.optBoolean("showBorder", true),
                sidebarBlurOffset = json.optInt("sidebarBlurOffset", 0),
                backdropBlur = json.optBoolean("backdropBlur", true),
                fullScreenBlurOffset = json.optInt("fullScreenBlurOffset", 0),
            ).normalized()
        }

        internal fun encodeHomeSidebarConfig(config: HomeSidebarConfig): String {
            val n = config.normalized()
            return JSONObject().apply {
                put("enabled", n.enabled)
                put("sources", JSONArray(n.sources.map { it.key }))
                put("defaultPeriod", n.defaultPeriod.key)
                put("swipeGesture", n.swipeGesture.key)
                put("showHeaderButton", n.showHeaderButton)
                put("showDurationCard", n.showDurationCard)
                put("showHeatmap", n.showHeatmap)
                put("showTopSongs", n.showTopSongs)
                put("topSongsLimit", n.topSongsLimit)
                put("showTopAlbums", n.showTopAlbums)
                put("topAlbumsLimit", n.topAlbumsLimit)
                put("widthPercent", n.widthPercent)
                put("followScreenCorner", n.followScreenCorner)
                put("cornerRadiusDp", n.cornerRadiusDp)
                put("showBorder", n.showBorder)
                put("sidebarBlurOffset", n.sidebarBlurOffset)
                put("backdropBlur", n.backdropBlur)
                put("fullScreenBlurOffset", n.fullScreenBlurOffset)
            }.toString()
        }

        internal fun decodeSearchSettingsConfig(raw: String?): SearchSettingsConfig {
            val json = raw?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: return SearchSettingsConfig()
            val sourcesArray = json.optJSONArray("sources")
            val sources = if (sourcesArray != null) {
                buildSet {
                    for (i in 0 until sourcesArray.length()) {
                        SearchContentScope.fromKey(sourcesArray.optString(i))?.let(::add)
                    }
                }.ifEmpty { SearchContentScope.ALL_SET }
            } else {
                SearchContentScope.ALL_SET
            }
            val fieldsArray = json.optJSONArray("localFields")
            val localFields = if (fieldsArray != null) {
                buildSet {
                    for (i in 0 until fieldsArray.length()) {
                        LocalSearchField.fromKey(fieldsArray.optString(i))?.let(::add)
                    }
                }.ifEmpty { LocalSearchField.DEFAULT_SET }
            } else {
                LocalSearchField.DEFAULT_SET
            }
            val defaultScope = SearchContentScope.fromKey(json.optString("defaultScope")) ?: SearchContentScope.LOCAL
            val defaultCategory = SearchCategory.entries.firstOrNull {
                it.name == json.optString("defaultCategory")
            } ?: SearchCategory.ALL
            return SearchSettingsConfig(
                sources = sources,
                defaultScope = defaultScope,
                showCategoryTabs = json.optBoolean("showCategoryTabs", true),
                defaultCategory = defaultCategory,
                localFields = localFields,
                multiKeyword = json.optBoolean("multiKeyword", true),
                ignoreCase = json.optBoolean("ignoreCase", true),
                prioritizeTitleMatch = json.optBoolean("prioritizeTitleMatch", true),
                autoFocusKeyboard = json.optBoolean("autoFocusKeyboard", true),
                restoreSearchOnBack = json.optBoolean("restoreSearchOnBack", true),
                rememberQuery = json.optBoolean("rememberQuery", true),
                rememberFilters = json.optBoolean("rememberFilters", false),
                historyEnabled = json.optBoolean("historyEnabled", true),
                historyLimit = json.optInt("historyLimit", 10),
                debounceMs = json.optInt("debounceMs", 300),
                closeOnPlay = json.optBoolean("closeOnPlay", false),
                showResultMore = json.optBoolean("showResultMore", true),
                material = SearchMaterial.fromKey(json.optString("material")),
                fullScreenBlurPercent = json.optInt("fullScreenBlurPercent", 0),
                fullScreenOpacityPercent = json.optInt("fullScreenOpacityPercent", 0),
                fullScreenDarkenPercent = json.optInt("fullScreenDarkenPercent", 0),
                searchLyrics = json.optBoolean("searchLyrics", true),
            ).normalized()
        }

        internal fun encodeSearchSettingsConfig(config: SearchSettingsConfig): String {
            val n = config.normalized()
            return JSONObject().apply {
                put("sources", JSONArray(n.sources.map { it.key }))
                put("defaultScope", n.defaultScope.key)
                put("showCategoryTabs", n.showCategoryTabs)
                put("defaultCategory", n.defaultCategory.name)
                put("localFields", JSONArray(n.localFields.map { it.key }))
                put("multiKeyword", n.multiKeyword)
                put("ignoreCase", n.ignoreCase)
                put("prioritizeTitleMatch", n.prioritizeTitleMatch)
                put("autoFocusKeyboard", n.autoFocusKeyboard)
                put("restoreSearchOnBack", n.restoreSearchOnBack)
                put("rememberQuery", n.rememberQuery)
                put("rememberFilters", n.rememberFilters)
                put("historyEnabled", n.historyEnabled)
                put("historyLimit", n.historyLimit)
                put("debounceMs", n.debounceMs)
                put("closeOnPlay", n.closeOnPlay)
                put("showResultMore", n.showResultMore)
                put("material", n.material.key)
                put("fullScreenBlurPercent", n.fullScreenBlurPercent)
                put("fullScreenOpacityPercent", n.fullScreenOpacityPercent)
                put("fullScreenDarkenPercent", n.fullScreenDarkenPercent)
                put("searchLyrics", n.searchLyrics)
            }.toString()
        }
        fun normalizeCloudSearchSource(raw: String?, previousDisplaySource: String? = null): String = when {
            raw == "qq" -> "qq"
            raw == PROVIDER_BODIAN -> PROVIDER_BODIAN
            // 私有音源没有曲库，不能作为搜索来源；历史值迁移到波点。
            raw == PROVIDER_LX -> PROVIDER_BODIAN
            raw == "netease" -> "netease"
            raw != null && raw.startsWith("plugin:") && raw.length > 7 -> raw
            // 新装默认波点音乐。
            raw == null -> PROVIDER_BODIAN
            else -> PROVIDER_BODIAN
        }

        /** 将持久化或外部传入的界面风格值规范化为已支持的选项。 */
        @JvmStatic
        fun normalizeUiStyle(raw: String?): String = when (raw) {
            "material" -> "material"
            "one" -> "one"
            else -> "hyper"
        }
    }
}

class LibraryHistory(context: Context) {
    private val prefs = context.getSharedPreferences("aura.library", Context.MODE_PRIVATE)
    var revision by mutableStateOf(0); private set
    fun favorites(): Set<String> = prefs.getStringSet("favorites", emptySet())!!.toSet()
    fun toggle(song: Song) {
        val old = favorites()
        prefs.edit().putStringSet("favorites", if (song.key in old) old - song.key else old + song.key).apply()
        revision++
    }
    fun addFavorites(songs: List<Song>) {
        if (songs.isEmpty()) return
        val keys = favorites() + songs.map { it.key }
        prefs.edit().putStringSet("favorites", keys).apply()
        revision++
    }
    fun favoriteAlbums(): Set<String> = prefs.getStringSet("favorite_albums", emptySet())!!.toSet()
    fun setFavoriteAlbum(key: String, favorite: Boolean) {
        val old = favoriteAlbums()
        val updated = if (favorite) old + key else old - key
        prefs.edit().putStringSet("favorite_albums", updated).apply()
        revision++
    }
    fun record(song: Song) {
        prefs.edit().putLong("recent.${song.key}", System.currentTimeMillis())
            .putInt("count.${song.key}", count(song) + 1).apply()
        revision++
    }
    fun recent(song: Song) = prefs.getLong("recent.${song.key}", 0)
    fun count(song: Song) = prefs.getInt("count.${song.key}", 0)
    fun playlists(): List<LocalPlaylist> = runCatching {
        val array = JSONArray(prefs.getString("playlists", "[]"))
        List(array.length()) { i -> array.getJSONObject(i).let { o ->
            val ids = o.getJSONArray("songs")
            LocalPlaylist(o.getString("id"), o.getString("name"), List(ids.length()) { ids.getString(it) })
        } }
    }.getOrDefault(emptyList())
    fun savePlaylists(playlists: List<LocalPlaylist>) {
        val data = JSONArray()
        playlists.forEach { data.put(JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songKeys))) }
        prefs.edit().putString("playlists", data.toString()).apply()
        revision++
    }
    /** 云端歌曲引用表：本地歌单只存 key，云端歌不在本地曲库里，靠这张表还原。 */
    fun cloudRefs(): Map<String, Song> = runCatching {
        val json = JSONObject(prefs.getString("cloud_refs", "{}"))
        buildMap {
            val names = json.names() ?: return@buildMap
            for (i in 0 until names.length()) {
                val key = names.optString(i)
                json.optJSONObject(key)?.let { put(key, decodeSongRef(it)) }
            }
        }
    }.getOrDefault(emptyMap())
    fun rememberCloudSongs(songs: List<Song>) {
        val cloudSongs = songs.filter { it.cloud }
        if (cloudSongs.isEmpty()) return
        val merged = cloudRefs().toMutableMap()
        cloudSongs.forEach { merged[it.key] = it }
        val json = JSONObject()
        merged.forEach { (key, song) -> json.put(key, song.encodeRef()) }
        prefs.edit().putString("cloud_refs", json.toString()).apply()
        revision++
    }
    fun searchHistory(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("search_history", "[]"))
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty() && item !in this) add(item)
            }
        }
    }.getOrDefault(emptyList())
    fun saveSearchHistory(entries: List<String>) {
        val data = JSONArray()
        entries.forEach { data.put(it) }
        prefs.edit().putString("search_history", data.toString()).apply()
        revision++
    }
}
