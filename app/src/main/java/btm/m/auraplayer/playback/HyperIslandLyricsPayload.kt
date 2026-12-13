// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import btm.m.auraplayer.data.HyperIslandExpandedStyle
import btm.m.auraplayer.data.HyperIslandLyricsConfig
import btm.m.auraplayer.data.HyperIslandSummaryLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal const val HYPER_ISLAND_PIC_APP = "miui.focus.pic_aura_app"
internal const val HYPER_ISLAND_PIC_COVER = "miui.focus.pic_aura_cover"
internal const val HYPER_ISLAND_PIC_SUMMARY = "miui.focus.pic_aura_summary"
internal const val HYPER_ISLAND_ACTION_PLAY_PAUSE = "miui.focus.action_aura_play_pause"
internal const val HYPER_ISLAND_ACTION_NEXT = "miui.focus.action_aura_next"
internal const val HYPER_ISLAND_OUTER_GLOW_EFFECT = "outer_glow"
internal const val HYPER_ISLAND_BIG_GLOW_EXTRA = "miui.bigIsland.effect.src"

private const val HYPER_ISLAND_MAX_PAYLOAD_BYTES = 3072
private const val RING_UNREACHED_COLOR = "#333333"

internal data class HyperIslandLyricsRenderInput(
    val summaryText: String,
    val expandedTitle: String,
    val expandedContent: String,
    val shortTrackTitle: String,
    val progressPercent: Int,
    val accentHex: String,
    val hasCoverPic: Boolean,
    val playPauseLabel: String,
    val nextLabel: String,
)

/**
 * Builds the `miui.focus.param` JSON string conforming to Xiaomi HyperOS Super Island
 * (pId=2143 summary templates, pId=2142 expanded templates, pId=2131 protocol/attrs)
 * and HyperChanger's verified simulation payload layout.
 */
internal fun buildHyperIslandLyricsPayload(
    config: HyperIslandLyricsConfig,
    input: HyperIslandLyricsRenderInput,
): String {
    var summaryCap = config.maxSummaryChars.coerceIn(6, 24)
    var titleCap = 48
    var contentCap = 72

    // Retry with tighter text caps if unusual multi-byte sequences ever exceed the 3 KB HyperOS limit.
    repeat(3) {
        val candidate = buildRawPayload(
            config = config,
            summaryText = ellipsizeForIsland(input.summaryText, summaryCap),
            expandedTitle = ellipsizeForIsland(input.expandedTitle, titleCap),
            expandedContent = ellipsizeForIsland(input.expandedContent, contentCap),
            shortTrackTitle = ellipsizeForIsland(input.shortTrackTitle, 6),
            progressPercent = input.progressPercent.coerceIn(0, 100),
            accentHex = input.accentHex,
            hasCoverPic = input.hasCoverPic,
            playPauseLabel = input.playPauseLabel.take(10),
            nextLabel = input.nextLabel.take(10),
        )
        if (candidate.toByteArray(Charsets.UTF_8).size <= HYPER_ISLAND_MAX_PAYLOAD_BYTES) {
            return candidate
        }
        summaryCap = (summaryCap - 4).coerceAtLeast(4)
        titleCap = (titleCap - 14).coerceAtLeast(16)
        contentCap = (contentCap - 20).coerceAtLeast(16)
    }

    return buildRawPayload(
        config = config,
        summaryText = ellipsizeForIsland(input.summaryText, 6),
        expandedTitle = ellipsizeForIsland(input.expandedTitle, 20),
        expandedContent = ellipsizeForIsland(input.expandedContent, 20),
        shortTrackTitle = ellipsizeForIsland(input.shortTrackTitle, 4),
        progressPercent = input.progressPercent.coerceIn(0, 100),
        accentHex = input.accentHex,
        hasCoverPic = input.hasCoverPic,
        playPauseLabel = input.playPauseLabel.take(6),
        nextLabel = input.nextLabel.take(6),
    )
}

