// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.os.Build

internal object DeviceProfile {
    val isHyperOs: Boolean by lazy {
        val name = "ro.mi.os.version.code"
        // Some Android builds restrict non-SDK access to SystemProperties.
        val version = runCatching { readSystemProperty(name) }.getOrElse {
            runCatching {
                ProcessBuilder("/system/bin/getprop", name).start().inputStream
                    .bufferedReader().use { reader -> reader.readLine().orEmpty().trim() }
            }.getOrDefault("")
        }
        version.isNotEmpty()
    }

    val marketName: String by lazy {
        systemProperty("ro.product.marketname").ifBlank { Build.MODEL.orEmpty() }
    }

    val looksLikeTablet: Boolean by lazy {
        marketName.contains("pad", ignoreCase = true) ||
            marketName.contains("tablet", ignoreCase = true) ||
            marketName.contains("平板")
    }

    fun systemProperty(name: String): String = runCatching { readSystemProperty(name) }.getOrDefault("")

    private fun readSystemProperty(name: String): String = (
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, name) as? String
    ).orEmpty().trim()
}
