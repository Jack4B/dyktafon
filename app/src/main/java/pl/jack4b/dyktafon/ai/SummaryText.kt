package pl.jack4b.dyktafon.ai

/** Streszczenie rozbite na części do pokazania. Zapisujemy je jako zwykły tekst w tym samym układzie. */
data class SummaryText(val title: String, val body: String, val tasks: List<String>) {
    fun encode() = buildString {
        append("TYTUŁ: ").append(title).append("\nSTRESZCZENIE: ").append(body)
        if (tasks.isNotEmpty()) append("\nZADANIA:").also { tasks.forEach { t -> append("\n- ").append(t) } }
    }

    companion object {
        private val header = Regex("^\\W*(TYTUŁ|STRESZCZENIE|ZADANIA)\\W*?:\\W*?(?=\\S|$)", RegexOption.IGNORE_CASE)

        /** Wyrozumiałe na drobne odstępstwa modelu: pogrubienia, inne wypunktowanie, brak nagłówka. */
        fun parse(raw: String): SummaryText {
            var section = "STRESZCZENIE"
            var title = ""
            val body = ArrayList<String>()
            val tasks = ArrayList<String>()
            for (line in raw.lines()) {
                var text = line.trim().replace("**", "")
                header.find(text)?.let {
                    section = it.groupValues[1].uppercase()
                    text = text.substring(it.range.last + 1).trim()
                }
                if (text.isEmpty()) continue
                when (section) {
                    "TYTUŁ" -> if (title.isEmpty()) title = text.trim('"', '„', '”') else body += text
                    "ZADANIA" -> text.trimStart('-', '*', '•', ' ').trim().let {
                        if (it.isNotEmpty() && it.trimEnd('.').lowercase() !in EMPTY) tasks += it
                    }
                    else -> body += text
                }
            }
            return SummaryText(title, body.joinToString(" "), tasks)
        }

        private val EMPTY = setOf("brak", "brak zadań", "zadanie", "nie dotyczy", "nie ma")

        fun prompt(transcript: String) = """
            |Transkrypcja nagrania:
            |${"\"\"\""}
            |$transcript
            |${"\"\"\""}
            |
            |Napisz notatkę po polsku. Użyj tylko informacji z transkrypcji. W ZADANIA wpisz wyłącznie rzeczy do zrobienia w przyszłości, z terminem, jeśli padł. Jeśli ich nie ma, napisz: brak. Format odpowiedzi:
            |TYTUŁ: temat nagrania, 2-5 słów
            |STRESZCZENIE: 2-4 zdania z najważniejszą treścią
            |ZADANIA:
            |- zadanie
        """.trimMargin()

        fun partPrompt(part: String) = """
            |Fragment transkrypcji nagrania:
            |${"\"\"\""}
            |$part
            |${"\"\"\""}
            |
            |Wypisz po polsku najważniejsze informacje z tego fragmentu w 3-6 krótkich zdaniach. Zachowaj daty, liczby, nazwiska i zadania do zrobienia. Nie dodawaj niczego od siebie.
        """.trimMargin()

        /** Dzieli długi tekst na porcje mieszczące się w oknie modelu, na granicy zdania. */
        fun split(text: String, max: Int = 7_000): List<String> {
            if (text.length <= max) return listOf(text)
            val out = ArrayList<String>()
            var from = 0
            while (from < text.length) {
                var to = minOf(from + max, text.length)
                if (to < text.length) {
                    val cut = text.substring(from, to).indexOfLast { it == '.' || it == '?' || it == '!' || it == '\n' }
                    if (cut > max / 2) to = from + cut + 1
                }
                text.substring(from, to).trim().let { if (it.isNotEmpty()) out += it }
                from = to
            }
            return out
        }
    }
}