private fun buildRawPayload(
    config: HyperIslandLyricsConfig,
    summaryText: String,
    expandedTitle: String,
    expandedContent: String,
    shortTrackTitle: String,
    progressPercent: Int,
    accentHex: String,
    hasCoverPic: Boolean,
    playPauseLabel: String,
    nextLabel: String,
): String {
    val primaryPic = if (hasCoverPic) HYPER_ISLAND_PIC_COVER else HYPER_ISLAND_PIC_APP
    val summaryPic = HYPER_ISLAND_PIC_SUMMARY

    fun pic(key: String, type: Int = 1) = JSONObject()
        .put("type", type)
        .put("pic", key)
        .put("picDark", key)

    fun text(value: String, highlight: Boolean = false) = JSONObject()
        .put("title", value)
        .put("showHighlightColor", highlight)

    fun ring() = JSONObject()
        .put("progress", progressPercent)
        .put("colorReach", accentHex)
        .put("colorUnReach", RING_UNREACHED_COLOR)
        .put("isCCW", false)

    fun bar() = JSONObject()
        .put("progress", progressPercent)
        .put("colorProgress", accentHex)
        .put("colorProgressEnd", accentHex)

    fun action(key: String, title: String) = JSONObject()
        .put("action", key)
        .put("actionTitle", title)

    val param = JSONObject()
        .put("protocol", 1)
        .put("business", "lyric_display")
        .put("isShowNotification", true)
        .put("islandFirstFloat", config.firstFloat)
        .put("enableFloat", false)
        .put("updatable", true)
        .put("reopen", "reopen")
        .put("timeout", 720)
        .put("aodTitle", summaryText)
        .put("aodPic", summaryPic)
        .put("ticker", summaryText)
        .put("tickerPic", summaryPic)

    if (config.outerGlow) {
        param.put("outEffectSrc", HYPER_ISLAND_OUTER_GLOW_EFFECT)
    }

    // Expanded state (Doc pId=2142 verified OS2/OS3 templates)
    when (config.expandedStyle) {
        HyperIslandExpandedStyle.PROGRESS_CARD -> {
            param.put(
                "chatInfo",
                JSONObject()
                    .put("picProfile", primaryPic)
                    .put("picProfileDark", primaryPic)
                    .put("title", expandedTitle)
                    .put("content", expandedContent),
            )
            param.put("picInfo", pic(HYPER_ISLAND_PIC_APP, type = 1))
            param.put("progressInfo", bar())
        }
        HyperIslandExpandedStyle.MEDIA_ACTIONS -> {
            param.put(
                "iconTextInfo",
                JSONObject()
                    .put("title", expandedTitle)
                    .put("content", expandedContent)
                    .put(
                        "animIconInfo",
                        JSONObject()
                            .put("type", 0)
                            .put("src", primaryPic)
                            .put("srcDark", primaryPic),
                    ),
            )
            param.put("picInfo", pic(HYPER_ISLAND_PIC_APP, type = 1))
            param.put(
                "textButton",
                JSONArray()
                    .put(action(HYPER_ISLAND_ACTION_PLAY_PAUSE, playPauseLabel))
                    .put(action(HYPER_ISLAND_ACTION_NEXT, nextLabel)),
            )
        }
        HyperIslandExpandedStyle.COMPACT_TEXT -> {
            param.put(
                "baseInfo",
                JSONObject()
                    .put("type", 1)
                    .put("title", expandedTitle)
                    .put("content", expandedContent),
            )
            param.put("picInfo", pic(primaryPic, type = 3))
        }
    }

    // Summary state (Doc pId=2143 Big Island & Small Island templates)
    val leftArea = JSONObject()
        .put("type", 1)
        .put("picInfo", pic(summaryPic, type = 1))
    val bigIsland = JSONObject().put("imageTextInfoLeft", leftArea)

    when (config.summaryLayout) {
        HyperIslandSummaryLayout.ICON_LEFT_LYRIC_RIGHT -> {
            // Template 2: Icon on left (A), lyric text on right (B)
            bigIsland.put("textInfo", text(summaryText, highlight = config.highlightSummaryText))
        }
        HyperIslandSummaryLayout.LYRIC_LEFT_RING_RIGHT -> {
            // Template 5: Icon + lyric text on left (A), progress ring + percentage on right (B)
            leftArea.put("textInfo", text(summaryText, highlight = config.highlightSummaryText))
            bigIsland.put(
                "progressTextInfo",
                JSONObject()
                    .put("progressInfo", ring())
                    .put("textInfo", text("$progressPercent%", highlight = config.highlightSummaryText)),
            )
        }
        HyperIslandSummaryLayout.TITLE_LEFT_LYRIC_RIGHT -> {
            // Template 2 dual text: Icon + short track title on left (A), lyric text on right (B)
            if (shortTrackTitle.isNotBlank()) {
                leftArea.put("textInfo", text(shortTrackTitle, highlight = false))
            }
            bigIsland.put("textInfo", text(summaryText, highlight = config.highlightSummaryText))
        }
    }

    val smallIsland = JSONObject()
    if (config.smallIslandProgressRing) {
        // Small Island Template 2: Icon + circular progress ring
        smallIsland.put(
            "combinePicInfo",
            JSONObject()
                .put("picInfo", pic(summaryPic, type = 1))
                .put("progressInfo", ring()),
        )
    } else {
        // Small Island Template 1: Icon only
        smallIsland.put("picInfo", pic(summaryPic, type = 1))
    }

    val islandParam = JSONObject()
        .put("islandProperty", 1)
        .put("islandTimeout", 3600)
        .put("bigIslandArea", bigIsland)
        .put("smallIslandArea", smallIsland)

    if (config.highlightSummaryText) {
        islandParam.put("highlightColor", accentHex)
    }
    if (config.outerGlow) {
        islandParam.put("outEffectSrc", HYPER_ISLAND_OUTER_GLOW_EFFECT)
    }

    param.put("param_island", islandParam)
    return JSONObject().put("param_v2", param).toString()
}

internal fun ellipsizeForIsland(raw: String, maxChars: Int): String {
    val clean = raw.replace('\n', ' ').replace('\r', ' ').replace(Regex("\\s+"), " ").trim()
    if (clean.length <= maxChars || maxChars <= 1) return clean
    return clean.take(maxChars - 1).trimEnd() + "…"
}

internal fun formatHexColorRgb(argb: Int): String =
    String.format(Locale.US, "#%06X", argb and 0x00FFFFFF)

/**
 * Queries Xiaomi HyperOS focus notification protocol version (Doc pId=2131 §五.2):
 * 0 = unsupported / unknown, 1 = OS1, 2 = OS2 focus notification, 3 = OS3 Super Island.
 */
internal fun queryHyperFocusProtocolVersion(context: Context): Int = runCatching {
    Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
}.getOrDefault(0)

/**
 * Queries whether the current package holds HyperOS focus notification permission (Doc pId=2131 §五.3).
 * Potentially blocking IPC; invoke off the main thread when used in UI.
 */
internal fun queryHyperFocusPermission(context: Context): Boolean = runCatching {
    val uri = Uri.parse("content://miui.statusbar.notification.public")
    val extras = Bundle().apply { putString("package", context.packageName) }
    val result = context.contentResolver.call(uri, "canShowFocus", null, extras)
    result?.getBoolean("canShowFocus", false) ?: false
}.getOrDefault(false)
