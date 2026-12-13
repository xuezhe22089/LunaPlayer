// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 状态栏歌词胶囊，参考 Melodia（https://github.com/ShuiGongYU/Melodia，GPL-3.0）
// 的 FluidCloudLyricNotifier 重写，仅沿用其通知构造思路：
// promoted ongoing notification + setShortCriticalText 把当前歌词提升为状态栏胶囊。
package btm.m.auraplayer.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import btm.m.auraplayer.MainActivity
import btm.m.auraplayer.R
import android.util.Log

/**
 * 发布/更新「状态栏歌词胶囊」通知。
 *
 * 系统层面有两个不保证：
 * 1. `setShortCriticalText` 的胶囊文案建议不超过 7 个字符，超出会被截断或整段不显示；
 * 2. promoted 只是「请求提升」，最终是否显示为胶囊由系统按状态栏空间决定。
 */
internal class SystemLyricNotifier(private val context: Context) {

    companion object {
        private const val TAG = "AuraSystemLyric"
        private const val NOTIFICATION_ID = 1003
        private const val CHANNEL_ID = "aura.status_bar_capsule"
        // 进程被杀后通知不会自动消失，用超时兜底
        private const val STALE_TIMEOUT_MS = 10 * 60 * 1000L
        private const val ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS =
            "android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"

        /** 胶囊需要 Android 16（BAKLAVA）及以上。 */
        @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

        fun canPostPromoted(context: Context): Boolean {
            if (!isSupported()) return false
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return manager.canPostPromotedNotifications()
        }

        fun buildManagePromotedIntent(context: Context): Intent? {
            if (!isSupported()) return null
            return Intent(ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    private val notificationManager = context.getSystemService(NotificationManager::class.java)
    private var lastPostedKey: String? = null

    private val contentIntent: PendingIntent by lazy {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        PendingIntent.getActivity(context, NOTIFICATION_ID, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * 发布胶囊通知。
     *
     * [lyric] 为 null 表示「歌名与作者」形态（开关关闭、暂停、无歌词、停止时都走这里）；
     * 非 null 时才把歌词放到原本显示歌名与作者的位置。
     */
    fun show(title: String, artist: String, lyric: String?, translation: String?) {
        if (!isSupported()) return
        // 没有「实时更新」授权时，系统不会把通知提升为胶囊；
        // 这时宁可不发，也不要留一条只会占通知栏的常驻通知。
        if (!canPostPromoted(context)) {
            dismiss()
            return
        }
        val songLine = songLine(title, artist)
        val capsuleText = lyric?.takeIf { it.isNotBlank() } ?: songLine
        if (capsuleText.isBlank()) return
        val key = "$title\u0000$artist\u0000${lyric.orEmpty()}\u0000${translation.orEmpty()}"
        if (key == lastPostedKey) return
        try {
            ensureChannel()
            notificationManager?.notify(
                NOTIFICATION_ID,
                buildNotification(songLine, capsuleText, lyric, translation),
            )
            lastPostedKey = key
        } catch (e: SecurityException) {
            Log.w(TAG, "发布状态栏歌词失败，可能缺少通知权限", e)
        } catch (e: Exception) {
            Log.w(TAG, "发布状态栏歌词失败", e)
        }
    }

    private fun songLine(title: String, artist: String): String = when {
        title.isBlank() -> artist
        artist.isBlank() -> title
        else -> "$title · $artist"
    }

    fun dismiss() {
        if (lastPostedKey == null) return
        lastPostedKey = null
        runCatching { notificationManager?.cancel(NOTIFICATION_ID) }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildNotification(
        songLine: String,
        capsuleText: String,
        lyric: String?,
        translation: String?,
    ): Notification {
        val isLyric = lyric != null
        val bodyText = if (isLyric) translation?.takeIf { it.isNotBlank() } ?: songLine else songLine
        val extras = Bundle().apply { putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true) }
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_aura)
            .setContentTitle(capsuleText)
            .setContentText(bodyText)
            .setSubText(songLine)
            .setStyle(Notification.BigTextStyle().bigText(bodyText))
            .setShortCriticalText(capsuleText)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setTimeoutAfter(STALE_TIMEOUT_MS)
            .addExtras(extras)
            .build()
    }

    private fun ensureChannel() {
        val manager = notificationManager ?: return
        val name = "状态栏歌词"
        val description = "在状态栏胶囊中显示当前播放的歌词"
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) {
            if (existing.name != name || existing.description != description) {
                existing.name = name
                existing.description = description
                manager.createNotificationChannel(existing)
            }
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW).apply {
                this.description = description
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }
}
