package btm.m.auraplayer.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 波点「今日精选」的本地快照。
 *
 * 只保留最近一次成功拉取的 featured 与 singles：每次写入都整条覆盖同一个 key，
 * 不会堆积多份历史。快照带 uid，换账号后旧数据不会被读出来。
 * 推荐歌单分组（groups）体积大且属于导航内容，不落盘。
 */
class BodianDiscoverCache(context: Context) {
    private val prefs = context.getSharedPreferences("aura.bodian_cache", Context.MODE_PRIVATE)

    fun load(userId: Long): BodianApi.BodianDiscover? {
        if (userId <= 0L) return null
        val raw = prefs.getString(KEY, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            if (root.optLong("userId") != userId) return null
            val featuredRows = root.optJSONArray("featured") ?: JSONArray()
            val featured = buildList {
                for (index in 0 until featuredRows.length()) {
                    val row = featuredRows.optJSONObject(index) ?: continue
                    val songs = decodeSongs(row.optJSONArray("songs"))
                    if (songs.isEmpty()) continue
                    add(
                        BodianApi.BodianFeatured(
                            index = row.optInt("index"),
                            title = row.optString("title"),
                            subtitle = row.optString("subtitle"),
                            songs = songs,
                        ),
                    )
                }
            }
            val singles = decodeSongs(root.optJSONArray("singles"))
            if (featured.isEmpty() && singles.isEmpty()) {
                null
            } else {
                BodianApi.BodianDiscover(featured, emptyList<Pair<String, List<CloudPlaylist>>>(), singles)
            }
        }.getOrNull()
    }

    fun save(userId: Long, discover: BodianApi.BodianDiscover) {
        if (userId <= 0L || discover.isEmpty) return
        val payload = JSONObject()
            .put("userId", userId)
            .put("savedAt", System.currentTimeMillis())
            .put(
                "featured",
                JSONArray().apply {
                    discover.featured.forEach { item ->
                        put(
                            JSONObject()
                                .put("index", item.index)
                                .put("title", item.title)
                                .put("subtitle", item.subtitle)
                                .put("songs", encodeSongs(item.songs)),
                        )
                    }
                },
            )
            .put("singles", encodeSongs(discover.singles))
        prefs.edit().putString(KEY, payload.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun encodeSongs(songs: List<Song>): JSONArray = JSONArray().apply {
        songs.forEach { put(it.encodeRef()) }
    }

    private fun decodeSongs(rows: JSONArray?): List<Song> {
        if (rows == null) return emptyList()
        return buildList {
            for (index in 0 until rows.length()) {
                rows.optJSONObject(index)?.let { add(decodeSongRef(it)) }
            }
        }
    }

    private companion object {
        const val KEY = "bodian_discover_snapshot"
    }
}