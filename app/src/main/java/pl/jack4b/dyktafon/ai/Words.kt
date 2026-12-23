package pl.jack4b.dyktafon.ai

import pl.jack4b.dyktafon.data.Segment
import pl.jack4b.dyktafon.data.Word

/** Skleja tokeny modelu w słowa. Token zaczynający się spacją (albo „▁”) otwiera nowe słowo. */
fun tokensToWords(tokens: List<String>, timesMs: List<Long>, endMs: Long): List<Word> {
    val words = ArrayList<Word>()
    val text = StringBuilder()
    var start = 0L
    var last = 0L
    fun flush(next: Long) {
        if (text.isNotBlank()) words += Word(text.toString().trim(), start, minOf(next, last + 400).coerceAtLeast(start + 40))
        text.clear()
    }
    for (i in tokens.indices) {
        val token = tokens[i].replace('▁', ' ')
        val at = timesMs.getOrElse(i) { last }
        if (token.startsWith(" ") || text.isEmpty()) {
            flush(at)
            start = at
        }
        text.append(token)
        last = at
    }
    flush(endMs)
    return words
}

/** Dzieli tekst na akapity do czytania: koniec zdania po ok. 35 słowach albo dłuższa pauza mówiącego. */
fun paragraphs(words: List<Word>): List<Segment> {
    val out = ArrayList<Segment>()
    var current = ArrayList<Word>()
    fun close() {
        if (current.isNotEmpty()) out += Segment(current.first().startMs, current.last().endMs, current)
        current = ArrayList()
    }
    for (w in words) {
        val prev = current.lastOrNull()
        if (prev != null) {
            val sentenceEnd = prev.text.last() in ".?!…"
            val gap = w.startMs - prev.endMs
            if ((sentenceEnd && current.size >= 35) || (sentenceEnd && gap > 2_500) || gap > 6_000 || current.size >= 110) close()
        }
        current += w
    }
    close()
    return out
}
