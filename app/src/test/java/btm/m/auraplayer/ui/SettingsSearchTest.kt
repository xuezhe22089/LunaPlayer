package btm.m.auraplayer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val sampleEntries = listOf(
        SettingsSearchEntry(
            id = "theme",
            category = SettingsSearchCategory.APPEARANCE,
            title = "主题与颜色",
            keywords = listOf("外观", "深色模式", "monet", "oklab"),
            target = SettingsSearchTarget.Route("theme"),
        ),
        SettingsSearchEntry(
            id = "floating_lyrics",
            category = SettingsSearchCategory.PLAYBACK,
            title = "悬浮歌词",
            path = listOf("正在播放界面"),
            keywords = listOf("播放", "桌面歌词", "lyrics"),
            target = SettingsSearchTarget.Route("floating_lyrics"),
        ),
        SettingsSearchEntry(
            id = "audio_usb_exclusive",
            category = SettingsSearchCategory.PLAYBACK,
            title = "USB 独占输出",
            path = listOf("音频"),
            keywords = listOf("播放", "dac", "hifi"),
            target = SettingsSearchTarget.Route("audio_settings"),
        ),
    )

    @Test
    fun blankQueryReturnsEmptyResults() {
        assertTrue(filterSettingsSearchEntries(sampleEntries, "").isEmpty())
        assertTrue(filterSettingsSearchEntries(sampleEntries, "   ").isEmpty())
    }

    @Test
    fun matchesAcrossTitlePathAndKeywordsCaseInsensitively() {
        assertEquals(listOf(sampleEntries[0]), filterSettingsSearchEntries(sampleEntries, "主题"))
        assertEquals(listOf(sampleEntries[0]), filterSettingsSearchEntries(sampleEntries, "MONET"))
        assertEquals(listOf(sampleEntries[1]), filterSettingsSearchEntries(sampleEntries, "播放 歌词"))
        assertEquals(listOf(sampleEntries[2]), filterSettingsSearchEntries(sampleEntries, "dac"))
        assertTrue(filterSettingsSearchEntries(sampleEntries, "不存在的设置").isEmpty())
    }

    @Test
    fun formatsBreadcrumbAndSummaryCleanly() {
        assertEquals("正在播放界面", formatSettingsSearchSummary(sampleEntries[1]))
        assertEquals(
            "外观 · 详细说明",
            formatSettingsSearchSummary(
                sampleEntries[0].copy(path = listOf("外观"), summary = "详细说明"),
            ),
        )
        assertNull(formatSettingsSearchSummary(sampleEntries[0]))
    }
}
