package pl.jack4b.dyktafon.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Codzienne okno przetwarzania. Może przechodzić przez północ, np. 23:00–5:00. */
data class Window(val startMin: Int, val endMin: Int) {
    private val allDay get() = startMin == endMin

    fun isOpen(at: ZonedDateTime): Boolean {
        val m = at.hour * 60 + at.minute
        return when {
            allDay -> true
            startMin < endMin -> m in startMin until endMin
            else -> m >= startMin || m < endMin
        }
    }

    /** Najbliższe otwarcie; teraz, jeśli okno już trwa. Liczone w strefie, więc zmiana czasu nie psuje. */
    fun nextOpen(from: ZonedDateTime): ZonedDateTime {
        if (isOpen(from)) return from
        val time = LocalTime.of(startMin / 60, startMin % 60)
        val today = from.toLocalDate().atTime(time).atZone(from.zone)
        return if (today.isAfter(from)) today else from.toLocalDate().plusDays(1).atTime(time).atZone(from.zone)
    }
}

/** Numer tygodnia liczony od stałego poniedziałku: przełom roku nie zaburza cyklu dwutygodniowego. */
fun weekIndex(date: LocalDate): Long =
    ChronoUnit.WEEKS.between(
        LocalDate.of(2024, 1, 1),
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
    )

fun Slot.fallsOn(date: LocalDate): Boolean =
    date.dayOfWeek.value == day && (everyWeeks == 1 || Math.floorMod(weekIndex(date), 2L).toInt() == weekParity)

/** Termin trwający teraz. Pięć minut przed początkiem też się liczy: nagranie często rusza ciut wcześniej. */
fun List<Slot>.current(now: LocalDateTime): Slot? {
    val minute = now.hour * 60 + now.minute
    val today = filter { it.fallsOn(now.toLocalDate()) }
    return today.firstOrNull { minute in it.startMin until it.endMin }
        ?: today.firstOrNull { minute in (it.startMin - 5) until it.startMin }
}
