package pl.jack4b.dyktafon.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Ile rdzeni i jaki priorytet dostaje transkrypcja. Dimensity 8400 ma osiem rdzeni Cortex-A725. */
enum class Power(val threads: Int, val label: String, val hint: String) {
    ECO(2, "Oszczędnie", "2 rdzenie, najchłodniej"),
    BALANCED(4, "Normalnie", "4 rdzenie"),
    TURBO(6, "Turbo", "6 rdzeni, najszybciej"),
}

enum class Quality(val bitrate: Int, val label: String, val hint: String) {
    SMALL(16_000, "Mała", "ok. 7 MB na godzinę"),
    SPEECH(24_000, "Mowa", "ok. 11 MB na godzinę"),
    HIGH(48_000, "Wysoka", "ok. 22 MB na godzinę"),
}

/** Na czym liczyć streszczenia. AUTO = jeszcze nie zmierzono. */
enum class LlmBackend { AUTO, GPU, CPU }

/** Wygląd aplikacji: wieża hi-fi z kaseciakiem albo nowy, z kolorem kasety na całym ekranie. */
enum class Style(val label: String) { HIFI("Wieża hi-fi"), MODERN("Jedna linia") }

/** Co robi przeciągnięcie nagrania w bok. */
enum class Swipe(val label: String) {
    DELETE("Usuń"), MOVE("Przenieś"), NIGHT("Transkrybuj w nocy"), NOW("Transkrybuj teraz"), SHARE("Wyślij dźwięk"), NONE("Nic")
}

data class Settings(
    val style: Style = Style.HIFI,
    /** Barwy z tapety telefonu zamiast własnych. */
    val systemColors: Boolean = false,
    val swipeLeft: Swipe = Swipe.DELETE,
    val swipeRight: Swipe = Swipe.MOVE,
    /** false = nic nie rusza samo, transkrypcje tylko na żądanie. */
    val planEnabled: Boolean = false,
    val windowStart: Int = 60,
    val windowEnd: Int = 360,
    val onlyCharging: Boolean = true,
    val pauseWhenHot: Boolean = true,
    val autoQueue: Boolean = false,
    val autoSummary: Boolean = false,
    val power: Power = Power.BALANCED,
    val quality: Quality = Quality.SPEECH,
    val skipSilence: Boolean = false,
    val autoName: Boolean = true,
    val lastCassetteId: Long? = null,
    /** Zmierzona prędkość: ile sekund nagrania na sekundę pracy. 0 = brak pomiaru. */
    val measuredSpeed: Float = 0f,
    val llmBackend: LlmBackend = LlmBackend.AUTO,
    /** Ustawione na czas próby GPU. Gdy zostanie po starcie, próba zabiła proces. */
    val gpuProbeRunning: Boolean = false,
    val llmReport: String = "",
    /** Zapytanie o nową wersję po otwarciu aplikacji. Pobieranie zawsze wymaga dotknięcia. */
    val checkUpdates: Boolean = true,
    val skippedVersion: String = "",
) {
    val window get() = Window(windowStart, windowEnd)
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsStore(context: Context) {
    private val store = context.dataStore

    val flow: Flow<Settings> = store.data.map(::read)

    suspend fun get(): Settings = flow.first()

    suspend fun update(change: (Settings) -> Settings) {
        store.edit { p ->
            val s = change(read(p))
            p[STYLE] = s.style.name
            p[SYSTEM_COLORS] = s.systemColors
            p[SWIPE_LEFT] = s.swipeLeft.name
            p[SWIPE_RIGHT] = s.swipeRight.name
            p[PLAN] = s.planEnabled
            p[START] = s.windowStart
            p[END] = s.windowEnd
            p[CHARGING] = s.onlyCharging
            p[HOT] = s.pauseWhenHot
            p[AUTO_QUEUE] = s.autoQueue
            p[AUTO_SUMMARY] = s.autoSummary
            p[POWER] = s.power.name
            p[QUALITY] = s.quality.name
            p[SILENCE] = s.skipSilence
            p[AUTO_NAME] = s.autoName
            if (s.lastCassetteId != null) p[LAST] = s.lastCassetteId else p.remove(LAST)
            p[SPEED] = s.measuredSpeed
            p[BACKEND] = s.llmBackend.name
            p[PROBE] = s.gpuProbeRunning
            p[REPORT] = s.llmReport
            p[UPDATES] = s.checkUpdates
            p[SKIPPED] = s.skippedVersion
        }
    }

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            style = enumOr(p[STYLE], d.style),
            systemColors = p[SYSTEM_COLORS] ?: d.systemColors,
            swipeLeft = enumOr(p[SWIPE_LEFT], d.swipeLeft),
            swipeRight = enumOr(p[SWIPE_RIGHT], d.swipeRight),
            planEnabled = p[PLAN] ?: d.planEnabled,
            windowStart = p[START] ?: d.windowStart,
            windowEnd = p[END] ?: d.windowEnd,
            onlyCharging = p[CHARGING] ?: d.onlyCharging,
            pauseWhenHot = p[HOT] ?: d.pauseWhenHot,
            autoQueue = p[AUTO_QUEUE] ?: d.autoQueue,
            autoSummary = p[AUTO_SUMMARY] ?: d.autoSummary,
            power = enumOr(p[POWER], d.power),
            quality = enumOr(p[QUALITY], d.quality),
            skipSilence = p[SILENCE] ?: d.skipSilence,
            autoName = p[AUTO_NAME] ?: d.autoName,
            lastCassetteId = p[LAST],
            measuredSpeed = p[SPEED] ?: d.measuredSpeed,
            llmBackend = enumOr(p[BACKEND], d.llmBackend),
            gpuProbeRunning = p[PROBE] ?: d.gpuProbeRunning,
            llmReport = p[REPORT] ?: d.llmReport,
            checkUpdates = p[UPDATES] ?: d.checkUpdates,
            skippedVersion = p[SKIPPED] ?: d.skippedVersion,
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        val STYLE = stringPreferencesKey("style")
        val SYSTEM_COLORS = booleanPreferencesKey("systemColors")
        val SWIPE_LEFT = stringPreferencesKey("swipeLeft")
        val SWIPE_RIGHT = stringPreferencesKey("swipeRight")
        val PLAN = booleanPreferencesKey("plan")
        val START = intPreferencesKey("windowStart")
        val END = intPreferencesKey("windowEnd")
        val CHARGING = booleanPreferencesKey("onlyCharging")
        val HOT = booleanPreferencesKey("pauseWhenHot")
        val AUTO_QUEUE = booleanPreferencesKey("autoQueue")
        val AUTO_SUMMARY = booleanPreferencesKey("autoSummary")
        val POWER = stringPreferencesKey("power")
        val QUALITY = stringPreferencesKey("quality")
        val SILENCE = booleanPreferencesKey("skipSilence")
        val AUTO_NAME = booleanPreferencesKey("autoName")
        val LAST = longPreferencesKey("lastCassette")
        val SPEED = floatPreferencesKey("measuredSpeed")
        val BACKEND = stringPreferencesKey("llmBackend")
        val PROBE = booleanPreferencesKey("gpuProbeRunning")
        val REPORT = stringPreferencesKey("llmReport")
        val UPDATES = booleanPreferencesKey("checkUpdates")
        val SKIPPED = stringPreferencesKey("skippedVersion")
    }
}
