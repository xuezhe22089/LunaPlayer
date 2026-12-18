package btm.m.auraplayer.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import btm.m.auraplayer.MainActivity
import btm.m.auraplayer.R
import btm.m.auraplayer.ui.tr
import java.util.Locale

/** 下载通知：一条队列总览 + 每首歌完成/失败通知。 */
internal object DownloadNotifications {
    const val SUMMARY_ID = 9100
    const val CHANNEL_PROGRESS = "music-downloads-progress"
    const val CHANNEL_DONE = "music-downloads"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, tr("downloads", "音乐下载"), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, tr("downloads", "音乐下载"), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun summary(
        context: Context,
        activeCount: Int,
        speedBytesPerSecond: Long,
        remainingSeconds: Long,
        paused: Boolean,
    ): Notification {
        ensureChannels(context)
        val title = if (paused) {
            tr("download_paused_count", "已暂停 %d 个下载").format(activeCount)
        } else {
            tr("download_active_count", "正在下载 %d 首").format(activeCount)
        }
        val speed = if (speedBytesPerSecond > 0L) {
            Formatter.formatFileSize(context, speedBytesPerSecond) + "/s"
        } else {
            ""
        }
        val eta = if (remainingSeconds > 0L) {
            tr("download_eta", "剩余 %s").format(formatDuration(remainingSeconds))
        } else {
            ""
        }
        val text = listOf(speed, eta).filter { it.isNotBlank() }.joinToString(" · ")
            .ifBlank { tr("download_preparing", "准备下载…") }
        val toggleAction = if (paused) {
            DownloadActionReceiver.ACTION_RESUME_ALL to tr("resume_all", "全部继续")
        } else {
            DownloadActionReceiver.ACTION_PAUSE_ALL to tr("pause_all", "全部暂停")
        }
        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_aura)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openDownloads(context))
            .addAction(0, toggleAction.second, broadcast(context, toggleAction.first, requestCode = 2))
            .addAction(
                0,
                tr("cancel_all", "全部取消"),
                broadcast(context, DownloadActionReceiver.ACTION_CANCEL_ALL, requestCode = 3),
            )
            .build()
    }

    fun showCompleted(context: Context, id: Long, title: String, uri: Uri, mime: String) {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            context,
            notificationId(id),
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_aura)
            .setContentTitle(title)
            .setContentText(tr("download_complete", "下载完成，已保存到音乐库"))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(notificationId(id), notification) }
    }

    fun showFailed(context: Context, id: Long, title: String, error: String) {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_aura)
            .setContentTitle(title)
            .setContentText(error.ifBlank { tr("download_failed", "下载失败") })
            .setAutoCancel(true)
            .setContentIntent(openDownloads(context))
            .build()
        runCatching { manager.notify(notificationId(id), notification) }
    }

    fun cancelSummary(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.cancel(SUMMARY_ID) }
    }

    fun formatDuration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val secs = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, secs)
        }
    }

    fun notificationId(id: Long): Int = ((id % 1_000_000_000L).toInt()).coerceAtLeast(1)

    private fun openDownloads(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        1,
        Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_DOWNLOAD_MANAGER)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, DownloadActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
