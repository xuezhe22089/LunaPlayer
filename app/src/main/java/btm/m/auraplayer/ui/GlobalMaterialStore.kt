// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.Context
import btm.m.auraplayer.data.AppGlassMaterial
import btm.m.auraplayer.data.LiquidGlassVersion
import btm.m.auraplayer.ui.navigation.NavigationMaterial
import btm.m.auraplayer.ui.navigation.NavigationMaterialCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

internal enum class GlobalMaterialStyle(val key: String) {
    LIQUID_26("liquid_26"),
    LIQUID_27("liquid_27"),
    HYPER("hyper_glass"),
    SOFT("soft_glass");

    companion object {
        fun from(material: AppGlassMaterial, liquidVersion: LiquidGlassVersion): GlobalMaterialStyle =
            when (material) {
                AppGlassMaterial.GLASS -> if (liquidVersion == LiquidGlassVersion.V27) LIQUID_27 else LIQUID_26
                AppGlassMaterial.HYPER_GLASS -> HYPER
                AppGlassMaterial.SOFT_GLASS -> SOFT
            }
    }
}

internal class GlobalMaterialStore(context: Context) {
    private val prefs = context.getSharedPreferences("aura.global-material.v1", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(
        runCatching { JSONObject(prefs.getString("materials", "{}").orEmpty()) }
            .getOrNull().let { json ->
                GlobalMaterialStyle.entries.associateWith { style ->
                    NavigationMaterialCodec.decodeMaterial(json?.optJSONObject(style.key), NavigationMaterial())
                }
            },
    )
    val state = mutable.asStateFlow()

    fun update(style: GlobalMaterialStyle, change: (NavigationMaterial) -> NavigationMaterial) {
        mutable.update { values -> values + (style to change(values.getValue(style)).normalized()) }
    }

    fun save() {
        val json = JSONObject()
        for ((style, material) in mutable.value) {
            json.put(style.key, NavigationMaterialCodec.encodeMaterial(material))
        }
        prefs.edit().putString("materials", json.toString()).apply()
    }
}
