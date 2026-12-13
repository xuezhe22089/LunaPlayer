// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.lyrics

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LocalLyricEntry(
    val id: String,
    val title: String,
    val artist: String,
    val aliases: String,
    val type: String,
)

class LyricLibraryStore(private val context: Context) {
    private val directory = File(context.filesDir, "lyric_library")
    private val indexFile = File(directory, "index.json")
    private val _entries = MutableStateFlow(readEntries())
    val entriesState: StateFlow<List<LocalLyricEntry>> = _entries.asStateFlow()

    fun entries(): List<LocalLyricEntry> {
        val current = readEntries()
        _entries.value = current
        return current
    }

    private fun readEntries(): List<LocalLyricEntry> = runCatching {
        if (!indexFile.isFile) return@runCatching emptyList()
        val array = JSONArray(indexFile.readText())
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                val title = item.optString("title").trim()
                val artist = item.optString("artist").trim()
                if (id.isEmpty() || title.isEmpty() || artist.isEmpty() || !lyricFile(id).isFile) continue
                add(
                    LocalLyricEntry(
                        id = id,
                        title = title,
                        artist = artist,
                        aliases = item.optString("aliases").trim(),
                        type = item.optString("type", "LRC").ifBlank { "LRC" },
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    fun save(
        existingId: String?,
        title: String,
        artist: String,
        aliases: String,
        replacement: ByteArray?,
    ): LocalLyricEntry {
        directory.mkdirs()
        val current = readEntries().toMutableList()
        val old = existingId?.let { id -> current.firstOrNull { it.id == id } }
        val id = old?.id ?: UUID.randomUUID().toString()
        val target = lyricFile(id)
        if (replacement != null) target.writeBytes(replacement)
        require(target.isFile && target.length() > 0)
        val entry = LocalLyricEntry(
            id = id,
            title = title.trim(),
            artist = artist.trim(),
            aliases = aliases.trim(),
            type = detectType(target),
        )
        val index = old?.let { current.indexOf(it) } ?: -1
        if (index >= 0) current[index] = entry else current.add(entry)
        writeIndex(current)
        _entries.value = current
        return entry
    }

    fun delete(id: String) {
        delete(setOf(id))
    }

    fun delete(ids: Set<String>) {
        if (ids.isEmpty()) return
        val next = readEntries().filterNot { it.id in ids }
        ids.forEach { id -> runCatching { lyricFile(id).delete() } }
        writeIndex(next)
        _entries.value = next
    }

    fun writeZip(selected: List<LocalLyricEntry>, output: OutputStream) {
        require(selected.isNotEmpty())
        ZipOutputStream(output.buffered()).use { zip ->
            val manifest = JSONArray()
            selected.forEach { entry ->
                val extension = if (entry.type.equals("TTML", ignoreCase = true)) "ttml" else "lrc"
                val fileName = "${safeName(entry.title)}-${safeName(entry.artist)}-${entry.id.take(8)}.$extension"
                manifest.put(
                    JSONObject()
                        .put("title", entry.title)
                        .put("artist", entry.artist)
                        .put("aliases", entry.aliases)
                        .put("lyricType", entry.type)
                        .put("fileName", fileName)
                        .put("id", entry.id),
                )
                zip.putNextEntry(ZipEntry(fileName))
                lyricFile(entry.id).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("lyrics.json"))
            zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    fun importZip(input: InputStream): Int {
        val files = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    require(entry.name.isNotBlank() && entry.name !in files)
                    val remaining = 64L * 1024L * 1024L - totalBytes
                    require(remaining > 0)
                    val bytes = readZipEntry(zip, remaining)
                    totalBytes += bytes.size
                    files[entry.name] = bytes
                }
                zip.closeEntry()
            }
        }
        val manifestBytes = files["lyrics.json"] ?: error("missing lyrics.json")
        val manifest = JSONArray(manifestBytes.toString(Charsets.UTF_8))
        require(manifest.length() in 1..1000)

        data class Imported(val entry: LocalLyricEntry, val bytes: ByteArray)
        val imported = ArrayList<Imported>(manifest.length())
        val importedIds = HashSet<String>()
        for (i in 0 until manifest.length()) {
            val item = manifest.getJSONObject(i)
            val id = item.getString("id").trim()
            val title = item.getString("title").trim()
            val artist = item.getString("artist").trim()
            val aliases = item.optString("aliases").trim()
            val type = item.getString("lyricType").uppercase(Locale.ROOT)
            val fileName = item.getString("fileName")
            require(id.matches(Regex("[A-Za-z0-9-]+")) && importedIds.add(id))
            require(title.isNotEmpty() && artist.isNotEmpty())
            require(type == "LRC" || type == "TTML")
            val bytes = files[fileName]?.takeIf { it.isNotEmpty() }
                ?: error("missing lyric file")
            imported += Imported(LocalLyricEntry(id, title, artist, aliases, type), bytes)
        }

        directory.mkdirs()
        val merged = readEntries().associateByTo(LinkedHashMap(), LocalLyricEntry::id)
        imported.forEach { item ->
            lyricFile(item.entry.id).writeBytes(item.bytes)
            merged[item.entry.id] = item.entry
        }
        val next = merged.values.toList()
        writeIndex(next)
        _entries.value = next
        return imported.size
    }

    /** Matches a song against the user-managed lyric library (ported from HyperChanger's HostLyricLibrary). */
    fun lookup(title: String, artist: String): List<LyricLine> = runCatching {
        val wantedTitle = normalize(title)
        val wantedArtist = normalize(artist)
        if (wantedTitle.isEmpty() || wantedArtist.isEmpty()) return@runCatching emptyList()

        data class Candidate(val id: String, val score: Int)
        var exactCandidate: Candidate? = null
        var fallbackCandidate: Candidate? = null

        for (entry in _entries.value) {
            val candidateArtist = normalize(entry.artist)
            if (candidateArtist.isEmpty()) continue
            val artistMatch = artistMatchLength(candidateArtist, wantedArtist)
            if (artistMatch < requiredArtistMatchLength(candidateArtist, wantedArtist)) continue

            val candidateTitle = normalize(entry.title)
            var titleExact = candidateTitle == wantedTitle
            var titleMatch = titleSimilarity(candidateTitle, wantedTitle)
            if (entry.aliases.isNotBlank()) {
                for (alias in entry.aliases.split(Regex("[,，]"))) {
                    val normalizedAlias = normalize(alias)
                    if (normalizedAlias.isEmpty()) continue
                    if (normalizedAlias == wantedTitle) titleExact = true
                    titleMatch = max(titleMatch, titleSimilarity(normalizedAlias, wantedTitle))
                }
            }
            if (titleMatch < 0.70) continue

            val score = (titleMatch * 100.0).roundToInt() +
                if (candidateArtist == wantedArtist) 50 else 20 + min(artistMatch, 20)
            val candidate = Candidate(entry.id, score)
            if (titleExact) {
                if (exactCandidate == null || candidate.score > exactCandidate.score) {
                    exactCandidate = candidate
                }
            } else if (fallbackCandidate == null || candidate.score > fallbackCandidate.score) {
                fallbackCandidate = candidate
            }
        }

        val selected = exactCandidate ?: fallbackCandidate ?: return@runCatching emptyList()
        val file = lyricFile(selected.id)
        if (!file.isFile) return@runCatching emptyList()
        val raw = file.readText(StandardCharsets.UTF_8)
        LyricParse.splitInlineTranslations(LyricParse.parse(raw))
    }.getOrDefault(emptyList())

    private fun readZipEntry(zip: ZipInputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var size = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count <= 0) break
            size += count
            require(size <= limit)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    internal fun lyricFile(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9-]+")))
        return File(directory, "$id.lyric")
    }

    private fun detectType(file: File): String {
        val head = file.inputStream().bufferedReader().use { it.readText().take(8192) }
        return if (Regex("<(?:\\w+:)?tt(?:\\s|>)", RegexOption.IGNORE_CASE).containsMatchIn(head)) {
            "TTML"
        } else {
            "LRC"
        }
    }

    private fun safeName(value: String): String = value
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim()
        .ifBlank { "lyrics" }
        .take(64)

    private fun writeIndex(entries: List<LocalLyricEntry>) {
        directory.mkdirs()
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("title", entry.title)
                    .put("artist", entry.artist)
                    .put("aliases", entry.aliases)
                    .put("type", entry.type),
            )
        }
        val temporary = File(directory, "index.json.tmp")
        temporary.writeText(array.toString())
        if (!temporary.renameTo(indexFile)) {
            indexFile.writeText(array.toString())
            temporary.delete()
        }
    }

    private fun titleSimilarity(first: String, second: String): Double {
        if (first == second) return 1.0
        val longest = max(first.length, second.length)
        if (longest == 0) return 1.0
        if (first.isEmpty() || second.isEmpty()) return 0.0
        var previous = IntArray(second.length + 1) { it }
        for (i in 1..first.length) {
            val current = IntArray(second.length + 1)
            current[0] = i
            for (j in 1..second.length) {
                val substitution = previous[j - 1] + if (first[i - 1] == second[j - 1]) 0 else 1
                current[j] = min(min(previous[j] + 1, current[j - 1] + 1), substitution)
            }
            previous = current
        }
        return 1.0 - previous[second.length].toDouble() / longest
    }

    private fun artistMatchLength(first: String, second: String): Int {
        if (first.isEmpty() || second.isEmpty()) return 0
        var previous = IntArray(second.length + 1)
        var best = 0
        for (i in 1..first.length) {
            val current = IntArray(second.length + 1)
            for (j in 1..second.length) {
                if (first[i - 1] == second[j - 1]) {
                    current[j] = previous[j - 1] + 1
                    best = max(best, current[j])
                }
            }
            previous = current
        }
        return best
    }

    private fun requiredArtistMatchLength(first: String, second: String): Int {
        val shorter = min(first.length, second.length)
        if (shorter <= 2) return shorter
        return if (containsIdeograph(first) || containsIdeograph(second)) 2 else 3
    }

    private fun containsIdeograph(value: String): Boolean {
        for (ch in value) {
            val script = Character.UnicodeScript.of(ch.code)
            if (script == Character.UnicodeScript.HAN ||
                script == Character.UnicodeScript.HIRAGANA ||
                script == Character.UnicodeScript.KATAKANA ||
                script == Character.UnicodeScript.HANGUL
            ) return true
        }
        return false
    }

    private fun normalize(value: String?): String =
        value?.lowercase(Locale.ROOT)?.replace(Regex("[\\s\\p{Punct}\\p{IsPunctuation}]"), "").orEmpty()
}
