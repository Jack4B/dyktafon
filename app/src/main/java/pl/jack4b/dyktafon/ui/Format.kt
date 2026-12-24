package pl.jack4b.dyktafon.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.PL
import pl.jack4b.dyktafon.data.Slot

fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Licznik na wyświetlaczu: zawsze co najmniej cztery cyfry. */
fun counter(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

fun size(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(PL, bytes / 1e9)
    bytes >= 10_000_000 -> "%d MB".format((bytes / 1e6).roundToInt())
    bytes >= 100_000 -> "%.1f MB".format(PL, bytes / 1e6)
    else -> "%d kB".format((bytes / 1000).coerceAtLeast(if (bytes > 0) 1 else 0))
}

fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

/** Polska liczba mnoga: 1 nagranie, 2 nagrania, 5 nagrań, 12 nagrań, 22 nagrania. */
fun plural(n: Int, one: String, few: String, many: String): String = "$n " + when {
    n == 1 -> one
    n % 10 in 2..4 && n % 100 !in 12..14 -> few
    else -> many
}

fun recordings(n: Int) = plural(n, "nagranie", "nagrania", "nagrań")
fun cassettes(n: Int) = plural(n, "kaseta", "kasety", "kaset")

fun date(ms: Long, today: LocalDate = LocalDate.now()): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val hour = t.format(DateTimeFormatter.ofPattern("H:mm"))
    return when (t.toLocalDate()) {
        today -> "dziś, $hour"
        today.minusDays(1) -> "wczoraj, $hour"
        else -> t.format(DateTimeFormatter.ofPattern(if (t.year == today.year) "d MMMM" else "d MMMM yyyy", PL)) + ", $hour"
    }
}

/** Dzień bez godziny: „dziś”, „wczoraj”, „21 grudnia”. */
fun day(ms: Long, today: LocalDate = LocalDate.now()): String = date(ms, today).let { if (it.startsWith("dziś")) it else it.substringBefore(',') }

val DAYS = listOf("poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota", "niedziela")
val DAYS_SHORT = listOf("pn", "wt", "śr", "cz", "pt", "sb", "nd")

fun Slot.time() = "${clock(startMin)}–${clock(endMin)}"

/** Szacowany czas pracy na podstawie zmierzonej prędkości tego telefonu. */
fun estimate(audioMs: Long, speed: Float): String? {
    if (speed <= 0f || audioMs <= 0) return null
    val minutes = (audioMs / 60_000f / speed).roundToInt()
    return when {
        minutes < 1 -> "poniżej minuty"
        minutes < 60 -> "ok. $minutes min"
        else -> "ok. ${minutes / 60} h ${minutes % 60} min"
    }
}

fun JobType.verb() = when (this) {
    JobType.TRANSCRIBE -> "transkrypcja"
    JobType.SUMMARIZE -> "streszczenie"
    JobType.CLEAN -> "odszumianie"
}
