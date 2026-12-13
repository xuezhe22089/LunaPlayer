// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 把「状态歌词胶囊」合并进 Media3 的播放通知：开关打开时不再单独发一条胶囊通知，
// 而是直接给系统媒体通知加上 promoted ongoing 与 shortCriticalText，
// 保留了原本的封面、标题和三键控制，避免出现两个推送部件。
package btm.m.auraplayer.playback

import android.app.Notification
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList

/**
 * 委托给 Media3 默认通知实现，只在「合并胶囊」开启且系统允许实时更新时，
 * 用 [Notification.Builder.recoverBuilder] 在原通知上补 promoted 标记和胶囊文案。
 * 这样播放控制的布局与开关关闭时完全一致，不会变成另一种通知卡片。
 */
@OptIn(UnstableApi::class)
internal class CapsuleMediaNotificationProvider(
    private val context: Context,
    private val chipText: () -> String?,
    private val mergeEnabled: () -> Boolean,
) : MediaNotification.Provider {

    private val delegate = DefaultMediaNotificationProvider(context)

    override fun createNotification(
        session: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        callback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        val base = delegate.createNotification(session, mediaButtons, actionFactory, callback)
        if (!mergeEnabled()) return base
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return base
        if (!SystemLyricNotifier.canPostPromoted(context)) return base
        val text = chipText()?.trim()?.takeIf { it.isNotEmpty() } ?: return base
        return runCatching {
            val builder = Notification.Builder.recoverBuilder(context, base.notification)
            // 展开态（灵动岛大卡片）的标题位置显示歌词，收起态胶囊同样用这段文案。
            builder.setContentTitle(text)
            builder.setShortCriticalText(text)
            val extras = Bundle(base.notification.extras).apply {
                putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
            }
            builder.addExtras(extras)
            MediaNotification(base.notificationId, builder.build())
        }.getOrElse { base }
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        args: Bundle,
    ): Boolean = delegate.handleCustomCommand(session, action, args)
}
