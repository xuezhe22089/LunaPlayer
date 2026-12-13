// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import java.util.Locale

enum class FloatingLyricsBrand {
    XIAOMI,
    OPPO_GROUP,
    VIVO,
    SAMSUNG,
    HONOR,
    MEIZU,
    GENERIC_ANDROID,
}

/**
 * Mainstream Android OEM/ROM compatibility helper for SYSTEM_ALERT_WINDOW floating lyrics
 * (Xiaomi HyperOS/MIUI, OPPO/OnePlus/Realme ColorOS/OxygenOS, vivo/iQOO OriginOS,
 * Samsung OneUI, Honor MagicOS, Meizu Flyme, Pixel/Motorola/Nothing/AOSP; excluding Huawei).
 */
object FloatingLyricsBrandAdapter {

    fun detectBrand(): FloatingLyricsBrand {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.US)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.US)
        val combined = "$manufacturer $brand"
        return when {
            combined.contains("xiaomi") ||
                combined.contains("redmi") ||
                combined.contains("poco") ||
                systemProperty("ro.miui.ui.version.name").isNotEmpty() ||
                systemProperty("ro.mi.os.version.name").isNotEmpty() -> FloatingLyricsBrand.XIAOMI

            combined.contains("oppo") ||
                combined.contains("oneplus") ||
                combined.contains("realme") ||
                systemProperty("ro.build.version.oplusrom").isNotEmpty() -> FloatingLyricsBrand.OPPO_GROUP

            combined.contains("vivo") ||
                combined.contains("iqoo") ||
                systemProperty("ro.vivo.os.version").isNotEmpty() -> FloatingLyricsBrand.VIVO

            combined.contains("samsung") -> FloatingLyricsBrand.SAMSUNG

            combined.contains("honor") -> FloatingLyricsBrand.HONOR

            combined.contains("meizu") -> FloatingLyricsBrand.MEIZU

            else -> FloatingLyricsBrand.GENERIC_ANDROID
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return true
        val mode = runCatching {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                Process.myUid(),
                context.packageName,
            )
        }.getOrDefault(AppOpsManager.MODE_ALLOWED)
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    /**
     * Some OEMs (notably OriginOS i-Manager and ColorOS SafeCenter) warn or clip overlays
     * that cross system bar/cutout bounds with FLAG_LAYOUT_NO_LIMITS. Keep overlays inside
     * inset-adjusted safe bounds on all brands while respecting cutout margins.
     */
    fun useStrictInsetBounds(brand: FloatingLyricsBrand = detectBrand()): Boolean =
        brand == FloatingLyricsBrand.VIVO ||
            brand == FloatingLyricsBrand.OPPO_GROUP ||
            brand == FloatingLyricsBrand.SAMSUNG

    /**
     * Android 12+ enforces untrusted-touch occlusion opacity checks for FLAG_NOT_TOUCHABLE
     * overlay windows. Keeping locked window alpha slightly below 1.0 (while keeping text
     * crisp) and tight window bounds prevents pass-through touch blocking across OEM ROMs.
     */
    fun lockedWindowAlpha(brand: FloatingLyricsBrand = detectBrand()): Float = when (brand) {
        FloatingLyricsBrand.SAMSUNG,
        FloatingLyricsBrand.OPPO_GROUP,
        FloatingLyricsBrand.VIVO,
        FloatingLyricsBrand.XIAOMI,
        -> 0.99f
        else -> 1.0f
    }

    fun brandDisplayName(brand: FloatingLyricsBrand = detectBrand()): String = when (brand) {
        FloatingLyricsBrand.XIAOMI -> tr("floating_lyrics_brand_xiaomi", "小米 / Redmi（HyperOS / MIUI）")
        FloatingLyricsBrand.OPPO_GROUP -> tr("floating_lyrics_brand_oppo", "OPPO / 一加 / 真我（ColorOS）")
        FloatingLyricsBrand.VIVO -> tr("floating_lyrics_brand_vivo", "vivo / iQOO（OriginOS）")
        FloatingLyricsBrand.SAMSUNG -> tr("floating_lyrics_brand_samsung", "三星（One UI）")
        FloatingLyricsBrand.HONOR -> tr("floating_lyrics_brand_honor", "荣耀（MagicOS）")
        FloatingLyricsBrand.MEIZU -> tr("floating_lyrics_brand_meizu", "魅族（Flyme）")
        FloatingLyricsBrand.GENERIC_ANDROID -> tr("floating_lyrics_brand_generic", "标准 Android（AOSP / Pixel）")
    }

    fun brandPermissionGuide(brand: FloatingLyricsBrand = detectBrand()): String = when (brand) {
        FloatingLyricsBrand.XIAOMI -> tr(
            "floating_lyrics_guide_xiaomi",
            "HyperOS / MIUI 建议开启「显示悬浮窗」与「后台弹出界面」，并在省电策略中设为「无限制」，避免切后台后悬浮歌词被系统回收。",
        )
        FloatingLyricsBrand.OPPO_GROUP -> tr(
            "floating_lyrics_guide_oppo",
            "ColorOS / OxygenOS 建议开启「悬浮窗」与「后台弹出界面」，并在应用耗电管理中允许完全后台行为，以保证切歌与控制稳定响应。",
        )
        FloatingLyricsBrand.VIVO -> tr(
            "floating_lyrics_guide_vivo",
            "OriginOS 建议在 i 管家 / 应用权限中开启「悬浮窗」与「后台弹出界面」，并允许后台高耗电运行，防止歌词窗口被系统挂起。",
        )
        FloatingLyricsBrand.SAMSUNG -> tr(
            "floating_lyrics_guide_samsung",
            "One UI 建议开启「出现在其他应用顶部」，并在电池设置中设为「不受限制」以移出休眠应用列表；分屏与 DeX 模式下会自动重排位置。",
        )
        FloatingLyricsBrand.HONOR -> tr(
            "floating_lyrics_guide_honor",
            "MagicOS 建议开启「悬浮窗」权限，并在应用启动管理中改为手动允许后台活动，避免息屏或切后台时歌词中断。",
        )
        FloatingLyricsBrand.MEIZU -> tr(
            "floating_lyrics_guide_meizu",
            "Flyme 建议开启「悬浮窗」权限并在手机管家中允许后台保持运行，确保悬浮歌词实时同步。",
        )
        FloatingLyricsBrand.GENERIC_ANDROID -> tr(
            "floating_lyrics_guide_generic",
            "开启「显示在其他应用上层」权限即可在应用外显示悬浮歌词；如需长时间后台常驻，建议将电池使用设为不受限制。",
        )
    }

    fun openOverlayPermissionSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            // Standard Android 13+ direct package overlay permission screen works reliably on most modern ROMs.
            add(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$pkg"),
                ),
            )
            when (detectBrand()) {
                FloatingLyricsBrand.XIAOMI -> {
                    add(
                        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                            setClassName(
                                "com.miui.securitycenter",
                                "com.miui.permcenter.permissions.PermissionsEditorActivity",
                            )
                            putExtra("extra_pkgname", pkg)
                        },
                    )
                }
                FloatingLyricsBrand.VIVO -> {
                    add(
                        Intent().apply {
                            component = ComponentName(
                                "com.vivo.permissionmanager",
                                "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity",
                            )
                            putExtra("packagename", pkg)
                        },
                    )
                }
                FloatingLyricsBrand.OPPO_GROUP -> {
                    add(
                        Intent().apply {
                            component = ComponentName(
                                "com.oplus.safecenter",
                                "com.oplus.safecenter.sysfloatwindow.FloatWindowListActivity",
                            )
                            putExtra("packageName", pkg)
                        },
                    )
                    add(
                        Intent().apply {
                            component = ComponentName(
                                "com.coloros.safecenter",
                                "com.coloros.safecenter.sysfloatwindow.FloatWindowListActivity",
                            )
                            putExtra("packageName", pkg)
                        },
                    )
                }
                FloatingLyricsBrand.MEIZU -> {
                    add(
                        Intent("com.meizu.safe.security.SHOW_APPSEC").apply {
                            putExtra("packageName", pkg)
                        },
                    )
                }
                else -> Unit
            }
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$pkg"),
                ),
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    fun openBrandPermissionsSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            when (detectBrand()) {
                FloatingLyricsBrand.XIAOMI -> {
                    add(
                        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                            setClassName(
                                "com.miui.securitycenter",
                                "com.miui.permcenter.permissions.PermissionsEditorActivity",
                            )
                            putExtra("extra_pkgname", pkg)
                        },
                    )
                }
                FloatingLyricsBrand.VIVO -> {
                    add(
                        Intent().apply {
                            component = ComponentName(
                                "com.vivo.permissionmanager",
                                "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity",
                            )
                            putExtra("packagename", pkg)
                        },
                    )
                }
                FloatingLyricsBrand.OPPO_GROUP -> {
                    add(
                        Intent().apply {
                            component = ComponentName(
                                "com.oplus.securitypermission",
                                "com.oplus.securitypermission.permission.PermissionGroupsActivity",
                            )
                            putExtra("packageName", pkg)
                        },
                    )
                }
                else -> Unit
            }
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$pkg"),
                ),
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = buildList {
            when (detectBrand()) {
                FloatingLyricsBrand.XIAOMI -> {
                    add(
                        Intent().apply {
                            component = ComponentName(
                                "com.miui.powerkeeper",
                                "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                            )
                            putExtra("package_name", pkg)
                            putExtra("package_label", context.applicationInfo.loadLabel(context.packageManager).toString())
                        },
                    )
                }
                else -> Unit
            }
            add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$pkg"),
                ),
            )
        }
        return launchFirstResolvable(context, candidates)
    }

    private fun launchFirstResolvable(context: Context, intents: List<Intent>): Boolean {
        val pm = context.packageManager
        for (raw in intents) {
            val intent = Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val canResolve = runCatching { intent.resolveActivity(pm) != null }.getOrDefault(false)
            if (!canResolve) continue
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return true
            }
        }
        return false
    }

    private fun systemProperty(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val method = cls.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String).orEmpty().trim()
    }.getOrDefault("")
}
