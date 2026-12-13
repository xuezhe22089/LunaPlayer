package btm.m.auraplayer.ui

import btm.m.auraplayer.data.Appearance
import btm.m.auraplayer.data.AppGlassMaterial
import btm.m.auraplayer.data.AuraSettings
import btm.m.auraplayer.data.BottomNavigationTab
import btm.m.auraplayer.data.UiScalePreset
import btm.m.auraplayer.ui.navigation.NavigationMaterialSettings
import btm.m.auraplayer.ui.navigation.NavigationStyle
import dev.pascal.oneuikit.MonetTones
import dev.pascal.oneuikit.OneUiWidgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStyleAndNavigationTest {
    @Test
    fun appearanceDefaultsToHyperUiStyle() {
        assertEquals("hyper", Appearance().uiStyle)
    }

    @Test
    fun interfaceScaleUsesSavedPresetOrCustomHundredths() {
        val appearance = Appearance(customUiScalePercentHundredths = 12_345)
        assertEquals(UiScalePreset.PERCENT_100, UiScalePreset.fromPreference(null))
        assertEquals(UiScalePreset.PERCENT_100, UiScalePreset.fromPreference("unknown"))
        assertEquals(1f, appearance.uiScale, 0f)

        val preset = UiScalePreset.fromPreference(UiScalePreset.PERCENT_75.name)
        assertEquals(0.75f, appearance.copy(uiScalePreset = preset).uiScale, 0f)

        val custom = UiScalePreset.fromPreference(UiScalePreset.CUSTOM.name)
        assertEquals(1.2345f, appearance.copy(uiScalePreset = custom).uiScale, 0.000001f)
        assertEquals(1f, Appearance(uiScalePreset = custom).uiScale, 0f)
    }

    @Test
    fun uiStyleNormalizationAcceptsHyperMaterialAndOne() {
        assertEquals("hyper", AuraSettings.normalizeUiStyle("hyper"))
        assertEquals("material", AuraSettings.normalizeUiStyle("material"))
        assertEquals("one", AuraSettings.normalizeUiStyle("one"))
        assertEquals("hyper", AuraSettings.normalizeUiStyle("unknown"))
        assertEquals("hyper", AuraSettings.normalizeUiStyle(null))
    }

    @Test
    fun navigationStyleParsesMaterialAndOneAndExcludesMaterialTuning() {
        assertEquals(NavigationStyle.MATERIAL, NavigationStyle.fromPreference("material"))
        assertEquals("material", NavigationStyle.MATERIAL.preferenceValue)
        assertFalse(NavigationStyle.MATERIAL in NavigationMaterialSettings.styles)

        assertEquals(NavigationStyle.ONE, NavigationStyle.fromPreference("one"))
        assertEquals("one", NavigationStyle.ONE.preferenceValue)
        assertFalse(NavigationStyle.ONE in NavigationMaterialSettings.styles)
    }

    @Test
    fun liquidNavigationAloneFollowsTheGlobalLiquidGlassVersion() {
        assertEquals(listOf(NavigationStyle.LIQUID_GLASS), NavigationStyle.entries.filter { it.followsLiquidGlassVersion })
    }

    @Test
    fun softGlassMaterialAndNavigationHaveIndependentPreferences() {
        assertEquals("soft_glass", AppGlassMaterial.SOFT_GLASS.preferenceValue)
        assertEquals(AppGlassMaterial.SOFT_GLASS, AppGlassMaterial.fromPreference("soft_glass"))
        assertEquals(AppGlassMaterial.GLASS, AppGlassMaterial.fromPreference(null))
        assertEquals(AppGlassMaterial.HYPER_GLASS, AppGlassMaterial.fromPreference("hyper_glass"))

        val navigation = NavigationStyle.fromPreference("soft_glass")
        assertEquals(NavigationStyle.SOFT_GLASS, navigation)
        assertEquals("soft_glass", navigation.preferenceValue)
        assertEquals(NavigationStyle.HYPER_OS_FLOATING, navigation.layoutStyle)
        assertEquals(NavigationStyle.HYPER_OS_FLOATING, NavigationStyle.fromPreference(null))
    }

    @Test
    fun bottomNavigationUsesConfiguredTabsInDisplayOrder() {
        val defaults = Appearance()
        assertEquals(BottomNavigationTab.entries.toList(), defaults.visibleBottomNavigationTabs())

        val configured = defaults.copy(bottomNavigationTabs = setOf(BottomNavigationTab.LOCAL, BottomNavigationTab.CLOUD))
        assertEquals(listOf(BottomNavigationTab.CLOUD, BottomNavigationTab.LOCAL), configured.visibleBottomNavigationTabs())
        assertEquals(listOf(BottomNavigationTab.LOCAL), configured.copy(cloudDisabled = true).visibleBottomNavigationTabs())
    }

    @Test
    fun cloudOnlyNavigationFallsBackToHomeInLocalMode() {
        val configured = Appearance(bottomNavigationTabs = setOf(BottomNavigationTab.CLOUD))
        assertEquals(listOf(BottomNavigationTab.CLOUD), configured.visibleBottomNavigationTabs())
        assertEquals(listOf(BottomNavigationTab.HOME), configured.copy(cloudDisabled = true).visibleBottomNavigationTabs())
    }

    @Test
    fun oneUiMonetTonesPreserveLightDarkSurfaceContrastAndStepRules() {
        val seed = 0xFF0381FE.toInt()
        val light = MonetTones.fromSeed(seed, dark = false)
        val dark = MonetTones.fromSeed(seed, dark = true)

        assertEquals(seed, light.accent)
        assertEquals(seed, dark.accent)
        assertTrue(MonetTones.luma(light.background) > 0.85)
        assertTrue(MonetTones.luma(light.card) > MonetTones.luma(light.background))
        assertTrue(MonetTones.luma(light.text) < 0.1)

        assertTrue(MonetTones.luma(dark.background) < 0.05)
        assertTrue(MonetTones.luma(dark.card) > MonetTones.luma(dark.background))
        assertTrue(MonetTones.luma(dark.text) > 0.85)

        assertEquals(1, OneUiWidgets.stepFor(10))
        assertEquals(2, OneUiWidgets.stepFor(20))
        assertEquals(5, OneUiWidgets.stepFor(100))
    }

    @Test
    fun disableAdvancedMaterialDefaultsToFalse() {
        val defaults = Appearance()
        assertFalse(defaults.disableAdvancedMaterial)
        assertTrue(defaults.copy(disableAdvancedMaterial = true).disableAdvancedMaterial)
    }

    @Test
    fun bottomChromeFollowsNavigationStyleRegardlessOfUiStyle() {
        assertEquals(AppUiStyle.HYPER, resolveBottomBarChromeUiStyle("hyper_os_floating"))
        assertEquals(AppUiStyle.HYPER, resolveBottomBarChromeUiStyle("harmony_os_floating"))
        assertEquals(AppUiStyle.HYPER, resolveBottomBarChromeUiStyle("liquid_glass"))
        assertEquals(AppUiStyle.MATERIAL, resolveBottomBarChromeUiStyle("material"))
        assertEquals(AppUiStyle.ONE, resolveBottomBarChromeUiStyle("one"))
    }

    @Test
    fun materialTabCentersIconWhenUnselectedAndAlignsVerticallyWhenSelected() {
        assertEquals(11f * 1.08f, MATERIAL_NAV_SELECTED_LABEL_SP, 0.0001f)

        val unselected = computeMaterialTabPlacement(
            slotWidth = 120,
            slotHeight = 60,
            iconWidth = 24,
            iconHeight = 24,
            labelWidth = 36,
            labelHeight = 14,
            gapPx = 4,
            slideOffsetPx = 8f,
            spatialReveal = 0f,
        )
        assertEquals((120 - 24) / 2, unselected.iconX)
        assertEquals((60 - 24) / 2, unselected.iconY)

        val selected = computeMaterialTabPlacement(
            slotWidth = 120,
            slotHeight = 60,
            iconWidth = 24,
            iconHeight = 24,
            labelWidth = 36,
            labelHeight = 14,
            gapPx = 4,
            slideOffsetPx = 8f,
            spatialReveal = 1f,
        )
        assertEquals((120 - (24 + 4 + 36)) / 2, selected.iconX)
        assertEquals(selected.iconX + 24 + 4, selected.labelX)
        assertEquals(60 / 2f, selected.iconY + 24 / 2f, 0.5f)
        assertEquals(60 / 2f, selected.labelY + 14 / 2f, 0.5f)
    }

    @Test
    fun solidTopBarHeightFactorIs12PercentShorterThanProgressiveFactor() {
        assertEquals(PROGRESSIVE_TOP_BAR_HEIGHT_FACTOR * 0.88f, SOLID_TOP_BAR_HEIGHT_FACTOR, 0.0001f)
    }
}
