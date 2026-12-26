package btm.m.auraplayer.download

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import btm.m.auraplayer.data.CloudHttpClient
import btm.m.auraplayer.playback.StreamQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 下载队列执行器。
 *
 * 单个 WorkManager 任务负责整个队列：按 [DownloadPreferences.maxConcurrent] 并发，
 * 用 OkHttp Range 续传，把进度写回 [MusicDownloads]，并通过前台通知展示总进度。
 * 暂停/取消通过 [DownloadCoordinator] 的内存信号打断正在执行的 Call。
 */
class DownloadPumpWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // CoroutineWorker.onStopped 是 final 的，用 Job 完成回调打断阻塞中的 OkHttp Call。
        val cancellationHook = coroutineContext[Job]?.invokeOnCompletion { DownloadCoordinator.cancelAllCalls() }
        try {
            DownloadNotifications.ensureChannels(applicationContext)
            val preferences = DownloadPreferences(applicationContext)
            if (preferences.wifiOnly && DownloadCoordinator.isMetered(applicationContext)) {
                MusicDownloads.markWaitingNetwork(applicationContext)
                return@withContext Result.success()
            }
            MusicDownloads.clearWaitingNetwork(applicationContext)
            setForeground(foregroundInfo(activeCount = 0, speedBytesPerSecond = 0L, remainingBytes = 0L))
            try {
                pump()
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("AuraDownload", "download pump failed", e)
                Result.retry()
            }
        } finally {
            cancellationHook?.dispose()
        }
    }

    private suspend fun pump() = coroutineScope {
        val running = mutableMapOf<Long, Job>()
        var lastNotificationAt = 0L
        while (true) {
            running.entries.removeAll { it.value.isCompleted }
            val now = System.currentTimeMillis()
            // 每轮重新读取设置：同时下载数量、仅 Wi-Fi 开关修改后对正在运行的队列立即生效。
            val prefs = DownloadPreferences(applicationContext)
            val maxConcurrent = prefs.maxConcurrent.coerceAtLeast(1)
            val wifiBlocked = prefs.wifiOnly && DownloadCoordinator.isMetered(applicationContext)
            if (wifiBlocked) {
                MusicDownloads.markWaitingNetwork(applicationContext)
            } else {
                MusicDownloads.clearWaitingNetwork(applicationContext)
            }
            val activeJobs = running.values.count { it.isActive }
            if (activeJobs > maxConcurrent) {
                running.entries.filter { it.value.isActive }.drop(maxConcurrent).forEach { it.value.cancel() }
            }
            val tasks = MusicDownloads.downloadTasks(applicationContext)
            val queued = if (wifiBlocked) emptyList() else tasks.filter {
                // preparing 是刚入队、还没解析音源的任务，必须一起进队列，否则永远停在“正在解析音源”。
                (it.status == DOWNLOAD_STATUS_PREPARING || it.status == DOWNLOAD_STATUS_QUEUED) &&
                    it.nextAttemptAtMs <= now && !DownloadCoordinator.isPaused(it.id)
            }
            var scheduled = running.values.count { it.isActive }
            for (task in queued) {
                if (scheduled >= maxConcurrent) break
                if (running[task.id]?.isActive == true) continue
                running[task.id] = launch { runTask(task.id) }
                scheduled++
            }
            val pending = if (wifiBlocked) emptyList() else MusicDownloads.downloadTasks(applicationContext).filter {
                (it.status == DOWNLOAD_STATUS_PREPARING || it.status == DOWNLOAD_STATUS_QUEUED) &&
                    !DownloadCoordinator.isPaused(it.id)
            }
            val active = running.values.count { it.isActive }
            val speed = MusicDownloads.activeSpeed(applicationContext)
            val remaining = MusicDownloads.remainingBytes(applicationContext)
            val now2 = System.currentTimeMillis()
            if (now2 - lastNotificationAt >= NOTIFICATION_INTERVAL_MS) {
                lastNotificationAt = now2
                setForeground(foregroundInfo(active, speed, remaining))
            }
            if (running.isEmpty() && pending.isEmpty()) break
            val waitMs = if (pending.isEmpty()) {
                POLL_INTERVAL_MS
            } else {
                val next = pending.minOf { it.nextAttemptAtMs }.coerceAtLeast(now2)
                (next - now2).coerceIn(MIN_WAIT_MS, POLL_INTERVAL_MS)
            }
            delay(waitMs)
        }
    }

    private suspend fun runTask(id: Long) {
        val context = applicationContext
        while (true) {
            val info = MusicDownloads.record(context, id) ?: return
            if (DownloadCoordinator.isPaused(id) || DownloadCoordinator.isCancelled(id)) return
            if (DownloadPreferences(context).wifiOnly && DownloadCoordinator.isMetered(context)) {
                MusicDownloads.updateStatus(context, id, DOWNLOAD_STATUS_WAITING_NETWORK)
                return
            }
            try {
                val song = MusicDownloads.songFromRecord(info)
                val quality = StreamQuality.entries.firstOrNull { it.level == info.optString("quality") } ?: StreamQuality.HIGH
                if (info.optString("url").isBlank()) {
                    val source = MusicDownloads.resolveSource(context, song, quality)
                    if (DownloadCoordinator.isPaused(id) || DownloadCoordinator.isCancelled(id)) return
                    MusicDownloads.updateSource(context, id, source)
                }
                val current = MusicDownloads.record(context, id) ?: return
                val part = MusicDownloads.partFile(context, id)
                // 上次已经下完整、只是发布阶段失败（例如 MediaStore 约束或写标签出错），直接重试发布，不再重下。
                val partReusable = current.optBoolean("partReady") && part.isFile && part.length() > 0L
                if (!partReusable) {
                    MusicDownloads.markPartReady(context, id, false)
                    MusicDownloads.updateStatus(context, id, DOWNLOAD_STATUS_DOWNLOADING)
                    downloadToPart(context, id, current, part)
                    MusicDownloads.markPartReady(context, id, true)
                }
                // 下载结束到发布开始之间可能已被取消：取消后不再进入写标签和入库阶段。
                if (DownloadCoordinator.isCancelled(id) || MusicDownloads.record(context, id) == null) return
                MusicDownloads.updateStatus(context, id, DOWNLOAD_STATUS_CONVERTING)
                val latest = MusicDownloads.record(context, id) ?: current
                val published = MusicDownloads.publish(context, id, latest, part)
                part.delete()
                MusicDownloads.remove(context, id)
                if (!DownloadCoordinator.isCancelled(id)) {
                    DownloadNotifications.showCompleted(context, id, published.title, published.uri, published.mime)
                }
                return
            } catch (e: CancellationException) {
                when {
                    DownloadCoordinator.isPaused(id) -> MusicDownloads.updateStatus(context, id, DOWNLOAD_STATUS_PAUSED)
                    DownloadCoordinator.isCancelled(id) -> Unit
                    else -> MusicDownloads.updateStatus(context, id, DOWNLOAD_STATUS_QUEUED)
                }
                throw e
            } catch (e: EncryptedAudioException) {
                // 加密容器：丢掉文件、排除该源，能换到新源就接着下，换不到按最终失败提示用户。
                if (!MusicDownloads.switchSourceAfterEncrypted(context, id)) return
            } catch (e: WaitingNetworkException) {
                // 仅 Wi-Fi 开关在当前网络下不满足：保留已下载的部分，等待网络恢复后继续。
                MusicDownloads.updateStatus(context, id, DOWNLOAD_STATUS_WAITING_NETWORK)
                return
            } catch (e: Exception) {
                MusicDownloads.handleFailure(context, id, e)
                return
            }
        }
    }

    private suspend fun downloadToPart(context: Context, id: Long, info: JSONObject, part: File) {
        var url = info.optString("url")
        var headers = MusicDownloads.parseHeaders(info.optString("headers"))
        var existing = if (part.isFile) part.length() else 0L
        var reResolved = false
        var restarts = 0
        val prefs = DownloadPreferences(context)
        while (true) {
            val request = MusicDownloads.buildRequest(url, headers, existing)
            val call = CloudHttpClient.media.newCall(request)
            DownloadCoordinator.registerCall(id, call)
            try {
                call.execute().use { response ->
                    if (response.code == 416) {
                        // 只有本地 part 长度和服务端声明的总长度一致才算完成，否则重下，避免发布截断文件。
                        val total = response.header("Content-Range")
                            ?.substringAfterLast('/')
                            ?.trim()
                            ?.toLongOrNull()
                            ?: -1L
                        if (part.isFile && part.length() > 0L && total > 0L && part.length() == total) return
                        throw RestartFromZeroException()
                    }
                    if (response.code == 206) {
                        // 服务端返回的区间必须从本地 part 末尾开始，否则拼接会错位。
                        val start = response.header("Content-Range")
                            ?.substringAfter("bytes ", "")
                            ?.substringBefore('-')
                            ?.trim()
                            ?.toLongOrNull()
                        if (start != null && start != existing) throw RestartFromZeroException()
                    }
                    if (response.code == 401 || response.code == 403 ||
                        response.code == 404 || response.code == 410
                    ) {
                        throw ReResolveDownloadException()
                    }
                    if (response.code == 429 || response.code >= 500) {
                        throw IOException("HTTP ${response.code}")
                    }
                    if (response.code != 200 && response.code != 206) {
                        throw PermanentDownloadException("HTTP ${response.code}")
                    }
                    if (response.code == 200 && existing > 0L) {
                        if (!part.delete()) throw IOException("DOWNLOAD_PART_DELETE_FAILED")
                        existing = 0L
                    }
                    val contentLength = response.body?.contentLength() ?: -1L
                    val total = if (contentLength >= 0L) existing + contentLength else -1L
                    MusicDownloads.checkStorage(context, total)
                    val meter = DownloadSpeedMeter()
                    var written = existing
                    var lastPersist = System.currentTimeMillis()
                    FileOutputStream(part, existing > 0L).use { output ->
                        val input = response.body?.byteStream() ?: throw IOException("DOWNLOAD_EMPTY_BODY")
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (DownloadCoordinator.isPaused(id) || DownloadCoordinator.isCancelled(id)) {
                                throw CancellationException("download cancelled")
                            }
                            // 运行中打开“仅 Wi-Fi”且当前是蜂窝网络：立刻停下，等 Wi-Fi 恢复后按 Range 续传。
                            if (prefs.wifiOnly && DownloadCoordinator.isMetered(context)) {
                                throw WaitingNetworkException()
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastPersist >= PROGRESS_INTERVAL_MS) {
                                lastPersist = now
                                MusicDownloads.updateProgress(context, id, written, total, meter.update(written, now))
                            }
                        }
                    }
                    val finalTotal = if (total > 0L) total else written
                    MusicDownloads.updateProgress(context, id, written, finalTotal, 0L)
                    if (total > 0L && written != total) throw IOException("DOWNLOAD_INCOMPLETE")
                    return
                }
            } catch (e: ReResolveDownloadException) {
                if (reResolved) throw PermanentDownloadException("下载地址已过期，请重试")
                reResolved = true
                existing = 0L
                part.delete()
                val song = MusicDownloads.songFromRecord(info)
                val quality = StreamQuality.entries.firstOrNull { it.level == info.optString("quality") } ?: StreamQuality.HIGH
                val source = MusicDownloads.resolveSource(context, song, quality)
                MusicDownloads.updateSource(context, id, source)
                url = source.url
                headers = source.headers
            } catch (e: RestartFromZeroException) {
                restarts++
                if (restarts > 1) throw PermanentDownloadException("下载区间异常")
                if (part.exists() && !part.delete()) throw IOException("DOWNLOAD_PART_DELETE_FAILED")
                existing = 0L
            } finally {
                DownloadCoordinator.unregisterCall(id)
            }
        }
    }

    private class RestartFromZeroException : IOException("DOWNLOAD_RESTART_FROM_ZERO")

    private class WaitingNetworkException : IOException("DOWNLOAD_WAITING_NETWORK")

    private fun foregroundInfo(activeCount: Int, speedBytesPerSecond: Long, remainingBytes: Long): ForegroundInfo {
        val remainingSeconds = if (speedBytesPerSecond > 0L) remainingBytes / speedBytesPerSecond else 0L
        return ForegroundInfo(
            DownloadNotifications.SUMMARY_ID,
            DownloadNotifications.summary(
                applicationContext,
                activeCount,
                speedBytesPerSecond,
                remainingSeconds,
                paused = false,
            ),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_INTERVAL_MS = 800L
        const val NOTIFICATION_INTERVAL_MS = 1_000L
        const val POLL_INTERVAL_MS = 500L
        const val MIN_WAIT_MS = 100L
    }
}
