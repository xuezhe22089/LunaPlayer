// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.MainActivity
import btm.m.auraplayer.R
import btm.m.auraplayer.data.Appearance
import btm.m.auraplayer.data.DesktopWidgetConfig
import btm.m.auraplayer.data.DesktopWidgetSettings
import btm.m.auraplayer.data.WidgetSeedMode
import btm.m.auraplayer.data.WidgetStyle
import btm.m.auraplayer.data.WidgetTapAction
import btm.m.auraplayer.playback.NowPlayingCodec
import btm.m.auraplayer.playback.NowPlayingConfig
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object WidgetUpdateCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateSignals = Channel<Context>(Channel.CONFLATED)

    private val artworkBitmapCache = object : LruCache<String, Bitmap>(6) {}
    private val artworkSeedCache = object : LruCache<String, Int>(24) {}

    private data class PlayerProviderSpec(
        val cls: Class<*>,
        val defaultTier: WidgetLayoutTier,
    )

    private val playerProviderSpecs = listOf(
        PlayerProviderSpec(AuraPlayerWidget2x1Provider::class.java, WidgetLayoutTier.SIZE_2X1),
        PlayerProviderSpec(AuraPlayerWidget2x2Provider::class.java, WidgetLayoutTier.SIZE_2X2),
        PlayerProviderSpec(AuraPlayerWidget4x1Provider::class.java, WidgetLayoutTier.SIZE_4X1),
        PlayerProviderSpec(AuraPlayerWidgetProvider::class.java, WidgetLayoutTier.SIZE_4X2),
        PlayerProviderSpec(AuraPlayerWidget4x3Provider::class.java, WidgetLayoutTier.SIZE_4X3),
        PlayerProviderSpec(AuraPlayerWidget4x4Provider::class.java, WidgetLayoutTier.SIZE_4X4),
    )

    init {
        scope.launch {
            for (ctx in updateSignals) {
                runCatching { performUpdate(ctx.applicationContext) }
            }
        }
    }

    fun activeWidgetCount(context: Context): Int {
        val manager = AppWidgetManager.getInstance(context) ?: return 0
        var total = manager.getAppWidgetIds(ComponentName(context, AuraCoverWidgetProvider::class.java)).size
        for (spec in playerProviderSpecs) {
            total += manager.getAppWidgetIds(ComponentName(context, spec.cls)).size
        }
        return total
    }

    fun hasActiveWidgets(context: Context): Boolean = activeWidgetCount(context) > 0

    fun providerClassForTier(tier: WidgetLayoutTier): Class<*> = when (tier) {
        WidgetLayoutTier.SIZE_2X1 -> AuraPlayerWidget2x1Provider::class.java
        WidgetLayoutTier.SIZE_2X2 -> AuraPlayerWidget2x2Provider::class.java
        WidgetLayoutTier.SIZE_4X1 -> AuraPlayerWidget4x1Provider::class.java
        WidgetLayoutTier.SIZE_4X2 -> AuraPlayerWidgetProvider::class.java
        WidgetLayoutTier.SIZE_4X3 -> AuraPlayerWidget4x3Provider::class.java
        WidgetLayoutTier.SIZE_4X4 -> AuraPlayerWidget4x4Provider::class.java
    }

    fun isPinSupported(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        return runCatching { manager.isRequestPinAppWidgetSupported }.getOrDefault(false)
    }

    fun requestPinWidget(context: Context, providerClass: Class<*>): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        if (!runCatching { manager.isRequestPinAppWidgetSupported }.getOrDefault(false)) return false
        val component = ComponentName(context, providerClass)
        return runCatching { manager.requestPinAppWidget(component, null, null) }.getOrDefault(false)
    }

    fun requestUpdate(context: Context) {
        updateSignals.trySend(context.applicationContext)
    }

    private suspend fun performUpdate(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val activePlayerGroups = playerProviderSpecs.mapNotNull { spec ->
            val ids = manager.getAppWidgetIds(ComponentName(context, spec.cls))
            if (ids.isEmpty()) null else spec to ids
        }
        val coverIds = manager.getAppWidgetIds(ComponentName(context, AuraCoverWidgetProvider::class.java))
        if (activePlayerGroups.isEmpty() && coverIds.isEmpty()) return

        val snapshot = WidgetPlaybackState.readSnapshot(context)
        val nowPlayingConfig = readNowPlayingConfig(context)
        val widgetConfig = readWidgetConfig(context)
        val appearance = readAppearance(context)
        val isSystemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val appDark = when (appearance.theme) {
            "dark" -> true
            "light" -> false
            else -> isSystemDark
        }
        val advancedMaterial = !appearance.disableAdvancedMaterial
        val lang = appearance.language
        val useOklab = appearance.isOklabColor
        val paletteIndex = appearance.palette

        val currentUri = snapshot.current?.artworkUri.orEmpty()
        val currentArtwork = loadArtworkBitmap(context, currentUri, targetSizePx = 400)
        val seed = resolveSeedForConfig(widgetConfig, appearance, currentUri, currentArtwork, useOklab)
        val palette = WidgetThemeEngine.resolveStylePalette(
            widgetConfig = widgetConfig,
            nowPlaying = nowPlayingConfig,
            appDark = appDark,
            seedArgb = seed,
            isPlaying = snapshot.isPlaying,
            useOklab = useOklab,
            paletteIndex = paletteIndex,
        )

        val needsUpcomingArt = widgetConfig.showUpcoming && activePlayerGroups.any { (spec, ids) ->
            ids.any { id ->
                val opts = manager.getAppWidgetOptions(id)
                val sizes = getWidgetSizes(opts)
                if (!sizes.isNullOrEmpty()) {
                    sizes.any {
                        val t = selectPlayerWidgetLayoutTier(it.width, it.height)
                        t == WidgetLayoutTier.SIZE_4X3 || t == WidgetLayoutTier.SIZE_4X4
                    }
                } else {
                    val t = resolveTierFromOptions(opts, spec.defaultTier)
                    t == WidgetLayoutTier.SIZE_4X3 || t == WidgetLayoutTier.SIZE_4X4
                }
            }
        }

        val upcomingArtworks = if (needsUpcomingArt) {
            snapshot.upcoming.map { track ->
                loadArtworkBitmap(context, track.artworkUri, targetSizePx = 128)
            }
        } else {
            emptyList()
        }

        val brandDrawable = ContextCompat.getDrawable(context, R.drawable.ic_aura)

        if (activePlayerGroups.isNotEmpty()) {
            val tierViewsCache = HashMap<WidgetLayoutTier, RemoteViews>()
            fun viewsForTier(tier: WidgetLayoutTier): RemoteViews = tierViewsCache.getOrPut(tier) {
                buildPlayerRemoteViews(
                    context = context,
                    tier = tier,
                    snapshot = snapshot,
                    currentArtwork = currentArtwork,
                    upcomingArtworks = upcomingArtworks,
                    widgetConfig = widgetConfig,
                    palette = palette,
                    advancedMaterial = advancedMaterial,
                    brandDrawable = brandDrawable,
                    lang = lang,
                )
            }

            for ((spec, ids) in activePlayerGroups) {
                for (appWidgetId in ids) {
                    val options = manager.getAppWidgetOptions(appWidgetId)
                    val sizes = getWidgetSizes(options)
                    if (!sizes.isNullOrEmpty()) {
                        if (sizes.size == 1) {
                            val tier = selectPlayerWidgetLayoutTier(sizes[0].width, sizes[0].height)
                            manager.updateAppWidget(appWidgetId, viewsForTier(tier))
                        } else {
                            val sizeMap = LinkedHashMap<SizeF, RemoteViews>(sizes.size)
                            for (size in sizes) {
                                val tier = selectPlayerWidgetLayoutTier(size.width, size.height)
                                sizeMap[size] = viewsForTier(tier)
                            }
                            manager.updateAppWidget(appWidgetId, RemoteViews(sizeMap))
                        }
                    } else {
                        val tier = resolveTierFromOptions(options, spec.defaultTier)
                        manager.updateAppWidget(appWidgetId, viewsForTier(tier))
                    }
                }
            }
        }

        if (coverIds.isNotEmpty()) {
            val coverViews = buildCoverWidgetRemoteViews(
                context = context,
                snapshot = snapshot,
                currentArtwork = currentArtwork,
                widgetConfig = widgetConfig,
                palette = palette,
                advancedMaterial = advancedMaterial,
                brandDrawable = brandDrawable,
                lang = lang,
            )
            for (appWidgetId in coverIds) {
                manager.updateAppWidget(appWidgetId, coverViews)
            }
        }
    }

    private fun resolveTierFromOptions(options: Bundle, fallbackTier: WidgetLayoutTier): WidgetLayoutTier {
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        if (minW <= 0 || (minH <= 0 && maxH <= 0)) return fallbackTier
        val heightDp = (if (maxH > 0) maxH else minH).toFloat()
        return selectPlayerWidgetLayoutTier(minW.toFloat(), heightDp)
    }

    private fun buildPlayerRemoteViews(
        context: Context,
        tier: WidgetLayoutTier,
        snapshot: WidgetPlaybackSnapshot,
        currentArtwork: Bitmap?,
        upcomingArtworks: List<Bitmap?>,
        widgetConfig: DesktopWidgetConfig,
        palette: WidgetStylePalette,
        advancedMaterial: Boolean,
        brandDrawable: Drawable?,
        lang: String,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layoutResForTier(tier))
        val (bgW, bgH, bgDensity) = when (tier) {
            WidgetLayoutTier.SIZE_2X1 -> Triple(352, 164, 2f)
            WidgetLayoutTier.SIZE_2X2 -> Triple(352, 352, 2f)
            WidgetLayoutTier.SIZE_4X1 -> Triple(712, 164, 2f)
            WidgetLayoutTier.SIZE_4X2 -> Triple(712, 352, 2f)
            WidgetLayoutTier.SIZE_4X3 -> Triple(712, 544, 2f)
            WidgetLayoutTier.SIZE_4X4 -> Triple(712, 680, 2f)
        }
        val bgBitmap = WidgetThemeEngine.renderStyledBackgroundBitmap(
            widthPx = bgW,
            heightPx = bgH,
            artwork = currentArtwork,
            widgetConfig = widgetConfig,
            palette = palette,
            advancedMaterial = advancedMaterial,
            density = bgDensity,
        )
        views.setImageViewBitmap(R.id.widget_bg_image, bgBitmap)

        val (coverSizePx, coverDp) = when (tier) {
            WidgetLayoutTier.SIZE_2X1 -> 132 to 44f
            WidgetLayoutTier.SIZE_2X2 -> 168 to 60f
            WidgetLayoutTier.SIZE_4X1 -> 138 to 46f
            WidgetLayoutTier.SIZE_4X2 -> 160 to 56f
            WidgetLayoutTier.SIZE_4X3 -> 184 to 64f
            WidgetLayoutTier.SIZE_4X4 -> 196 to 70f
        }
        val coverBitmap = WidgetThemeEngine.renderRoundedCoverBitmap(
            artwork = currentArtwork,
            widthPx = coverSizePx,
            heightPx = coverSizePx,
            cornerRadiusPx = palette.coverCornerDp * (coverSizePx / coverDp),
            placeholderBg = palette.placeholderBgColor,
            placeholderIconColor = palette.placeholderIconColor,
            brandDrawable = brandDrawable,
        )
        views.setImageViewBitmap(R.id.widget_cover, coverBitmap)

        val title = snapshot.current?.title?.takeIf { it.isNotBlank() }
            ?: widgetText(lang, "暂无播放歌曲", "Nothing Playing", "再生中の曲はありません")
        val artist = snapshot.current?.artist?.takeIf { it.isNotBlank() }
            ?: widgetText(lang, "轻触打开 Aura Player", "Tap to open Aura Player", "タップして Aura Player を開く")

        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setTextColor(R.id.widget_title, palette.titleColor)
        views.setTextColor(R.id.widget_artist, palette.artistColor)

        val openPlayerIntent = openPlayerPendingIntent(context)
        val openAppIntent = openAppPendingIntent(context)
        val playPauseIntent = if (snapshot.current != null) {
            actionPendingIntent(context, WidgetActionReceiver.ACTION_PLAY_PAUSE, 102)
        } else {
            openPlayerIntent
        }
        val coverIntent = when (widgetConfig.coverTapAction) {
            WidgetTapAction.OPEN_PLAYER -> openPlayerIntent
            WidgetTapAction.PLAY_PAUSE -> playPauseIntent
            WidgetTapAction.OPEN_APP -> openAppIntent
        }
        views.setOnClickPendingIntent(R.id.widget_content, openPlayerIntent)
        views.setOnClickPendingIntent(R.id.widget_meta_click, openPlayerIntent)
        views.setOnClickPendingIntent(R.id.widget_cover, coverIntent)

        val badgeText = localizedQualityBadge(snapshot.qualityLabel, lang)
        val hasBadge = widgetConfig.showQualityBadge && snapshot.current != null && badgeText.isNotBlank()

        when (tier) {
            WidgetLayoutTier.SIZE_2X1 -> {
                bindSinglePlayButton(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
                if (hasBadge && palette.effectiveStyle == WidgetStyle.MATERIAL) {
                    views.setViewVisibility(R.id.widget_artist, View.GONE)
                    bindQualityBadge(views, badgeText, palette)
                } else {
                    views.setViewVisibility(R.id.widget_artist, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_quality_badge_wrap, View.GONE)
                }
            }

            WidgetLayoutTier.SIZE_2X2 -> {
                bindFavoriteButton(context, views, snapshot.current != null, snapshot.isFavorite, widgetConfig.showFavoriteButton, palette, openPlayerIntent, lang)
                if (hasBadge) {
                    bindQualityBadge(views, badgeText, palette)
                } else {
                    views.setViewVisibility(R.id.widget_quality_badge_wrap, View.GONE)
                }
                bindTransportControls(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
            }

            WidgetLayoutTier.SIZE_4X1 -> {
                bindTransportControls(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
            }

            WidgetLayoutTier.SIZE_4X2 -> {
                bindFavoriteButton(context, views, snapshot.current != null, snapshot.isFavorite, widgetConfig.showFavoriteButton, palette, openPlayerIntent, lang)
                bindProgressSection(views, snapshot, widgetConfig, palette, showTimeRow = true, showCenterBadge = hasBadge, badgeText = badgeText)
                bindTransportControls(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
                bindAuxiliaryControls(context, views, snapshot, widgetConfig.showAuxiliaryButtons, palette, openPlayerIntent, lang)
            }

            WidgetLayoutTier.SIZE_4X3 -> {
                bindFavoriteButton(context, views, snapshot.current != null, snapshot.isFavorite, widgetConfig.showFavoriteButton, palette, openPlayerIntent, lang)
                bindStatusRow(views, snapshot, widgetConfig, palette, hasBadge, badgeText, lang)
                val showTimeBelowProgress = palette.effectiveStyle == WidgetStyle.BLUR
                bindProgressSection(views, snapshot, widgetConfig, palette, showTimeRow = showTimeBelowProgress, showCenterBadge = false, badgeText = "")
                bindTransportControls(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
                bindAuxiliaryControls(context, views, snapshot, widgetConfig.showAuxiliaryButtons, palette, openPlayerIntent, lang)
                bindUpcomingSection(
                    context = context,
                    views = views,
                    tier = tier,
                    snapshot = snapshot,
                    upcomingArtworks = upcomingArtworks,
                    widgetConfig = widgetConfig,
                    palette = palette,
                    brandDrawable = brandDrawable,
                    lang = lang,
                )
            }

            WidgetLayoutTier.SIZE_4X4 -> {
                bindFavoriteButton(context, views, snapshot.current != null, snapshot.isFavorite, widgetConfig.showFavoriteButton, palette, openPlayerIntent, lang)
                bindStatusRow(views, snapshot, widgetConfig, palette, hasBadge, badgeText, lang)
                bindProgressSection(views, snapshot, widgetConfig, palette, showTimeRow = true, showCenterBadge = false, badgeText = "")
                bindTransportControls(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
                bindAuxiliaryControls(context, views, snapshot, widgetConfig.showAuxiliaryButtons, palette, openPlayerIntent, lang)
                bindUpcomingSection(
                    context = context,
                    views = views,
                    tier = tier,
                    snapshot = snapshot,
                    upcomingArtworks = upcomingArtworks,
                    widgetConfig = widgetConfig,
                    palette = palette,
                    brandDrawable = brandDrawable,
                    lang = lang,
                )
            }
        }
        return views
    }

    private fun buildCoverWidgetRemoteViews(
        context: Context,
        snapshot: WidgetPlaybackSnapshot,
        currentArtwork: Bitmap?,
        widgetConfig: DesktopWidgetConfig,
        palette: WidgetStylePalette,
        advancedMaterial: Boolean,
        brandDrawable: Drawable?,
        lang: String,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_cover_4x4)
        val bgBitmap = WidgetThemeEngine.renderStyledBackgroundBitmap(
            widthPx = 640,
            heightPx = 640,
            artwork = currentArtwork,
            widgetConfig = widgetConfig,
            palette = palette,
            advancedMaterial = advancedMaterial,
            density = 2f,
        )
        views.setImageViewBitmap(R.id.widget_bg_image, bgBitmap)

        val coverBitmap = WidgetThemeEngine.renderRoundedCoverBitmap(
            artwork = currentArtwork,
            widthPx = 420,
            heightPx = 300,
            cornerRadiusPx = palette.coverCornerDp * (420f / 312f),
            placeholderBg = palette.placeholderBgColor,
            placeholderIconColor = palette.placeholderIconColor,
            brandDrawable = brandDrawable,
        )
        views.setImageViewBitmap(R.id.widget_cover, coverBitmap)

        val title = snapshot.current?.title?.takeIf { it.isNotBlank() }
            ?: widgetText(lang, "暂无播放歌曲", "Nothing Playing", "再生中の曲はありません")
        val artist = snapshot.current?.artist?.takeIf { it.isNotBlank() }
            ?: widgetText(lang, "轻触打开 Aura Player", "Tap to open Aura Player", "タップして Aura Player を開く")

        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setTextColor(R.id.widget_title, palette.titleColor)
        views.setTextColor(R.id.widget_artist, palette.artistColor)

        val openPlayerIntent = openPlayerPendingIntent(context)
        val openAppIntent = openAppPendingIntent(context)
        val playPauseIntent = if (snapshot.current != null) {
            actionPendingIntent(context, WidgetActionReceiver.ACTION_PLAY_PAUSE, 102)
        } else {
            openPlayerIntent
        }
        val coverIntent = when (widgetConfig.coverTapAction) {
            WidgetTapAction.OPEN_PLAYER -> openPlayerIntent
            WidgetTapAction.PLAY_PAUSE -> playPauseIntent
            WidgetTapAction.OPEN_APP -> openAppIntent
        }
        views.setOnClickPendingIntent(R.id.widget_content, openPlayerIntent)
        views.setOnClickPendingIntent(R.id.widget_meta_click, openPlayerIntent)
        views.setOnClickPendingIntent(R.id.widget_cover, coverIntent)

        bindFavoriteButton(context, views, snapshot.current != null, snapshot.isFavorite, widgetConfig.showFavoriteButton, palette, openPlayerIntent, lang)
        bindTransportControls(context, views, snapshot.current != null, snapshot.isPlaying, palette, openPlayerIntent, lang)
        return views
    }

    private fun bindSinglePlayButton(
        context: Context,
        views: RemoteViews,
        hasCurrent: Boolean,
        isPlaying: Boolean,
        palette: WidgetStylePalette,
        openPlayerIntent: PendingIntent,
        lang: String,
    ) {
        if (palette.usesButtonContainers && ((palette.playBgColor ushr 24) and 0xFF) > 0) {
            views.setViewVisibility(R.id.widget_btn_play_bg, View.VISIBLE)
            val corner = if (palette.playUsesSquircle) 26f else 48f
            views.setImageViewBitmap(
                R.id.widget_btn_play_bg,
                WidgetThemeEngine.renderShapeBitmap(84, 84, corner, palette.playBgColor),
            )
        } else {
            views.setViewVisibility(R.id.widget_btn_play_bg, View.GONE)
        }
        val playIconRes = if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play
        views.setImageViewBitmap(
            R.id.widget_btn_play_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, playIconRes),
                sizePx = 56,
                tintColor = palette.playIconColor,
            ),
        )
        views.setContentDescription(
            R.id.widget_btn_play,
            if (isPlaying) widgetText(lang, "暂停", "Pause", "一時停止") else widgetText(lang, "播放", "Play", "再生"),
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_play,
            if (hasCurrent) actionPendingIntent(context, WidgetActionReceiver.ACTION_PLAY_PAUSE, 102) else openPlayerIntent,
        )
    }

    private fun bindTransportControls(
        context: Context,
        views: RemoteViews,
        hasCurrent: Boolean,
        isPlaying: Boolean,
        palette: WidgetStylePalette,
        openPlayerIntent: PendingIntent,
        lang: String,
    ) {
        if (palette.usesButtonContainers) {
            val secBitmap = WidgetThemeEngine.renderShapeBitmap(
                widthPx = 96,
                heightPx = 88,
                cornerRadiusPx = if (palette.secondaryIsCircle) 48f else 28f,
                fillColor = palette.secondaryBgColor,
            )
            val playBitmap = WidgetThemeEngine.renderShapeBitmap(
                widthPx = 112,
                heightPx = 92,
                cornerRadiusPx = if (palette.playUsesSquircle) 32f else 48f,
                fillColor = palette.playBgColor,
            )

            views.setViewVisibility(R.id.widget_btn_prev_bg, View.VISIBLE)
            views.setViewVisibility(R.id.widget_btn_next_bg, View.VISIBLE)
            views.setViewVisibility(R.id.widget_btn_play_bg, View.VISIBLE)

            views.setImageViewBitmap(R.id.widget_btn_prev_bg, secBitmap)
            views.setImageViewBitmap(R.id.widget_btn_next_bg, secBitmap)
            views.setImageViewBitmap(R.id.widget_btn_play_bg, playBitmap)
        } else {
            views.setViewVisibility(R.id.widget_btn_prev_bg, View.GONE)
            views.setViewVisibility(R.id.widget_btn_play_bg, View.GONE)
            views.setViewVisibility(R.id.widget_btn_next_bg, View.GONE)
        }

        val playIconRes = if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play
        views.setImageViewBitmap(
            R.id.widget_btn_prev_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, R.drawable.ic_player_previous),
                sizePx = 64,
                tintColor = palette.secondaryIconColor,
            ),
        )
        views.setImageViewBitmap(
            R.id.widget_btn_next_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, R.drawable.ic_player_next),
                sizePx = 64,
                tintColor = palette.secondaryIconColor,
            ),
        )
        views.setImageViewBitmap(
            R.id.widget_btn_play_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, playIconRes),
                sizePx = 72,
                tintColor = palette.playIconColor,
            ),
        )

        views.setContentDescription(R.id.widget_btn_prev, widgetText(lang, "上一首", "Previous track", "前の曲"))
        views.setContentDescription(R.id.widget_btn_next, widgetText(lang, "下一首", "Next track", "次の曲"))
        views.setContentDescription(
            R.id.widget_btn_play,
            if (isPlaying) widgetText(lang, "暂停", "Pause", "一時停止") else widgetText(lang, "播放", "Play", "再生"),
        )

        if (hasCurrent) {
            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                actionPendingIntent(context, WidgetActionReceiver.ACTION_PREV, 101),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_play,
                actionPendingIntent(context, WidgetActionReceiver.ACTION_PLAY_PAUSE, 102),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                actionPendingIntent(context, WidgetActionReceiver.ACTION_NEXT, 103),
            )
        } else {
            views.setOnClickPendingIntent(R.id.widget_btn_prev, openPlayerIntent)
            views.setOnClickPendingIntent(R.id.widget_btn_play, openPlayerIntent)
            views.setOnClickPendingIntent(R.id.widget_btn_next, openPlayerIntent)
        }
    }

    private fun bindFavoriteButton(
        context: Context,
        views: RemoteViews,
        hasCurrent: Boolean,
        isFavorite: Boolean,
        showFavorite: Boolean,
        palette: WidgetStylePalette,
        openPlayerIntent: PendingIntent,
        lang: String,
    ) {
        if (!showFavorite) {
            views.setViewVisibility(R.id.widget_btn_fav, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_btn_fav, View.VISIBLE)
        val bgColor = if (isFavorite) palette.favActiveBgColor else palette.favBgColor
        val iconColor = if (isFavorite) palette.favActiveIconColor else palette.favIconColor
        if (palette.usesButtonContainers && ((bgColor ushr 24) and 0xFF) > 0) {
            views.setViewVisibility(R.id.widget_btn_fav_bg, View.VISIBLE)
            views.setImageViewBitmap(
                R.id.widget_btn_fav_bg,
                WidgetThemeEngine.renderShapeBitmap(84, 84, 26f, bgColor),
            )
        } else {
            views.setViewVisibility(R.id.widget_btn_fav_bg, View.GONE)
        }
        val favIconRes = if (isFavorite) R.drawable.ic_player_favorite_on else R.drawable.ic_player_favorite
        views.setImageViewBitmap(
            R.id.widget_btn_fav_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, favIconRes),
                sizePx = 56,
                tintColor = iconColor,
            ),
        )
        views.setContentDescription(R.id.widget_btn_fav, widgetText(lang, "收藏", "Favorite", "お気に入り"))
        views.setOnClickPendingIntent(
            R.id.widget_btn_fav,
            if (hasCurrent) actionPendingIntent(context, WidgetActionReceiver.ACTION_TOGGLE_FAVORITE, 104) else openPlayerIntent,
        )
    }

    private fun bindAuxiliaryControls(
        context: Context,
        views: RemoteViews,
        snapshot: WidgetPlaybackSnapshot,
        showAux: Boolean,
        palette: WidgetStylePalette,
        openPlayerIntent: PendingIntent,
        lang: String,
    ) {
        if (!showAux) {
            views.setViewVisibility(R.id.widget_btn_mode, View.GONE)
            views.setViewVisibility(R.id.widget_btn_queue, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_btn_mode, View.VISIBLE)
        views.setViewVisibility(R.id.widget_btn_queue, View.VISIBLE)

        if (palette.usesButtonContainers && ((palette.auxBgColor ushr 24) and 0xFF) > 0) {
            val auxBgBitmap = WidgetThemeEngine.renderShapeBitmap(84, 84, 42f, palette.auxBgColor)
            views.setViewVisibility(R.id.widget_btn_mode_bg, View.VISIBLE)
            views.setViewVisibility(R.id.widget_btn_queue_bg, View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_btn_mode_bg, auxBgBitmap)
            views.setImageViewBitmap(R.id.widget_btn_queue_bg, auxBgBitmap)
        } else {
            views.setViewVisibility(R.id.widget_btn_mode_bg, View.GONE)
            views.setViewVisibility(R.id.widget_btn_queue_bg, View.GONE)
        }

        val modeIcon = when {
            snapshot.shuffleEnabled -> R.drawable.ic_player_shuffle
            snapshot.repeatMode == Player.REPEAT_MODE_ONE -> R.drawable.ic_player_repeat_one
            else -> R.drawable.ic_player_repeat
        }
        val modeHighlighted = snapshot.shuffleEnabled || snapshot.repeatMode == Player.REPEAT_MODE_ONE
        val modeTint = if (modeHighlighted) palette.auxActiveIconColor else palette.auxIconColor

        views.setImageViewBitmap(
            R.id.widget_btn_mode_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, modeIcon),
                sizePx = 56,
                tintColor = modeTint,
            ),
        )
        views.setImageViewBitmap(
            R.id.widget_btn_queue_icon,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, R.drawable.ic_player_queue),
                sizePx = 56,
                tintColor = palette.auxIconColor,
            ),
        )

        views.setContentDescription(R.id.widget_btn_mode, widgetText(lang, "切换播放模式", "Playback mode", "再生モード"))
        views.setContentDescription(R.id.widget_btn_queue, widgetText(lang, "播放列表", "Queue", "キュー"))

        views.setOnClickPendingIntent(
            R.id.widget_btn_mode,
            if (snapshot.current != null) actionPendingIntent(context, WidgetActionReceiver.ACTION_CYCLE_PLAYBACK_MODE, 105) else openPlayerIntent,
        )
        views.setOnClickPendingIntent(R.id.widget_btn_queue, openPlayerIntent)
    }

    private fun bindQualityBadge(views: RemoteViews, text: String, palette: WidgetStylePalette) {
        views.setViewVisibility(R.id.widget_quality_badge_wrap, View.VISIBLE)
        views.setImageViewBitmap(
            R.id.widget_quality_badge_bg,
            WidgetThemeEngine.renderShapeBitmap(120, 44, 22f, palette.badgeBgColor),
        )
        views.setTextViewText(R.id.widget_quality_badge, text)
        views.setTextColor(R.id.widget_quality_badge, palette.badgeTextColor)
    }

    private fun bindStatusRow(
        views: RemoteViews,
        snapshot: WidgetPlaybackSnapshot,
        widgetConfig: DesktopWidgetConfig,
        palette: WidgetStylePalette,
        hasBadge: Boolean,
        badgeText: String,
        lang: String,
    ) {
        val hasCurrent = snapshot.current != null
        val statusText = when {
            !hasCurrent -> ""
            palette.effectiveStyle == WidgetStyle.BLUR -> {
                val playingLabel = if (snapshot.isPlaying) {
                    widgetText(lang, "正在播放", "Playing", "再生中")
                } else {
                    widgetText(lang, "已暂停", "Paused", "一時停止")
                }
                if (hasBadge) "$playingLabel · $badgeText" else playingLabel
            }
            widgetConfig.showProgress && snapshot.durationMs > 0L -> {
                "${formatWidgetDuration(snapshot.positionMs)} / ${formatWidgetDuration(snapshot.durationMs)}"
            }
            else -> ""
        }
        val showPill = hasBadge && palette.effectiveStyle != WidgetStyle.BLUR
        if (!showPill && statusText.isBlank()) {
            views.setViewVisibility(R.id.widget_status_row, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_status_row, View.VISIBLE)
        if (showPill) {
            bindQualityBadge(views, badgeText, palette)
        } else {
            views.setViewVisibility(R.id.widget_quality_badge_wrap, View.GONE)
        }
        if (statusText.isNotBlank()) {
            views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
            views.setTextViewText(R.id.widget_status_text, statusText)
            views.setTextColor(
                R.id.widget_status_text,
                if (palette.effectiveStyle == WidgetStyle.BLUR) palette.accentColor else palette.mutedColor,
            )
        } else {
            views.setViewVisibility(R.id.widget_status_text, View.GONE)
        }
    }

    private fun bindProgressSection(
        views: RemoteViews,
        snapshot: WidgetPlaybackSnapshot,
        widgetConfig: DesktopWidgetConfig,
        palette: WidgetStylePalette,
        showTimeRow: Boolean,
        showCenterBadge: Boolean,
        badgeText: String,
    ) {
        if (!widgetConfig.showProgress) {
            views.setViewVisibility(R.id.widget_progress_section, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_progress_section, View.VISIBLE)
        val barBitmap = WidgetThemeEngine.renderProgressBarBitmap(
            widthPx = 620,
            heightPx = if (palette.effectiveGlowProgress != btm.m.auraplayer.playback.GlowProgressStyle.OFF) 48 else 36,
            progressFraction = snapshot.progressFraction,
            progressStyle = palette.effectiveProgressStyle,
            palette = palette,
            glowStyle = palette.effectiveGlowProgress,
        )
        views.setImageViewBitmap(R.id.widget_progress_bar, barBitmap)
        if (showTimeRow) {
            views.setTextViewText(R.id.widget_time_current, formatWidgetDuration(snapshot.positionMs))
            views.setTextViewText(R.id.widget_time_total, formatWidgetDuration(snapshot.durationMs))
            views.setTextColor(R.id.widget_time_current, palette.mutedColor)
            views.setTextColor(R.id.widget_time_total, palette.mutedColor)
            if (showCenterBadge) {
                bindQualityBadge(views, badgeText, palette)
            } else {
                views.setViewVisibility(R.id.widget_quality_badge_wrap, View.GONE)
            }
        } else {
            views.setViewVisibility(R.id.widget_time_row, View.GONE)
        }
    }

    private fun bindUpcomingSection(
        context: Context,
        views: RemoteViews,
        tier: WidgetLayoutTier,
        snapshot: WidgetPlaybackSnapshot,
        upcomingArtworks: List<Bitmap?>,
        widgetConfig: DesktopWidgetConfig,
        palette: WidgetStylePalette,
        brandDrawable: Drawable?,
        lang: String,
    ) {
        if (!widgetConfig.showUpcoming) {
            views.setViewVisibility(R.id.widget_next_row_1, View.GONE)
            if (tier == WidgetLayoutTier.SIZE_4X4) {
                views.setViewVisibility(R.id.widget_up_next_label, View.GONE)
                views.setViewVisibility(R.id.widget_next_row_2, View.GONE)
            }
            views.setViewVisibility(R.id.widget_empty_queue, View.GONE)
            return
        }

        val labelText = widgetText(lang, "下一首播放", "Up Next", "次に再生")
        views.setTextViewText(R.id.widget_up_next_label, labelText)
        views.setTextColor(R.id.widget_up_next_label, palette.queueLabelColor)
        if (tier == WidgetLayoutTier.SIZE_4X4) {
            views.setViewVisibility(R.id.widget_up_next_label, View.VISIBLE)
        }

        val maxSlots = if (tier == WidgetLayoutTier.SIZE_4X4) 2 else 1
        val upcoming = snapshot.upcoming.take(maxSlots)

        if (upcoming.isEmpty()) {
            views.setViewVisibility(R.id.widget_next_row_1, View.GONE)
            if (tier == WidgetLayoutTier.SIZE_4X4) {
                views.setViewVisibility(R.id.widget_next_row_2, View.GONE)
            }
            views.setViewVisibility(R.id.widget_empty_queue, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_empty_queue,
                widgetText(lang, "队列中暂无下一首", "No upcoming tracks", "次の曲はありません"),
            )
            views.setTextColor(R.id.widget_empty_queue, palette.mutedColor)
            return
        }

        views.setViewVisibility(R.id.widget_empty_queue, View.GONE)
        val cardBg = WidgetThemeEngine.renderNextUpCardBitmap(
            widthPx = 620,
            heightPx = 104,
            cornerRadiusPx = (palette.cornerRadiusDp * 0.65f).coerceIn(10f, 18f) * 2f,
            bgColor = palette.queueCardBgColor,
            borderColor = palette.queueCardBorderColor,
            strokeWidthPx = 2f,
        )

        bindUpcomingSlot(
            context = context,
            views = views,
            rowId = R.id.widget_next_row_1,
            bgId = R.id.widget_next_bg_1,
            clickId = R.id.widget_next_click_1,
            coverId = R.id.widget_next_cover_1,
            titleId = R.id.widget_next_title_1,
            artistId = if (tier == WidgetLayoutTier.SIZE_4X4) R.id.widget_next_artist_1 else null,
            skipBgId = R.id.widget_next_skip_bg_1,
            skipIconId = R.id.widget_next_skip_icon_1,
            cardBg = cardBg,
            track = upcoming[0],
            artwork = upcomingArtworks.getOrNull(0),
            palette = palette,
            brandDrawable = brandDrawable,
            requestCode = 201,
            lang = lang,
        )

        if (tier == WidgetLayoutTier.SIZE_4X4) {
            if (upcoming.size >= 2) {
                bindUpcomingSlot(
                    context = context,
                    views = views,
                    rowId = R.id.widget_next_row_2,
                    bgId = R.id.widget_next_bg_2,
                    clickId = R.id.widget_next_click_2,
                    coverId = R.id.widget_next_cover_2,
                    titleId = R.id.widget_next_title_2,
                    artistId = R.id.widget_next_artist_2,
                    skipBgId = R.id.widget_next_skip_bg_2,
                    skipIconId = R.id.widget_next_skip_icon_2,
                    cardBg = cardBg,
                    track = upcoming[1],
                    artwork = upcomingArtworks.getOrNull(1),
                    palette = palette,
                    brandDrawable = brandDrawable,
                    requestCode = 202,
                    lang = lang,
                )
            } else {
                views.setViewVisibility(R.id.widget_next_row_2, View.GONE)
            }
        }
    }

    private fun bindUpcomingSlot(
        context: Context,
        views: RemoteViews,
        rowId: Int,
        bgId: Int,
        clickId: Int,
        coverId: Int,
        titleId: Int,
        artistId: Int?,
        skipBgId: Int,
        skipIconId: Int,
        cardBg: Bitmap,
        track: WidgetTrackInfo,
        artwork: Bitmap?,
        palette: WidgetStylePalette,
        brandDrawable: Drawable?,
        requestCode: Int,
        lang: String,
    ) {
        views.setViewVisibility(rowId, View.VISIBLE)
        views.setImageViewBitmap(bgId, cardBg)
        val coverBitmap = WidgetThemeEngine.renderRoundedCoverBitmap(
            artwork = artwork,
            widthPx = 96,
            heightPx = 96,
            cornerRadiusPx = (palette.coverCornerDp * 0.65f).coerceIn(6f, 14f) * (96f / 36f),
            placeholderBg = palette.placeholderBgColor,
            placeholderIconColor = palette.placeholderIconColor,
            brandDrawable = brandDrawable,
        )
        views.setImageViewBitmap(coverId, coverBitmap)
        val title = track.title.ifBlank { widgetText(lang, "未知歌曲", "Unknown Track", "不明な曲") }
        val artist = track.artist.ifBlank { widgetText(lang, "未知艺人", "Unknown Artist", "不明なアーティスト") }
        if (artistId != null) {
            views.setTextViewText(titleId, title)
            views.setTextViewText(artistId, artist)
            views.setTextColor(titleId, palette.titleColor)
            views.setTextColor(artistId, palette.artistColor)
        } else {
            views.setTextViewText(titleId, "$title · $artist")
            views.setTextColor(titleId, palette.titleColor)
        }
        if (palette.usesButtonContainers && ((palette.queueSkipBgColor ushr 24) and 0xFF) > 0) {
            views.setViewVisibility(skipBgId, View.VISIBLE)
            val corner = if (palette.secondaryIsCircle) 36f else 22f
            views.setImageViewBitmap(
                skipBgId,
                WidgetThemeEngine.renderShapeBitmap(72, 72, corner, palette.queueSkipBgColor),
            )
        } else {
            views.setViewVisibility(skipBgId, View.GONE)
        }
        views.setImageViewBitmap(
            skipIconId,
            WidgetThemeEngine.renderTintedIconBitmap(
                ContextCompat.getDrawable(context, R.drawable.ic_player_next),
                sizePx = 48,
                tintColor = palette.queueSkipIconColor,
            ),
        )

        views.setContentDescription(clickId, "$title - $artist")
        val intent = Intent(context, WidgetActionReceiver::class.java)
            .setAction(WidgetActionReceiver.ACTION_PLAY_QUEUE_INDEX)
            .putExtra(WidgetActionReceiver.EXTRA_QUEUE_INDEX, track.queueIndex)
        views.setOnClickPendingIntent(
            clickId,
            PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun openPlayerPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_MEDIA_PLAYER)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            106,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, WidgetActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun getWidgetSizes(options: Bundle): List<SizeF>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
        } else {
            @Suppress("DEPRECATION")
            options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        }
    }

    private suspend fun loadArtworkBitmap(context: Context, uri: String, targetSizePx: Int): Bitmap? {
        if (uri.isBlank()) return null
        val cacheKey = "$uri#$targetSizePx"
        synchronized(artworkBitmapCache) {
            artworkBitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val result = SingletonImageLoader.get(context).execute(
                    ImageRequest.Builder(context)
                        .data(uri)
                        .size(targetSizePx)
                        .allowHardware(false)
                        .build(),
                ) as? SuccessResult
                result?.image?.toBitmap()
            }.getOrNull()
        } ?: return null
        synchronized(artworkBitmapCache) {
            artworkBitmapCache.put(cacheKey, loaded)
        }
        return loaded
    }

    private fun resolveSeedForConfig(
        widgetConfig: DesktopWidgetConfig,
        appearance: Appearance,
        uri: String,
        bitmap: Bitmap?,
        useOklab: Boolean,
    ): Int = when (widgetConfig.seedMode) {
        WidgetSeedMode.CUSTOM -> widgetConfig.customSeedColor
        WidgetSeedMode.FOLLOW_APP -> appearance.customColor
        WidgetSeedMode.FOLLOW_COVER -> resolveArtworkSeed(uri, bitmap, useOklab)
    }

    private fun resolveArtworkSeed(uri: String, bitmap: Bitmap?, useOklab: Boolean): Int {
        if (uri.isBlank() || bitmap == null) return DEFAULT_WIDGET_SEED
        val cacheKey = if (useOklab) "oklab:$uri" else uri
        synchronized(artworkSeedCache) {
            artworkSeedCache.get(cacheKey)?.let { return it }
        }
        val computed = if (useOklab) {
            WidgetThemeEngine.extractOklabSeed(bitmap)
        } else {
            WidgetThemeEngine.extractMonetSeed(bitmap)
        }
        synchronized(artworkSeedCache) {
            artworkSeedCache.put(cacheKey, computed)
        }
        return computed
    }

    private fun readWidgetConfig(context: Context): DesktopWidgetConfig {
        val app = context.applicationContext as? AuraApplication
        if (app != null) {
            return runCatching { app.desktopWidget.state.value }.getOrElse {
                DesktopWidgetSettings.readFromPrefs(context)
            }
        }
        return DesktopWidgetSettings.readFromPrefs(context)
    }

    private fun readNowPlayingConfig(context: Context): NowPlayingConfig {
        val app = context.applicationContext as? AuraApplication
        if (app != null) {
            return runCatching { app.nowPlaying.state.value }.getOrElse {
                readNowPlayingFromPrefs(context)
            }
        }
        return readNowPlayingFromPrefs(context)
    }

    private fun readNowPlayingFromPrefs(context: Context): NowPlayingConfig {
        val raw = context.getSharedPreferences("aura.now-playing.v1", Context.MODE_PRIVATE)
            .getString("config", "{}") ?: "{}"
        return NowPlayingCodec.decode(raw)
    }

    private fun readAppearance(context: Context): Appearance {
        val app = context.applicationContext as? AuraApplication
        if (app != null) {
            return runCatching { app.settings.value }.getOrElse {
                readAppearanceFromPrefs(context)
            }
        }
        return readAppearanceFromPrefs(context)
    }

    private fun readAppearanceFromPrefs(context: Context): Appearance {
        val prefs = context.getSharedPreferences("aura.settings", Context.MODE_PRIVATE)
        return Appearance(
            theme = prefs.getString("theme", "system") ?: "system",
            colorExtractionMode = btm.m.auraplayer.data.ColorExtractionMode.fromPref(
                raw = prefs.getString("colorExtractionMode", null),
                legacyMonet = prefs.getBoolean("monet", false),
            ),
            palette = prefs.getInt("palette", 0),
            language = prefs.getString("language", "zh") ?: "zh",
            disableAdvancedMaterial = prefs.getBoolean("disableAdvancedMaterial", false),
            customColor = prefs.getInt("customColor", DEFAULT_WIDGET_SEED),
        )
    }

    private fun localizedQualityBadge(raw: String, lang: String): String = when (raw) {
        "SQ" -> widgetText(lang, "无损", "Lossless", "ロスレス")
        "Hi-Res" -> "Hi-Res"
        "DSD" -> "DSD"
        "HQ" -> widgetText(lang, "高品", "HQ", "高音質")
        else -> raw
    }

    private fun widgetText(lang: String, zh: String, en: String, ja: String): String = when (lang) {
        "en" -> en
        "ja" -> ja
        else -> zh
    }
}
