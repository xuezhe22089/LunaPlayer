// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.auraplayer.ui.navigation

enum class NavigationStyle(val preferenceValue: String, val displayName: String) {
    LIQUID_GLASS("liquid_glass", "液态玻璃底部导航栏"),
    HYPER_OS("hyper_os", "HyperOS 底部导航栏"),
    HYPER_OS_FLOATING("hyper_os_floating", "HyperOS 悬浮导航栏"),
    HARMONY_OS_FLOATING("harmony_os_floating", "Harmony 悬浮导航栏"),
    MATERIAL("material", "Material 导航栏"),
    ONE("one", "One UI 导航栏"),
    SOFT_GLASS("soft_glass", "柔光玻璃导航栏");

    val layoutStyle: NavigationStyle
        get() = if (this == SOFT_GLASS) HYPER_OS_FLOATING else this

    internal val followsLiquidGlassVersion: Boolean
        get() = this == LIQUID_GLASS

    companion object {
        const val PREFERENCE_KEY = "nav_style"
        const val DEFAULT_VALUE = "hyper_os_floating"

        @JvmStatic
        fun fromPreference(value: String?): NavigationStyle =
            entries.firstOrNull { it.preferenceValue == value } ?: HYPER_OS_FLOATING
    }
}

enum class AppColorMode(val preferenceValue: String, val displayName: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色模式"),
    DARK("dark", "深色模式");

    companion object {
        const val DEFAULT_VALUE = "system"

        @JvmStatic
        fun fromPreference(value: String?): AppColorMode =
            entries.firstOrNull { it.preferenceValue == value } ?: SYSTEM
    }
}

enum class LabelMode(val preferenceValue: String, val displayName: String) {
    ICON_AND_TEXT("icon_and_text", "图标和文本"),
    ICON_ONLY("icon_only", "仅图标"),
    TEXT_ONLY("text_only", "仅文本");

    companion object {
        const val DEFAULT_VALUE = "icon_and_text"

        @JvmStatic
        fun fromPreference(value: String?): LabelMode =
            entries.firstOrNull { it.preferenceValue == value } ?: ICON_AND_TEXT
    }
}
