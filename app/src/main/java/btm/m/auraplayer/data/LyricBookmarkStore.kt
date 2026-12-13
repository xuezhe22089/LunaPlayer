// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import btm.m.auraplayer.lyrics.LyricLine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class BookmarkedLyricLine(
    val text: String,
    val translation: String? = null,
    val roma: String? = null,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
) {
    fun toLyricLine(): LyricLine = LyricLine(
        text,
        translation,
        roma,
        startMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        endMs.coerceAtLeast(startMs).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        false,
        null,
        null,
        null,
    )
}

data class LyricBookmarkFolder(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

data class LyricBookmark(
    val id: String = UUID.randomUUID().toString(),
    val songKey: String,
    val songId: Long = 0L,
    val songTitle: String = "",
    val songArtist: String = "",
    val songAlbum: String = "",
    val songAlbumId: Long = 0L,
    val songArtistId: Long = 0L,
    val songDuration: Long = 0L,
    val songUri: String = "",
    val songArtwork: String = "",
    val songCloud: Boolean = false,
    val songProvider: String = "",
    val songAlbumRemoteId: String = "",
    val startTimeMs: Long = 0L,
    val endTimeMs: Long = 0L,
    val lines: List<BookmarkedLyricLine> = emptyList(),
    val note: String = "",
    val pinned: Boolean = false,
    val cardColor: String = LyricBookmarkColor.DEFAULT.id,
    val cardStyle: String = LyricBookmarkStyle.DEFAULT.id,
    val folderIds: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
) {
    val signature: String
        get() = buildLyricBookmarkSignature(songKey, lines)

    fun toSong(): Song = Song(
        id = songId,
        title = songTitle,
        artist = songArtist,
        album = songAlbum,
        albumId = songAlbumId,
        artistId = songArtistId,
        duration = songDuration,
        uri = songUri,
        artwork = songArtwork,
        cloud = songCloud,
        provider = songProvider,
        albumRemoteId = songAlbumRemoteId,
    )

    fun toLyricLines(): List<LyricLine> = lines.map { it.toLyricLine() }

    fun matchesSelection(targetSongKey: String, selectedLines: List<LyricLine>): Boolean {
        if (targetSongKey.isBlank() || selectedLines.isEmpty()) return false
        return signature == buildLyricSelectionSignature(targetSongKey, selectedLines)
    }

    fun formatAsPlainText(
        includeTranslation: Boolean = true,
        includePronunciation: Boolean = false,
        includeAttribution: Boolean = true,
        includeNote: Boolean = false,
    ): String {
        val blocks = lines.mapNotNull { line ->
            val parts = buildList {
                line.text.trim().takeIf { it.isNotEmpty() }?.let(::add)
                if (includePronunciation) line.roma?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                if (includeTranslation) line.translation?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            }
            parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
        }
        val separator = if (blocks.any { '\n' in it }) "\n\n" else "\n"
        val body = blocks.joinToString(separator)
        if (body.isBlank()) return ""
        return buildString {
            append(body)
            if (includeAttribution && (songTitle.isNotBlank() || songArtist.isNotBlank())) {
                append("\n—— ")
                if (songTitle.isNotBlank()) append("《").append(songTitle).append("》")
                if (songArtist.isNotBlank()) {
                    if (songTitle.isNotBlank()) append(" ")
                    append(songArtist)
                }
            }
            if (includeNote && note.isNotBlank()) {
                append("\n# ").append(note.trim())
            }
        }
    }
}

enum class LyricBookmarkSort {
    NEWEST,
    OLDEST,
    SONG,
    ARTIST,
}

enum class LyricBookmarkColor(val id: String, val seedArgb: Long?) {
    DEFAULT("default", null),
    COVER("cover", null),
    SKY("sky", 0xFF5B8DEF),
    WISTERIA("wisteria", 0xFF8B6FD6),
    AMBER("amber", 0xFFD4923A),
    ROSE("rose", 0xFFCC6B8E),
    SAGE("sage", 0xFF5D9B74),
    TEAL("teal", 0xFF3E9BA8),
    APRICOT("apricot", 0xFFD97B59),
    INDIGO("indigo", 0xFF5668B8),
    INK("ink", 0xFF6B7682);

    companion object {
        fun fromId(id: String?): LyricBookmarkColor =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

enum class LyricBookmarkStyle(val id: String) {
    DEFAULT("default"),
    VINYL("vinyl"),
    POSTCARD("postcard"),
    STATIONERY("stationery"),
    AURA_GLOW("aura_glow"),
    MAGAZINE("magazine"),
    CASSETTE("cassette"),
    POLAROID("polaroid");

    companion object {
        fun fromId(id: String?): LyricBookmarkStyle =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

internal fun buildLyricBookmarkSignature(songKey: String, lines: List<BookmarkedLyricLine>): String =
    buildString {
        append(songKey)
        lines.forEach { line ->
            append('\u001F')
            append(line.startMs)
            append('|')
            append(line.text.trim())
        }
    }

internal fun buildLyricSelectionSignature(songKey: String, lines: List<LyricLine>): String =
    buildString {
        append(songKey)
        lines.forEach { line ->
            append('\u001F')
            append(line.start.toLong())
            append('|')
            append(line.text.trim())
        }
    }

class LyricBookmarkStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)
    private val cache = mutableListOf<LyricBookmark>()
    private val folderCache = mutableListOf<LyricBookmarkFolder>()
    private var loaded = false

    var revision by mutableIntStateOf(0)
        private set

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        cache.clear()
        folderCache.clear()
        if (file.exists()) {
            runCatching {
                val decoded = decodePayload(file.readText(Charsets.UTF_8))
                cache.addAll(decoded.items)
                folderCache.addAll(decoded.folders)
            }
        }
    }

    @Synchronized
    private fun persistLocked() {
        runCatching {
            val encoded = encodePayload(cache, folderCache)
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val temp = File(parent, "$FILE_NAME.tmp")
            temp.writeText(encoded, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(encoded, Charsets.UTF_8)
                temp.delete()
            }
        }
        revision++
    }

    @Synchronized
    fun all(): List<LyricBookmark> {
        ensureLoaded()
        return cache.sortedWith(
            compareByDescending<LyricBookmark> { it.pinned }
                .thenByDescending { it.createdAt },
        )
    }

    @Synchronized
    fun count(): Int {
        ensureLoaded()
        return cache.size
    }

    @Synchronized
    fun findMatching(songKey: String, selectedLines: List<LyricLine>): LyricBookmark? {
        if (songKey.isBlank() || selectedLines.isEmpty()) return null
        ensureLoaded()
        val sig = buildLyricSelectionSignature(songKey, selectedLines)
        return cache.firstOrNull { it.signature == sig }
    }

    @Synchronized
    fun add(song: Song, selectedLines: List<LyricLine>, note: String = ""): LyricBookmark? {
        val validLines = selectedLines.filter { it.text.isNotBlank() }
        if (validLines.isEmpty()) return null
        ensureLoaded()
        val sig = buildLyricSelectionSignature(song.key, validLines)
        cache.firstOrNull { it.signature == sig }?.let { return it }
        val now = System.currentTimeMillis()
        val bookmarkedLines = validLines.map { line ->
            BookmarkedLyricLine(
                text = line.text.trim(),
                translation = line.translation?.trim()?.takeIf { it.isNotEmpty() },
                roma = line.roma?.trim()?.takeIf { it.isNotEmpty() },
                startMs = line.start.toLong().coerceAtLeast(0L),
                endMs = line.end.toLong().coerceAtLeast(line.start.toLong().coerceAtLeast(0L)),
            )
        }
        val entry = LyricBookmark(
            id = UUID.randomUUID().toString(),
            songKey = song.key,
            songId = song.id,
            songTitle = song.title,
            songArtist = song.artist,
            songAlbum = song.album,
            songAlbumId = song.albumId,
            songArtistId = song.artistId,
            songDuration = song.duration,
            songUri = song.uri,
            songArtwork = song.artwork,
            songCloud = song.cloud,
            songProvider = song.provider,
            songAlbumRemoteId = song.albumRemoteId,
            startTimeMs = bookmarkedLines.first().startMs,
            endTimeMs = bookmarkedLines.last().endMs,
            lines = bookmarkedLines,
            note = note.trim(),
            pinned = false,
            createdAt = now,
            updatedAt = now,
        )
        cache.add(0, entry)
        persistLocked()
        return entry
    }

    @Synchronized
    fun toggle(song: Song, selectedLines: List<LyricLine>): Boolean {
        val validLines = selectedLines.filter { it.text.isNotBlank() }
        if (validLines.isEmpty()) return false
        ensureLoaded()
        val sig = buildLyricSelectionSignature(song.key, validLines)
        val existingIdx = cache.indexOfFirst { it.signature == sig }
        return if (existingIdx >= 0) {
            cache.removeAt(existingIdx)
            persistLocked()
            false
        } else {
            add(song, validLines) != null
        }
    }

    @Synchronized
    fun remove(id: String): Boolean {
        ensureLoaded()
        val removed = cache.removeAll { it.id == id }
        if (removed) persistLocked()
        return removed
    }

    @Synchronized
    fun removeAll(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        ensureLoaded()
        val before = cache.size
        cache.removeAll { it.id in ids }
        val removed = before - cache.size
        if (removed > 0) persistLocked()
        return removed
    }

    @Synchronized
    fun updateNote(id: String, note: String): Boolean {
        ensureLoaded()
        val idx = cache.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val current = cache[idx]
        val trimmed = note.trim()
        if (current.note == trimmed) return true
        cache[idx] = current.copy(note = trimmed, updatedAt = System.currentTimeMillis())
        persistLocked()
        return true
    }

    @Synchronized
    fun updateAppearance(id: String, cardColor: String? = null, cardStyle: String? = null): Boolean {
        ensureLoaded()
        val idx = cache.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val current = cache[idx]
        val nextColor = cardColor ?: current.cardColor
        val nextStyle = cardStyle ?: current.cardStyle
        if (current.cardColor == nextColor && current.cardStyle == nextStyle) return true
        cache[idx] = current.copy(
            cardColor = nextColor,
            cardStyle = nextStyle,
            updatedAt = System.currentTimeMillis(),
        )
        persistLocked()
        return true
    }

    @Synchronized
    fun togglePinned(id: String): Boolean? {
        ensureLoaded()
        val idx = cache.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val next = !cache[idx].pinned
        cache[idx] = cache[idx].copy(pinned = next, updatedAt = System.currentTimeMillis())
        persistLocked()
        return next
    }

    @Synchronized
    fun setPinned(ids: Set<String>, pinned: Boolean): Int {
        if (ids.isEmpty()) return 0
        ensureLoaded()
        var changed = 0
        val now = System.currentTimeMillis()
        for (i in cache.indices) {
            val item = cache[i]
            if (item.id in ids && item.pinned != pinned) {
                cache[i] = item.copy(pinned = pinned, updatedAt = now)
                changed++
            }
        }
        if (changed > 0) persistLocked()
        return changed
    }

    @Synchronized
    fun folders(): List<LyricBookmarkFolder> {
        ensureLoaded()
        return folderCache.toList()
    }

    @Synchronized
    fun createFolder(name: String, initialBookmarkId: String? = null): LyricBookmarkFolder? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        ensureLoaded()
        val existing = folderCache.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        val folder = if (existing != null) {
            existing
        } else {
            val created = LyricBookmarkFolder(
                id = UUID.randomUUID().toString(),
                name = trimmed,
                createdAt = System.currentTimeMillis(),
            )
            folderCache.add(created)
            created
        }
        var changed = existing == null
        if (!initialBookmarkId.isNullOrBlank()) {
            val idx = cache.indexOfFirst { it.id == initialBookmarkId }
            if (idx >= 0 && folder.id !in cache[idx].folderIds) {
                cache[idx] = cache[idx].copy(
                    folderIds = cache[idx].folderIds + folder.id,
                    updatedAt = System.currentTimeMillis(),
                )
                changed = true
            }
        }
        if (changed) persistLocked()
        return folder
    }

    @Synchronized
    fun renameFolder(folderId: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        ensureLoaded()
        val idx = folderCache.indexOfFirst { it.id == folderId }
        if (idx < 0) return false
        if (folderCache.any { it.id != folderId && it.name.equals(trimmed, ignoreCase = true) }) return false
        if (folderCache[idx].name == trimmed) return true
        folderCache[idx] = folderCache[idx].copy(name = trimmed)
        persistLocked()
        return true
    }

    @Synchronized
    fun deleteFolder(folderId: String): Boolean {
        ensureLoaded()
        val removed = folderCache.removeAll { it.id == folderId }
        if (!removed) return false
        val now = System.currentTimeMillis()
        for (i in cache.indices) {
            val item = cache[i]
            if (folderId in item.folderIds) {
                cache[i] = item.copy(
                    folderIds = item.folderIds.filterNot { it == folderId },
                    updatedAt = now,
                )
            }
        }
        persistLocked()
        return true
    }

    @Synchronized
    fun toggleBookmarkInFolder(bookmarkId: String, folderId: String): Boolean? {
        ensureLoaded()
        if (folderCache.none { it.id == folderId }) return null
        val idx = cache.indexOfFirst { it.id == bookmarkId }
        if (idx < 0) return null
        val item = cache[idx]
        val added = folderId !in item.folderIds
        val nextFolders = if (added) item.folderIds + folderId else item.folderIds.filterNot { it == folderId }
        cache[idx] = item.copy(folderIds = nextFolders, updatedAt = System.currentTimeMillis())
        persistLocked()
        return added
    }

    @Synchronized
    fun exportJson(): String {
        ensureLoaded()
        return encodePayload(cache, folderCache)
    }

    @Synchronized
    fun importJson(raw: String): Int {
        val payload = decodePayload(raw)
        if (payload.items.isEmpty() && payload.folders.isEmpty()) return 0
        ensureLoaded()
        val folderIdRemap = hashMapOf<String, String>()
        var foldersChanged = false
        for (incomingFolder in payload.folders) {
            val cleanName = incomingFolder.name.trim()
            if (cleanName.isEmpty()) continue
            val existingByName = folderCache.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            if (existingByName != null) {
                folderIdRemap[incomingFolder.id] = existingByName.id
            } else {
                val uniqueId = if (incomingFolder.id.isBlank() || folderCache.any { it.id == incomingFolder.id }) {
                    UUID.randomUUID().toString()
                } else incomingFolder.id
                folderCache.add(incomingFolder.copy(id = uniqueId, name = cleanName))
                folderIdRemap[incomingFolder.id] = uniqueId
                foldersChanged = true
            }
        }
        val validFolderIds = folderCache.mapTo(hashSetOf()) { it.id }
        val existingSignatures = cache.mapTo(hashSetOf()) { it.signature }
        val existingIds = cache.mapTo(hashSetOf()) { it.id }
        var added = 0
        for (item in payload.items) {
            if (item.lines.isEmpty() || item.signature in existingSignatures) continue
            val uniqueId = if (item.id.isBlank() || item.id in existingIds) UUID.randomUUID().toString() else item.id
            val mappedFolders = item.folderIds
                .map { folderIdRemap[it] ?: it }
                .filter { it in validFolderIds }
                .distinct()
            cache.add(item.copy(id = uniqueId, folderIds = mappedFolders))
            existingSignatures += item.signature
            existingIds += uniqueId
            added++
        }
        if (added > 0 || foldersChanged) persistLocked()
        return added
    }

    companion object {
        private const val FILE_NAME = "lyric_bookmarks.json"
        private const val FORMAT_VERSION = 2

        private data class DecodedPayload(
            val items: List<LyricBookmark>,
            val folders: List<LyricBookmarkFolder>,
        )

        fun encodeBookmarks(items: List<LyricBookmark>): String =
            encodePayload(items, emptyList())

        private fun encodePayload(
            items: List<LyricBookmark>,
            folders: List<LyricBookmarkFolder>,
        ): String {
            val root = JSONObject()
            root.put("version", FORMAT_VERSION)
            root.put("exportedAt", System.currentTimeMillis())
            val foldersArray = JSONArray()
            for (folder in folders) {
                foldersArray.put(
                    JSONObject().apply {
                        put("id", folder.id)
                        put("name", folder.name)
                        put("createdAt", folder.createdAt)
                    },
                )
            }
            root.put("folders", foldersArray)
            val array = JSONArray()
            for (item in items) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("songKey", item.songKey)
                    put("songId", item.songId)
                    put("songTitle", item.songTitle)
                    put("songArtist", item.songArtist)
                    put("songAlbum", item.songAlbum)
                    put("songAlbumId", item.songAlbumId)
                    put("songArtistId", item.songArtistId)
                    put("songDuration", item.songDuration)
                    put("songUri", item.songUri)
                    put("songArtwork", item.songArtwork)
                    put("songCloud", item.songCloud)
                    put("songProvider", item.songProvider)
                    put("songAlbumRemoteId", item.songAlbumRemoteId)
                    put("startTimeMs", item.startTimeMs)
                    put("endTimeMs", item.endTimeMs)
                    put("note", item.note)
                    put("pinned", item.pinned)
                    put("cardColor", item.cardColor)
                    put("cardStyle", item.cardStyle)
                    if (item.folderIds.isNotEmpty()) {
                        put("folderIds", JSONArray(item.folderIds))
                    }
                    put("createdAt", item.createdAt)
                    put("updatedAt", item.updatedAt)
                    val linesArray = JSONArray()
                    for (line in item.lines) {
                        linesArray.put(
                            JSONObject().apply {
                                put("text", line.text)
                                if (!line.translation.isNullOrBlank()) put("translation", line.translation)
                                if (!line.roma.isNullOrBlank()) put("roma", line.roma)
                                put("startMs", line.startMs)
                                put("endMs", line.endMs)
                            },
                        )
                    }
                    put("lines", linesArray)
                }
                array.put(obj)
            }
            root.put("items", array)
            return root.toString(2)
        }

        fun decodeBookmarks(raw: String): List<LyricBookmark> = decodePayload(raw).items

        private fun decodePayload(raw: String): DecodedPayload {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return DecodedPayload(emptyList(), emptyList())
            val rootObj = if (trimmed.startsWith("{")) JSONObject(trimmed) else null
            val folders = buildList {
                val foldersArray = rootObj?.optJSONArray("folders") ?: return@buildList
                for (i in 0 until foldersArray.length()) {
                    val fo = foldersArray.optJSONObject(i) ?: continue
                    val name = fo.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        LyricBookmarkFolder(
                            id = fo.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            createdAt = fo.optLong("createdAt", System.currentTimeMillis()),
                        ),
                    )
                }
            }
            val array = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                rootObj != null -> rootObj.optJSONArray("items") ?: return DecodedPayload(emptyList(), folders)
                else -> return DecodedPayload(emptyList(), folders)
            }
            val items = buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val linesArray = obj.optJSONArray("lines") ?: continue
                    val parsedLines = buildList {
                        for (j in 0 until linesArray.length()) {
                            val lo = linesArray.optJSONObject(j) ?: continue
                            val text = lo.optString("text").trim()
                            if (text.isEmpty()) continue
                            val startMs = lo.optLong("startMs", 0L).coerceAtLeast(0L)
                            val endMs = lo.optLong("endMs", startMs).coerceAtLeast(startMs)
                            add(
                                BookmarkedLyricLine(
                                    text = text,
                                    translation = lo.optString("translation").trim().takeIf { it.isNotEmpty() },
                                    roma = lo.optString("roma").trim().takeIf { it.isNotEmpty() },
                                    startMs = startMs,
                                    endMs = endMs,
                                ),
                            )
                        }
                    }
                    if (parsedLines.isEmpty()) continue
                    val parsedFolderIds = buildList {
                        val fa = obj.optJSONArray("folderIds")
                        if (fa != null) {
                            for (j in 0 until fa.length()) {
                                fa.optString(j)?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                            }
                        }
                    }.distinct()
                    val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    val startTimeMs = obj.optLong("startTimeMs", parsedLines.first().startMs).coerceAtLeast(0L)
                    val endTimeMs = obj.optLong("endTimeMs", parsedLines.last().endMs).coerceAtLeast(startTimeMs)
                    add(
                        LyricBookmark(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            songKey = obj.optString("songKey"),
                            songId = obj.optLong("songId", 0L),
                            songTitle = obj.optString("songTitle"),
                            songArtist = obj.optString("songArtist"),
                            songAlbum = obj.optString("songAlbum"),
                            songAlbumId = obj.optLong("songAlbumId", 0L),
                            songArtistId = obj.optLong("songArtistId", 0L),
                            songDuration = obj.optLong("songDuration", 0L),
                            songUri = obj.optString("songUri"),
                            songArtwork = obj.optString("songArtwork"),
                            songCloud = obj.optBoolean("songCloud", false),
                            songProvider = obj.optString("songProvider"),
                            songAlbumRemoteId = obj.optString("songAlbumRemoteId"),
                            startTimeMs = startTimeMs,
                            endTimeMs = endTimeMs,
                            lines = parsedLines,
                            note = obj.optString("note"),
                            pinned = obj.optBoolean("pinned", false),
                            cardColor = LyricBookmarkColor.fromId(obj.optString("cardColor")).id,
                            cardStyle = LyricBookmarkStyle.fromId(obj.optString("cardStyle")).id,
                            folderIds = parsedFolderIds,
                            createdAt = createdAt,
                            updatedAt = obj.optLong("updatedAt", createdAt),
                        ),
                    )
                }
            }
            return DecodedPayload(items, folders)
        }
    }
}
