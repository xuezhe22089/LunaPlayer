// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import com.materialkolor.hct.Hct
import com.materialkolor.palettes.CorePalettes
import com.materialkolor.palettes.TonalPalette

/** Keeps the original Monet palettes used by artwork and widget themes. */
internal fun monetCorePalettes(seed: Int): CorePalettes {
    val color = Hct.fromInt(seed)
    return CorePalettes(
        primary = TonalPalette.fromHueAndChroma(color.hue, maxOf(48.0, color.chroma)),
        secondary = TonalPalette.fromHueAndChroma(color.hue, 16.0),
        tertiary = TonalPalette.fromHueAndChroma(color.hue + 60.0, 24.0),
        neutral = TonalPalette.fromHueAndChroma(color.hue, 4.0),
        neutralVariant = TonalPalette.fromHueAndChroma(color.hue, 8.0),
    )
}
