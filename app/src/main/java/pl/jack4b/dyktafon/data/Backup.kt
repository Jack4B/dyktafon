package pl.jack4b.dyktafon.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Opis kasety w archiwum. Pola do `memos` włącznie są takie same jak w oryginalnym Diktafonie. */
@Serializable
data class CassetteManifest(
    val formatVersion: Int = 1,
    val label: String? = null,
    val createdAt: String? = null,
    val memos: List<MemoManifest> = emptyList(),
    val color: Int? = null,
    val box: BoxManifest? = null,
)

@Serializable
data class BoxManifest(val title: String, val color: Int = 0, val itemName: String = "Nagranie", val slots: List<SlotManifest> = emptyList())

@Serializable
data class SlotManifest(val day: Int, val start: Int, val end: Int, val place: String = "", val everyWeeks: Int = 1, val weekParity: Int = 0)

@Serializable
data class MemoManifest(
    val id: String? = null,
    val createdAt: String? = null,
    val durationMs: Long = 0,
    val summary: String? = null,
    val audio: String? = null,
    val transcript: Transcript? = null,
    val title: String? = null,
    val marksMs: String = "",
    val tone: String? = null,
)

/** Kopia całej biblioteki w jednym ZIP-ie: dźwięk, transkrypcje, pudełka i terminy. */
class Backup(private val library: Library) {
    private val dao get() = library.dao

    suspend fun export(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        export(checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "Nie da się zapisać pliku" })
    }

    suspend fun import(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        import(checkNotNull(context.contentResolver.openInputStream(uri)) { "Nie da się otworzyć pliku" })
    }

    internal suspend fun export(output: OutputStream) {
        val boxes = dao.boxes().first().associateBy { it.id }
        val slots = dao.slots().first().groupBy { it.boxId }
        val byCassette = dao.allMemos().groupBy { it.cassetteId }
        val cassettes = dao.cassettes().first().map { it.cassette }
        ZipOutputStream(output.buffered()).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            val used = HashSet<String>()
            suspend fun folder(cassette: Cassette?, memos: List<Memo>) {
                val base = (cassette?.title ?: "Nieposegregowane").replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1f]"), " ").trim().ifEmpty { "kaseta" }
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { used.add(it) }
                val box = cassette?.boxId?.let { boxes[it] }
                val manifest = CassetteManifest(
                    label = cassette?.title,
                    createdAt = iso(cassette?.createdAt ?: memos.firstOrNull()?.createdAt ?: 0),
                    color = cassette?.color,
                    box = box?.let { b ->
                        BoxManifest(b.title, b.color, b.itemName, slots[b.id].orEmpty().map { SlotManifest(it.day, it.startMin, it.endMin, it.place, it.everyWeeks, it.weekParity) })
                    },
                    memos = memos.map { m ->
                        MemoManifest(
                            m.id, iso(m.createdAt), m.durationMs, m.summary,
                            "audio/${m.fileName}".takeIf { library.audioFile(m).exists() },
                            Transcript.decode(m.transcript), m.title, m.marksMs, m.tone,
                        )
                    },
                )
                zip.putNextEntry(ZipEntry("$name/cassette.json"))
                zip.write(Transcript.json.encodeToString(CassetteManifest.serializer(), manifest).toByteArray())
                zip.closeEntry()
                for (m in memos) {
                    val file = library.audioFile(m)
                    if (!file.exists()) continue
                    // Opus jest już skompresowany: drugi raz tylko grzałby procesor.
                    zip.putNextEntry(ZipEntry("$name/audio/${m.fileName}").apply {
                        method = ZipEntry.STORED
                        size = file.length()
                        crc = file.crc()
                    })
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            for (c in cassettes) folder(c, byCassette[c.id].orEmpty())
            byCassette[null]?.let { folder(null, it) }
        }
    }

    /** Wczytuje własną kopię albo eksport oryginalnego Diktafonu. Nagrania już obecne pomija. Zwraca liczbę dodanych. */
    internal suspend fun import(input: InputStream): Int {
        val staging = File(library.audioDir, "import").apply { deleteRecursively(); mkdirs() }
        try {
            val root = staging.canonicalFile
            ZipInputStream(input.buffered()).use { zip ->
                generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { entry ->
                    val target = File(staging, entry.name).canonicalFile
                    require(target.startsWith(root)) { "Niebezpieczna ścieżka w archiwum" }
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            val manifests = staging.walkTopDown().filter { it.name == "cassette.json" }.toList()
            require(manifests.isNotEmpty()) { "To nie jest kopia z dyktafonu" }
            val boxIds = dao.boxes().first().associate { it.title to it.id }.toMutableMap()
            return manifests.sumOf { importCassette(it, boxIds) }
        } finally {
            staging.deleteRecursively()
        }
    }

    private suspend fun importCassette(file: File, boxIds: MutableMap<String, Long>): Int {
        val m = Transcript.json.decodeFromString(CassetteManifest.serializer(), file.readText())
        val fresh = m.memos.filter { it.id == null || dao.memo(it.id) == null }
        if (fresh.isEmpty() && m.memos.isNotEmpty()) return 0
        val boxId = m.box?.let { b ->
            boxIds.getOrPut(b.title) {
                library.createBox(b.title, b.color, b.itemName).also { id ->
                    b.slots.forEach { dao.insert(Slot(boxId = id, day = it.day, startMin = it.start, endMin = it.end, place = it.place, everyWeeks = it.everyWeeks, weekParity = it.weekParity)) }
                }
            }
        }
        // Kopia folderu „Nieposegregowane” nie ma etykiety ani koloru i wraca tam, skąd przyszła.
        val cassetteId = if (m.label == null && m.color == null && m.memos.all { it.title != null }) {
            null
        } else {
            val title = m.label ?: "Bez nazwy"
            dao.cassettes().first().firstOrNull { it.cassette.title == title && it.cassette.boxId == boxId }?.cassette?.id
                ?: library.createCassette(title, m.color ?: (title.hashCode() and 0xFF), boxId)
        }
        var added = 0
        fresh.forEachIndexed { i, memo ->
            val source = memo.audio?.let { File(file.parentFile, it) }?.takeIf {
                it.canonicalFile.startsWith(file.parentFile!!.canonicalFile) && it.exists()
            }
            val id = memo.id?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,64}")) } ?: UUID.randomUUID().toString()
            val stored = File(library.audioDir, "$id.${source?.extension ?: "ogg"}")
            if (source != null && !source.renameTo(stored)) source.copyTo(stored, overwrite = true)
            val text = memo.transcript?.plainText.orEmpty()
            val inserted = dao.insert(
                Memo(
                    id = id, cassetteId = cassetteId, title = memo.title ?: "Nagranie ${i + 1}",
                    createdAt = millis(memo.createdAt), durationMs = memo.durationMs, fileName = stored.name,
                    sizeBytes = stored.length(), marksMs = memo.marksMs, transcript = memo.transcript?.encode(),
                    searchText = text, summary = memo.summary, tone = memo.tone,
                ),
            )
            if (inserted >= 0) added++
        }
        return added
    }

    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

    /** Oryginał zapisuje czas lokalny bez strefy, my z „Z”. */
    private fun millis(text: String?): Long = text?.let {
        runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
    } ?: System.currentTimeMillis()

    private fun File.crc(): Long = CRC32().also { crc ->
        inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                crc.update(buffer, 0, n)
            }
        }
    }.value
}
