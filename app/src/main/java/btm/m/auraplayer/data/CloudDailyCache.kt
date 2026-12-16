package btm.m.auraplayer.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「今日推荐」的本地快照。
 *
 * 只保留最近一次成功拉取的结果：每次写入都会整条覆盖同一个 key，
 * 因此不会堆积多份历史缓存。快照带 userId，换账号后旧数据不会被读出来。
 */
class CloudDailyCache(context: Context) {
    private val prefs = context.getSharedPreferences("aura.daily_cache", Context.MODE_PRIVATE)

    fun load(userId: Long): List<Song> {
        if (userId <= 0L) return emptyList()
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val root = JSONObject(raw)
            if (root.optLong("userId") != userId) return emptyList()
            val rows = root.optJSONArray("songs") ?: return emptyList()
            buildList {
                for (index in 0 until rows.length()) {
                    rows.optJSONObject(index)?.let { add(decodeSongRef(it)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(userId: Long, songs: List<Song>) {
        if (userId <= 0L || songs.isEmpty()) return
        val payload = JSONObject()
            .put("userId", userId)
            .put("savedAt", System.currentTimeMillis())
            .put("songs", JSONArray().apply { songs.forEach { put(it.encodeRef()) } })
        prefs.edit().putString(KEY, payload.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "daily_snapshot"
    }
}