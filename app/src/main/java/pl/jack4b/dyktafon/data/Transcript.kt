package pl.jack4b.dyktafon.data

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Kształt JSON jest zgodny z eksportem oryginalnego Diktafonu, więc jego archiwa da się wczytać. */
@Serializable
data class Transcript(
    @SerialName("lang") val language: String = "pl",
    val segments: List<Segment> = emptyList(),
) {
    val plainText: String
        get() = segments.joinToString("\n") { it.text }.trim()

    /** JSON spakowany gzipem: kilkugodzinny wykład to ok. 1 MB tekstu z czasami, a wiersz bazy ma limit 2 MB. */
    fun encode(): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(json.encodeToString(serializer(), this).toByteArray()) }
    }.toByteArray()

    companion object {
        val json = Json { ignoreUnknownKeys = true }

        fun decode(packed: ByteArray?): Transcript? = packed?.let {
            runCatching { json.decodeFromString(serializer(), GZIPInputStream(it.inputStream()).readBytes().decodeToString()) }.getOrNull()
        }
    }
}

@Serializable
data class Segment(
    @SerialName("s") val startMs: Long,
    @SerialName("e") val endMs: Long,
    @SerialName("w") val words: List<Word>,
) {
    val text: String get() = words.joinToString(" ") { it.text }
}

@Serializable
data class Word(
    @SerialName("t") val text: String,
    @SerialName("s") val startMs: Long,
    @SerialName("e") val endMs: Long,
)

/**
 * Spis treści długiego tekstu: numery akapitów pogrupowane po [spanMs] nagrania.
 * Krótki tekst mieści się w jednej części i nie potrzebuje spisu.
 */
fun List<Segment>.parts(spanMs: Long = 5 * 60_000L): List<IntRange> {
    if (isEmpty()) return emptyList()
    if (last().endMs - first().startMs < 2 * spanMs) return listOf(indices)
    val starts = indices.filter { it == 0 || this[it].startMs / spanMs != this[it - 1].startMs / spanMs }
    return starts.mapIndexed { i, from -> from until (starts.getOrNull(i + 1) ?: size) }
}

/**
 * Zamienia akapit po ręcznej poprawce na słowa z czasami. Słowa nietknięte (z początku i końca)
 * zachowują dokładne czasy, a poprawiony środek dostaje czasy rozłożone równo w swojej luce.
 */
fun Segment.edited(newText: String): Segment {
    val fresh = newText.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (fresh.isEmpty()) return copy(words = emptyList())
    val limit = minOf(fresh.size, words.size)
    var head = 0
    while (head < limit && fresh[head] == words[head].text) head++
    var tail = 0
    while (tail < limit - head && fresh[fresh.size - 1 - tail] == words[words.size - 1 - tail].text) tail++

    val from = if (head > 0) words[head - 1].endMs else startMs
    val to = maxOf(if (tail > 0) words[words.size - tail].startMs else endMs, from)
    val middle = fresh.subList(head, fresh.size - tail)
    val step = if (middle.isEmpty()) 0.0 else (to - from).toDouble() / middle.size
    return copy(
        words = words.take(head) +
            middle.mapIndexed { i, w ->
                Word(w, from + (i * step).toLong(), from + ((i + 1) * step).toLong())
            } +
            words.takeLast(tail),
    )
}
