// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SearchBehaviorSettingsTest {
    @Test
    fun olderSettingsLeaveSearchReturnDisabled() {
        val decoded = AuraSettings.decodeSearchSettingsConfig("""{"rememberQuery":true}""")

        assertFalse(decoded.restoreSearchOnBack)
    }

    @Test
    fun searchReturnIsPersistedIndependentlyOfRememberQuery() {
        val config = SearchSettingsConfig(restoreSearchOnBack = true, rememberQuery = false)

        assertEquals(config, AuraSettings.decodeSearchSettingsConfig(AuraSettings.encodeSearchSettingsConfig(config)))
    }
}
