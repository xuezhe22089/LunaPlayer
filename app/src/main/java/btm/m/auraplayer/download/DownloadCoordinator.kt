package btm.m.auraplayer.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import btm.m.auraplayer.data.NetworkTrafficPolicy
import okhttp3.Call
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 下载队列的进程内协调器。
 *
 * 真正的下载由 [DownloadPumpWorker] 串成一条队列执行，这里只保存跨协程的取消/暂停信号、
 * 正在执行的 OkHttp Call，以及 WorkManager 的唤醒逻辑。进程被杀后内存状态清空，
 * [MusicDownloads.resumePending] 会按持久化记录重新排程。
 */
internal object DownloadCoordinator {
    const val PUMP_WORK_NAME = "music-download-pump"

    private val activeCalls = ConcurrentHashMap<Long, Call>()
    private val pausedIds: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    private val cancelledIds: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun isPaused(id: Long): Boolean = pausedIds.contains(id)
    fun markPaused(id: Long) { pausedIds.add(id) }
    fun clearPaused(id: Long) { pausedIds.remove(id) }

    fun isCancelled(id: Long): Boolean = cancelledIds.contains(id)
    fun markCancelled(id: Long) { cancelledIds.add(id) }
    fun clearCancelled(id: Long) { cancelledIds.remove(id) }

    fun registerCall(id: Long, call: Call) { activeCalls[id] = call }
    fun unregisterCall(id: Long) { activeCalls.remove(id) }

    fun cancelCall(id: Long) {
        activeCalls.remove(id)?.let { runCatching { it.cancel() } }
    }

    fun cancelAllCalls() {
        activeCalls.values.toList().forEach { runCatching { it.cancel() } }
        activeCalls.clear()
    }

    fun isMetered(context: Context): Boolean = NetworkTrafficPolicy.isMetered(context)

    /** 确保队列 worker 在跑；已有实例时 KEEP 不会重复启动。 */
    fun ensurePump(context: Context) {
        val app = context.applicationContext
        ensureNetworkCallback(app)
        val wifiOnly = DownloadPreferences(app).wifiOnly
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadPumpWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag(PUMP_WORK_NAME)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(PUMP_WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** 网络恢复或切到 Wi-Fi 时重新唤醒队列；只注册一次。 */
    fun ensureNetworkCallback(context: Context) {
        if (networkCallback != null) return
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                ensurePump(context)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    ensurePump(context)
                }
            }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        networkCallback = callback
    }
}
