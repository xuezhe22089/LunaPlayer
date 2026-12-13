// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchAppearanceSettingsTest {
    @Test
    fun olderSearchSettingsUseDefaultAppearance() {
        val decoded = AuraSettings.decodeSearchSettingsConfig("""{"historyLimit":15}""")

        assertEquals(SearchSettingsConfig(historyLimit = 15), decoded)
    }

    @Test
    fun searchAppearanceRoundTripsForEveryMaterial() {
        SearchMaterial.entries.forEach { material ->
            val config = SearchSettingsConfig(
                material = material,
                fullScreenBlurPercent = -55,
                fullScreenOpacityPercent = 82,
                fullScreenDarkenPercent = 47,
            )

            assertEquals(config, AuraSettings.decodeSearchSettingsConfig(AuraSettings.encodeSearchSettingsConfig(config)))
        }
    }

    @Test
    fun outOfRangeAppearanceValuesAreNormalized() {
        val decoded = AuraSettings.decodeSearchSettingsConfig(
            """{"material":"unknown","fullScreenBlurPercent":-130,"fullScreenOpacityPercent":115,"fullScreenDarkenPercent":110}""",
        )

        assertEquals(
            SearchSettingsConfig(fullScreenBlurPercent = -100, fullScreenOpacityPercent = 100, fullScreenDarkenPercent = 100),
            decoded,
        )
        assertEquals(0, SearchSettingsConfig(fullScreenDarkenPercent = -10).normalized().fullScreenDarkenPercent)
    }
}
