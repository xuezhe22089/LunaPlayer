// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.os.Build

internal object DeviceProfile {
    val marketName: String by lazy {
        systemProperty("ro.product.marketname").ifBlank { Build.MODEL.orEmpty() }
    }

    val looksLikeTablet: Boolean by lazy {
        marketName.contains("pad", ignoreCase = true) ||
            marketName.contains("tablet", ignoreCase = true) ||
            marketName.contains("平板")
    }

    fun systemProperty(name: String): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, name) as? String
    }.getOrNull().orEmpty().trim()
}
