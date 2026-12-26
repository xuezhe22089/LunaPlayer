package btm.m.auraplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.playback.SleepTimerEnd
import btm.m.auraplayer.ui.MochiSheetListRow
import btm.m.auraplayer.ui.tr
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val SleepMinuteOptions = listOf(5, 10, 15, 30, 45, 60, 90, 120)

internal fun sleepTimerCountdown(ms: Long): String =
    "${(ms + 999) / 60_000}:${((ms + 999) / 1000 % 60).toString().padStart(2, '0')}"

/** 三点菜单里定时关闭一行的摘要。 */
internal fun sleepTimerSummary(model: AuraViewModel): String {
    val end = model.sleepTimerEnd
    val running = model.sleepRemaining > 0
    if (end == SleepTimerEnd.TRACK && running) {
        return tr("sleep_timer_remaining", "还剩 ") + sleepTimerCountdown(model.sleepRemaining) +
            " · " + tr("sleep_timer_track_end", "播完整曲后停止")
    }
    return when (end) {
        SleepTimerEnd.TRACK -> tr("sleep_timer_track_end", "播完整曲后停止")
        SleepTimerEnd.ALBUM -> tr("sleep_timer_album_end", "当前专辑播完")
        SleepTimerEnd.QUEUE -> tr("sleep_timer_queue_end", "当前队列播完")
        null -> if (running) tr("sleep_timer_remaining", "还剩 ") + sleepTimerCountdown(model.sleepRemaining) else tr("timer_off", "未开启")
    }
}

@Composable
internal fun SleepTimerPage(
    model: AuraViewModel,
    expressive: PlayerExpressiveColors?,
    onBack: () -> Unit,
) {
    val end = model.sleepTimerEnd
    val running = model.sleepRemaining > 0
    val pendingTrack = end == SleepTimerEnd.TRACK && model.sleepTimerPendingTrack
    val active = end != null || running
    val foreground = sheetForeground()
    val secondary = foreground.copy(alpha = .68f)
    val accent = MiuixTheme.colorScheme.primary

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (active) {
            SheetActionCard(expressive) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        tr("sleep_timer_active", "定时关闭中"),
                        style = MiuixTheme.textStyles.body2,
                        color = secondary,
                    )
                    Text(
                        when (end) {
                            SleepTimerEnd.TRACK -> tr("sleep_timer_track_active", "播完整曲后停止")
                            SleepTimerEnd.ALBUM -> tr("sleep_timer_album_active", "当前专辑播完后停止")
                            SleepTimerEnd.QUEUE -> tr("sleep_timer_queue_active", "当前队列播完后停止")
                            null -> "${model.playbackPreferences.sleepMinutes} " + tr("sleep_timer_minutes_after", "分钟后停止")
                        },
                        style = MiuixTheme.textStyles.title3,
                        color = foreground,
                    )
                    val remaining = when {
                        pendingTrack -> tr("sleep_timer_track_pending", "倒计时结束后生效，还剩 ") +
                            sleepTimerCountdown(model.sleepRemaining)
                        end == SleepTimerEnd.TRACK -> {
                            val left = model.duration - model.position
                            if (left > 0) tr("sleep_timer_track_remaining", "当前曲目还剩 ") + sleepTimerCountdown(left)
                            else tr("sleep_timer_track_summary", "当前歌曲播放完毕后自动暂停")
                        }
                        end == SleepTimerEnd.ALBUM -> tr("sleep_timer_album_summary", "同专辑歌曲播放完毕后自动暂停")
                        end == SleepTimerEnd.QUEUE -> tr("sleep_timer_queue_summary", "整个播放队列播完后自动暂停")
                        else -> tr("sleep_timer_remaining", "还剩 ") + sleepTimerCountdown(model.sleepRemaining)
                    }
                    Text(
                        remaining,
                        style = MiuixTheme.textStyles.body2,
                        color = accent,
                    )
                }
                SheetActionRow(
                    icon = MiuixIcons.Symbol.Timer.toImageVector(),
                    title = tr("cancel_timer", "取消定时关闭"),
                    destructive = true,
                    expressive = expressive,
                    onClick = { model.setSleepTimer(0) },
                )
            }
        }

        SheetActionCard(expressive) {
            Text(
                tr("sleep_timer_group_end", "播完就停"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MiuixTheme.textStyles.title3,
                color = foreground,
            )
            SleepChoiceRow(
                title = tr("sleep_timer_track_end", "播完整曲后停止"),
                summary = if (pendingTrack) tr("sleep_timer_track_pending_summary", "倒计时结束后生效，当前曲播完自动暂停")
                else tr("sleep_timer_track_summary", "当前歌曲播放完毕后自动暂停"),
                selected = end == SleepTimerEnd.TRACK,
                onClick = { model.setSleepTimerEnd(SleepTimerEnd.TRACK) },
            )
            SleepChoiceRow(
                title = tr("sleep_timer_album_end_full", "当前专辑播完"),
                summary = tr("sleep_timer_album_summary", "同专辑歌曲播放完毕后自动暂停"),
                selected = end == SleepTimerEnd.ALBUM,
                onClick = { model.setSleepTimerEnd(SleepTimerEnd.ALBUM) },
            )
            SleepChoiceRow(
                title = tr("sleep_timer_queue_end_full", "当前队列播完"),
                summary = tr("sleep_timer_queue_summary", "整个播放队列播完后自动暂停"),
                selected = end == SleepTimerEnd.QUEUE,
                onClick = { model.setSleepTimerEnd(SleepTimerEnd.QUEUE) },
            )
        }

        SheetActionCard(expressive) {
            Text(
                tr("sleep_timer_group_duration", "定时时长"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MiuixTheme.textStyles.title3,
                color = foreground,
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SleepMinuteOptions.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { minutes ->
                            SleepMinuteChip(
                                text = "$minutes ${tr("minutes", "分钟")}",
                                selected = running && model.playbackPreferences.sleepMinutes == minutes,
                                modifier = Modifier.weight(1f),
                                onClick = { model.setSleepTimer(minutes) },
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        MochiSheetListRow(
            title = tr("back_to_previous", "返回上一级"),
            chevron = false,
            onClick = onBack,
        )
    }
}

@Composable
private fun SleepChoiceRow(
    title: String,
    summary: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    MochiSheetListRow(
        title = title,
        subtitle = summary,
        checked = selected,
        chevron = false,
        onClick = onClick,
    )
}

@Composable
private fun SleepMinuteChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val foreground = sheetForeground()
    val primary = MiuixTheme.colorScheme.primary
    val onPrimary = MiuixTheme.colorScheme.onPrimary
    val lightSurface = MiuixTheme.colorScheme.surface.luminance() > .5f
    val background = if (selected) primary else foreground.copy(alpha = if (lightSurface) .08f else .12f)
    val contentColor = if (selected) onPrimary else foreground
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MiuixTheme.textStyles.body2,
            color = contentColor,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}