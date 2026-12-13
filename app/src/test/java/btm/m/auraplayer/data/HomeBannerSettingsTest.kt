// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeBannerSettingsTest {
    @Test
    fun followingUsesTheWholeSourceConfigAndRestoresThePreviousConfigOnUnfollow() {
        val local = HomeBannerConfig(style = LocalBannerStyle.ROUNDED_CARD, imagePath = "local.jpg")
        val qq = HomeBannerConfig(
            style = LocalBannerStyle.IMMERSIVE_GLASS,
            imagePath = "qq.jpg",
            motionPlayMode = BannerMotionPlayMode.ONCE,
            styleConfigs = mapOf(LocalBannerStyle.IMMERSIVE_GLASS to LocalBannerStyleConfig(heightDp = 240)),
        )
        val settings = Appearance(qqBannerConfig = qq)
            .withBannerConfig(HomeBannerTarget.LOCAL) { local.copy(followTarget = HomeBannerTarget.NETEASE) }
            .withBannerConfig(HomeBannerTarget.NETEASE) { it.copy(followTarget = HomeBannerTarget.QQ) }

        assertEquals(HomeBannerTarget.QQ, settings.effectiveBannerTarget(HomeBannerTarget.LOCAL))
        assertEquals(qq, settings.effectiveBannerConfig(HomeBannerTarget.LOCAL))
        assertEquals(local, settings.withBannerConfig(HomeBannerTarget.LOCAL) { it.copy(followTarget = null) }
            .effectiveBannerConfig(HomeBannerTarget.LOCAL))
    }

    @Test
    fun detectsCyclesAndFallsBackToThePagesOwnBanner() {
        val settings = Appearance(localBannerFollowTarget = HomeBannerTarget.NETEASE)
            .withBannerConfig(HomeBannerTarget.NETEASE) { it.copy(followTarget = HomeBannerTarget.QQ) }

        assertFalse(settings.canFollowBanner(HomeBannerTarget.QQ, HomeBannerTarget.LOCAL))
        assertFalse(settings.canFollowBanner(HomeBannerTarget.QQ, HomeBannerTarget.QQ))
        assertTrue(settings.canFollowBanner(HomeBannerTarget.QQ, null))

        val cyclic = settings.withBannerConfig(HomeBannerTarget.QQ) { it.copy(followTarget = HomeBannerTarget.LOCAL) }
        HomeBannerTarget.entries.forEach { target ->
            assertEquals(cyclic.bannerConfig(target), cyclic.effectiveBannerConfig(target))
        }
    }

    @Test
    fun cloudBannerFollowTargetRoundTripsAndOlderBannersDefaultToIndependent() {
        HomeBannerTarget.entries.forEach { source ->
            val config = HomeBannerConfig(imagePath = "banner.jpg", followTarget = source)
            assertEquals(config, AuraSettings.decodeHomeBannerConfig(AuraSettings.encodeHomeBannerConfig(config)))
        }
        val old = AuraSettings.decodeHomeBannerConfig("""{"style":"ROUNDED_CARD","imagePath":"banner.jpg"}""")
        assertNull(old.followTarget)
        assertEquals(LocalBannerStyle.ROUNDED_CARD, old.style)
        assertEquals("banner.jpg", old.imagePath)
        assertNull(AuraSettings.decodeHomeBannerConfig("""{"followTarget":"unknown"}""").followTarget)
    }
}
