package btm.m.auraplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSearchSettingsTest {
    @Test
    fun lyricSearchPreservesTheOldCloudCategoryAndPersistsOptOut() {
        val previous = AuraSettings.decodeSearchSettingsConfig("""{"defaultCategory":"lyrics"}""")
        assertTrue(previous.searchLyrics)
        assertTrue(SearchCategory.LYRICS in previous.categories(SearchContentScope.LOCAL, "netease"))
        assertTrue(SearchCategory.LYRICS in previous.categories(SearchContentScope.CLOUD, PROVIDER_QQ))

        val disabled = previous.copy(searchLyrics = false)
        val restored = AuraSettings.decodeSearchSettingsConfig(AuraSettings.encodeSearchSettingsConfig(disabled))
        assertEquals(disabled, restored)
        assertEquals(setOf(SearchCategory.ALL, SearchCategory.SONG, SearchCategory.ALBUM, SearchCategory.ARTIST),
            restored.categories(SearchContentScope.LOCAL, "netease").toSet())
        assertEquals(SearchCategory.entries - SearchCategory.LYRICS, restored.categories(SearchContentScope.CLOUD, "netease"))
        assertEquals(restored.categories(SearchContentScope.LOCAL, "netease"), restored.categories(SearchContentScope.CLOUD, PROVIDER_QQ))
    }

    @Test
    fun upgradesExistingQqSearchPreferenceWhileAllowingIndependentSelection() {
        assertEquals("qq", AuraSettings.normalizeCloudSearchSource(null, "qq"))
        assertEquals("netease", AuraSettings.normalizeCloudSearchSource(null, "all"))
        assertEquals("netease", AuraSettings.normalizeCloudSearchSource("netease", "qq"))
        assertEquals("qq", AuraSettings.normalizeCloudSearchSource("qq", "netease"))
        assertEquals("netease", AuraSettings.normalizeCloudSearchSource("unsupported", "qq"))
    }
}
