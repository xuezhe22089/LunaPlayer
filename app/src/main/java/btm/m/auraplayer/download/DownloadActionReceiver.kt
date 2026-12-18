package btm.m.auraplayer.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 下载通知上的操作按钮。 */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_PAUSE_ALL -> MusicDownloads.pauseAll(context)
                    ACTION_RESUME_ALL -> MusicDownloads.resumeAll(context)
                    ACTION_CANCEL_ALL -> MusicDownloads.cancelAll(context)
                    ACTION_PAUSE -> if (id > 0L) MusicDownloads.pause(context, id)
                    ACTION_RESUME -> if (id > 0L) MusicDownloads.resume(context, id)
                    ACTION_CANCEL -> if (id > 0L) MusicDownloads.cancel(context, id)
                    ACTION_RETRY -> if (id > 0L) MusicDownloads.retry(context, id)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_DOWNLOAD_ID = "downloadId"

        const val ACTION_PAUSE_ALL = "btm.m.auraplayer.download.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "btm.m.auraplayer.download.RESUME_ALL"
        const val ACTION_CANCEL_ALL = "btm.m.auraplayer.download.CANCEL_ALL"
        const val ACTION_PAUSE = "btm.m.auraplayer.download.PAUSE"
        const val ACTION_RESUME = "btm.m.auraplayer.download.RESUME"
        const val ACTION_CANCEL = "btm.m.auraplayer.download.CANCEL"
        const val ACTION_RETRY = "btm.m.auraplayer.download.RETRY"
    }
}
