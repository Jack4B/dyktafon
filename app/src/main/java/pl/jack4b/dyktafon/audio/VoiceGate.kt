package pl.jack4b.dyktafon.audio

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Poziom ramki w dBFS: -90 to cisza, 0 to pełne wysterowanie. */
fun ShortArray.rmsDb(): Float {
    if (isEmpty()) return -90f
    var sum = 0.0
    for (s in this) sum += s.toDouble() * s
    val rms = sqrt(sum / size) / 32768.0
    return if (rms <= 0.0) -90f else max(-90.0, 20 * log10(rms)).toFloat()
}

/**
 * Pomijanie ciszy, jak funkcja VOX w dawnych dyktafonach. Próg podąża za szumem otoczenia, więc działa
 * i w cichym pokoju, i w sali wykładowej. Bufor 300 ms chroni początki słów, a 1,5 s podtrzymania
 * zostawia naturalne pauzy.
 */
class VoiceGate(private val frameMs: Int = 20) {
    private val preRoll = ArrayDeque<ShortArray>()
    private val preRollFrames = 300 / frameMs
    private val holdFrames = 1500 / frameMs
    private var hold = holdFrames
    private var floorDb = -55f

    var skippedMs = 0L
        private set

    val open get() = hold > 0

    /** Ramki do zapisania: żadna, bieżąca albo bieżąca z buforem sprzed ciszy. */
    fun push(frame: ShortArray): List<ShortArray> {
        val db = frame.rmsDb()
        // Szum tła: szybko w dół, bardzo wolno w górę (ok. 1 dB na sekundę), żeby mowa go nie podniosła.
        floorDb = if (db < floorDb) floorDb + (db - floorDb) * 0.2f else min(db, floorDb + 0.02f)
        floorDb = floorDb.coerceIn(-75f, -35f)

        if (db > max(floorDb + 9f, -58f)) {
            hold = holdFrames
        } else if (hold > 0) {
            hold--
        }
        if (hold > 0) {
            if (preRoll.isEmpty()) return listOf(frame)
            val out = preRoll.toList() + listOf(frame)
            skippedMs -= preRoll.size.toLong() * frameMs
            preRoll.clear()
            return out
        }
        preRoll.addLast(frame)
        skippedMs += frameMs
        if (preRoll.size > preRollFrames) preRoll.removeFirst()
        return emptyList()
    }
}
