package pl.jack4b.dyktafon

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.ai.SummaryText
import pl.jack4b.dyktafon.ai.paragraphs
import pl.jack4b.dyktafon.audio.PlayerState
import pl.jack4b.dyktafon.audio.Recorder
import pl.jack4b.dyktafon.audio.RecorderState
import pl.jack4b.dyktafon.audio.TapePlayer
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.data.Slot
import pl.jack4b.dyktafon.data.Style
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.data.Word
import pl.jack4b.dyktafon.audio.TonePreset
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.compose.ui.test.click
import pl.jack4b.dyktafon.ui.App
import pl.jack4b.dyktafon.ui.BoxKey
import pl.jack4b.dyktafon.ui.CassetteKey
import pl.jack4b.dyktafon.ui.LibraryKey
import pl.jack4b.dyktafon.ui.MemoKey
import pl.jack4b.dyktafon.ui.PlanKey
import pl.jack4b.dyktafon.ui.SearchKey
import pl.jack4b.dyktafon.ui.SettingsGroup
import pl.jack4b.dyktafon.ui.SettingsGroupKey
import pl.jack4b.dyktafon.ui.SettingsKey
import pl.jack4b.dyktafon.ui.SlotsKey
import pl.jack4b.dyktafon.work.Release
import pl.jack4b.dyktafon.work.UpdateState
import pl.jack4b.dyktafon.work.Updater

/** Prawdziwe ekrany na prawdziwej bazie, w rozmiarze Realme GT 7T. Obrazy lądują w build/outputs/roborazzi. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = DyktafonApp::class, qualifiers = "w412dp-h901dp-xhdpi")
open class ScreenshotTest {
    protected open val style = Style.HIFI
    protected open val prefix = ""
    @get:Rule val rule = createComposeRule()
    private lateinit var graph: Graph
    private var biology = 0L
    private var cells = 0L

    private val speech = "Dzisiaj zajmiemy się oddychaniem komórkowym. Glukoza trafia najpierw do cytoplazmy i tam zachodzi glikoliza, " +
        "czyli rozpad na dwa pirogroniany. Zysk netto to dwa ATP i to jest pytanie, które regularnie wraca na egzaminie. " +
        "Potem pirogronian wchodzi do mitochondrium. Na wewnętrznej błonie działa łańcuch oddechowy i dopiero on daje większość energii. " +
        "Na przyszły tydzień proszę przeczytać rozdział piąty i przygotować schemat cyklu Krebsa."

    private suspend fun memo(id: String, cassette: Long?, title: String, minutes: Int, day: Int, text: Boolean = false, summary: String? = null) {
        val words = speech.split(" ").mapIndexed { i, w -> Word(w, i * 420L, i * 420L + 380) }
        val t = Transcript(segments = paragraphs(words)).takeIf { text }
        graph.library.dao.insert(
            Memo(
                id, cassette, title, LocalDateTime.of(2026, 12, day, 10, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                minutes * 60_000L, "$id.ogg", minutes * 181_000L,
                peaks = ByteArray(160) { (90 + 120 * abs(sin(it * 0.37 + id.hashCode())) * abs(sin(it * 0.05))).toInt().toByte() },
                marksMs = if (text) "600000" else "", transcript = t?.encode(), searchText = t?.plainText.orEmpty(), summary = summary,
            ),
        )
    }

    private fun seed(models: Boolean = true) = runBlocking {
        val app = ApplicationProvider.getApplicationContext<DyktafonApp>()
        if (models) ModelSpec.entries.forEach { s ->
            s.files.forEach { f ->
                val file = File(app.filesDir, "models/${s.name.lowercase()}/${f.name}").apply { parentFile!!.mkdirs() }
                RandomAccessFile(file, "rw").use { it.setLength(f.bytes) }
            }
        }
        graph = app.graph
        val lib = graph.library
        biology = lib.createBox("Biologia", 3, "Wykład")
        val shop = lib.createBox("Remont biura", 0, "Spotkanie")
        val history = lib.createBox("Historia sztuki", 1, "Ćwiczenia")
        lib.createCassette("Genetyka", 5, biology).let { memo("g1", it, "Wykład 1, 2 grudnia", 88, 2) }
        lib.createCassette("Ekologia", 1, biology).let { memo("e1", it, "Wykład 1, 9 grudnia", 85, 9) }
        lib.createCassette("Ustalenia z wykonawcą", 0, shop).let { memo("s1", it, "Spotkanie 1, 14 grudnia", 34, 14); memo("s2", it, "Spotkanie 2, 18 grudnia", 41, 18) }
        lib.createCassette("Barok", 4, history).let { memo("h1", it, "Ćwiczenia 1, 11 grudnia", 90, 11) }
        cells = lib.createCassette("Komórka i energia", 3, biology)
        val summary = SummaryText("Oddychanie komórkowe", "Glikoliza zachodzi w cytoplazmie i daje netto dwa ATP. Większość energii powstaje w łańcuchu oddechowym w mitochondrium.", listOf("Przeczytać rozdział 5 na przyszły tydzień", "Przygotować schemat cyklu Krebsa"))
        memo("c1", cells, "Wykład 1, 16 grudnia", 87, 16, text = true, summary = summary.encode())
        memo("c2", cells, "Wykład 2, 21 grudnia", 52, 21)
        lib.createCassette("Pomysły", 6, null).let { memo("p1", it, "Nagranie 1, 20 grudnia", 3, 20) }
        memo("x1", null, "Nagranie 1, 22 grudnia", 1, 22)
        val dao = lib.dao
        dao.insert(Slot(boxId = biology, day = 3, startMin = 600, endMin = 690, place = "Aula 2"))
        dao.insert(Slot(boxId = shop, day = 1, startMin = 960, endMin = 1020))
        dao.insert(Slot(boxId = history, day = 5, startMin = 735, endMin = 825, place = "Sala 14", everyWeeks = 2))
        graph.settings.update { it.copy(lastCassetteId = cells, measuredSpeed = 14f) }
    }

    /** Prawdziwy wykład: 87 minut ciągłego tekstu, czyli kilkadziesiąt ekranów, gdyby pokazać go całego. */
    private suspend fun lecture(id: String) {
        val said = (speech + " A teraz wrócimy do pytania o fermentację, bo ona też zaczyna się od glikolizy.").split(" ")
        val words = (0 until 87 * 60_000 / 420).map { Word(said[it % said.size], it * 420L, it * 420L + 380) }
        graph.library.saveTranscript(id, Transcript(segments = paragraphs(words)))
    }

    private suspend fun jobs() {
        graph.settings.update { it.copy(planEnabled = true) }
        val dao = graph.library.dao
        val id = dao.insert(Job(memoId = "c2", type = JobType.TRANSCRIBE, mode = JobMode.WINDOW, state = JobState.RUNNING, progressMs = 1_340_000, createdAt = 1))
        dao.setJobState(id, JobState.RUNNING)
        dao.insert(Job(memoId = "s2", type = JobType.TRANSCRIBE, mode = JobMode.WINDOW, createdAt = 2))
        dao.insert(Job(memoId = "h1", type = JobType.TRANSCRIBE, mode = JobMode.WINDOW, createdAt = 3))
    }

    private fun show(vararg keys: NavKey) = rule.setContent { App(graph, stack = rememberNavBackStack(LibraryKey, *keys)) }

    private fun shot(name: String) {
        // Baza i rozpakowywanie tekstów pracują na innych wątkach.
        repeat(6) { rule.waitForIdle(); Thread.sleep(60) }
        captureScreenRoboImage("build/outputs/roborazzi/$prefix$name.png")
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> force(owner: Any, type: Class<*>, value: T) {
        val field = type.getDeclaredField("_state").apply { isAccessible = true }
        (field.get(owner) as MutableStateFlow<T>).value = value
    }

    @Before fun reset(): Unit = runBlocking {
        ApplicationProvider.getApplicationContext<DyktafonApp>().graph.settings.update { Settings(style = style, checkUpdates = false) }
    }

    @Before fun time() = java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Warsaw"))

    @Test fun pusta() {
        graph = ApplicationProvider.getApplicationContext<DyktafonApp>().graph
        show()
        shot("00-pusta")
        rule.onNodeWithText(if (style == Style.MODERN) "Na razie cisza" else "Pusta półka").assertIsDisplayed()
    }

    /** W nowym stylu pudełka mają własny ekran. */
    private fun shelf() {
        if (style != Style.MODERN) return
        rule.onNodeWithText("Pudełka").performClick()
        shot("01b-pudelka")
    }

    @Test fun biblioteka() { seed(); show(); shot("01-biblioteka"); shelf(); rule.onAllNodesWithText("Biologia").onFirst().performClick(); shot("02-pudelko") }

    @Test fun kaseta() {
        seed()
        runBlocking { lecture("c1") }
        show(CassetteKey(cells))
        shot("03-kaseta")
        // Oba nagrania widać naraz, mimo że pierwsze ma tekst na 87 minut.
        rule.onNodeWithText("Wykład 1, 16 grudnia").assertIsDisplayed()
        rule.onNodeWithText("Wykład 2, 21 grudnia").assertIsDisplayed()
        force(graph.player, TapePlayer::class.java, PlayerState(queue = listOf("c1", "c2"), memoId = "c1", positionMs = 9_000))
        shot("03b-kaseta-gra")
        rule.onNodeWithContentDescription("Opcje: Wykład 1, 16 grudnia").performClick()
        shot("04-menu-nagrania")
        rule.onNodeWithText("Przenieś na inną kasetę").performClick()
        shot("05-przenoszenie")
        rule.onNodeWithText("Genetyka").performClick()
        rule.waitUntil(5000) { runBlocking { graph.library.dao.memo("c1") }?.cassetteId != cells }
        shot("06-przeniesione")
    }

    @Test fun nagranieZDlugimTekstem() {
        seed()
        runBlocking { lecture("c1") }
        show(CassetteKey(cells))
        shot("tmp")
        rule.onNodeWithText("Wykład 1, 16 grudnia").performClick()
        shot("50-nagranie")
        val list = rule.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("1:25:0", substring = true))
        shot("51-spis-koniec")
        list.performScrollToNode(hasText("10:06", substring = true))
        rule.onNodeWithText("10:06", substring = true).performClick()
        shot("52-czesc-otwarta")
        rule.onNodeWithContentDescription("Szukaj w nagraniu").performClick()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("fermentac")
        shot("53-szukanie-w-nagraniu")
        rule.onNodeWithText("Znalezione fragmenty:", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText("fermentac", substring = true)[2].performClick()
        shot("54-po-znalezieniu")
        rule.onNodeWithContentDescription("Szukaj w nagraniu").assertIsDisplayed()
        // Taśma dojechała do pełnej godziny: jej część otwiera się sama i świeci słowo.
        force(graph.player, TapePlayer::class.java, PlayerState(queue = listOf("c1", "c2"), memoId = "c1", positionMs = 3_601_000))
        shot("tmp")
        list.performScrollToNode(hasText("1:00:0", substring = true))
        shot("55-gra")
        // Odtwarzacz przeszedł na kolejne nagranie, a ekran razem z nim.
        force(graph.player, TapePlayer::class.java, PlayerState(queue = listOf("c1", "c2"), memoId = "c2", positionMs = 500))
        shot("56-nastepne")
        rule.onNodeWithContentDescription("Opcje: Wykład 2, 21 grudnia").assertIsDisplayed()
        rule.onNodeWithContentDescription("Poprzednie nagranie").performClick()
        shot("tmp")
        rule.onNodeWithContentDescription("Opcje: Wykład 1, 16 grudnia").assertIsDisplayed()
        rule.onNodeWithContentDescription("Wstecz").performClick()
        shot("tmp")
        rule.onNodeWithText("Komórka i energia").assertIsDisplayed()
    }

    /** Dotychczasowy model działa, dopóki nie ma polskiego, a ponowna transkrypcja obejmuje całą kasetę. */
    @Test fun wyborModeluIOdNowa() {
        seed(models = false)
        if (!WorkManager.isInitialized()) WorkManager.initialize(ApplicationProvider.getApplicationContext(), Configuration.Builder().setExecutor { }.build())
        fun put(spec: ModelSpec) = spec.files.forEach { f ->
            RandomAccessFile(graph.models.file(spec, f.name).apply { parentFile!!.mkdirs() }, "rw").use { it.setLength(f.bytes) }
        }
        assertEquals(null, graph.models.speech)
        put(ModelSpec.SPEECH)
        assertEquals(ModelSpec.SPEECH, graph.models.speech)
        put(ModelSpec.POLISH)
        assertEquals(ModelSpec.POLISH, graph.models.speech)
        show(CassetteKey(cells))
        shot("tmp")
        rule.onNodeWithContentDescription("Więcej").performClick()
        rule.onNodeWithText("Transkrybuj wszystko od nowa w nocy").performScrollTo().performClick()
        shot("59-od-nowa")
        rule.onNodeWithText("Od nowa").performClick()
        rule.waitUntil(5000) { runBlocking { graph.library.dao.queue().first() }.map { it.job.memoId }.toSet() == setOf("c1", "c2") }
        shot("60-kaseta-w-kolejce")
    }

    @Test fun krotkieNagranieBezSpisu() {
        seed()
        show(MemoKey("c1"))
        shot("57-krotkie")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Dzisiaj zajmiemy się", substring = true))
        rule.onNodeWithText("Dzisiaj zajmiemy się", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText("Rozwiń wszystko").assertCountEquals(0)
    }

    @Test fun nagrywanie() {
        seed()
        force(
            graph.recorder, Recorder::class.java,
            RecorderState(
                active = true, target = RecordTarget(biology, "Biologia", cells, "Komórka i energia", 3, Slot(boxId = biology, day = 3, startMin = 0, endMin = 1439, place = "Aula 2")), elapsedMs = 1_520_000,
                bytes = 4_600_000, rmsDb = -24f, peakDb = -7f, marks = listOf(1, 2),
            ),
        )
        rule.mainClock.autoAdvance = false
        show()
        // Głośność zmienia się jak przy mówieniu, żeby fala miała co rysować.
        val voice = graph.recorder.state.value
        repeat(170) { i ->
            force(graph.recorder, Recorder::class.java, voice.copy(rmsDb = if (i in 70..84) -52f else -40f + 28 * abs(sin(i * 0.9f) * sin(i * 0.23f + 1))))
            rule.mainClock.advanceTimeBy(48)
            if (i % 8 == 0) Thread.sleep(30)
        }
        captureScreenRoboImage("build/outputs/roborazzi/${prefix}07-nagrywanie.png")
        force(graph.recorder, Recorder::class.java, RecorderState())
    }

    @Test fun poprawDzwiek() {
        seed()
        // Zlecenia mają tylko trafić do kolejki: praca z modelem wymaga prawdziwego telefonu.
        if (!WorkManager.isInitialized()) WorkManager.initialize(ApplicationProvider.getApplicationContext(), Configuration.Builder().setExecutor { }.build())
        show(CassetteKey(cells))
        shot("tmp")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Opcje: Wykład 2, 21 grudnia"))
        rule.onNodeWithContentDescription("Opcje: Wykład 2, 21 grudnia").performClick()
        shot("tmp")
        rule.onNodeWithText("Popraw dźwięk").performClick()
        shot("40-popraw")
        fun memo() = runBlocking { graph.library.dao.memo("c2") }!!
        rule.onNodeWithText("Popraw jednym dotknięciem").performClick()
        rule.waitUntil(5000) { memo().sound == TonePreset.SPEECH.tone && runBlocking { graph.library.dao.job("c2", JobType.CLEAN) } != null }
        rule.onNodeWithText("Zegarek").performScrollTo().performClick()
        rule.waitUntil(5000) { memo().sound == TonePreset.WATCH.tone }
        rule.onNodeWithContentDescription("Wyrazistość, 3 kHz").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(9f) }
        rule.waitUntil(5000) { memo().sound?.clarity == 9 }
        assertEquals(TonePreset.WATCH.tone.copy(clarity = 9), memo().sound)
        shot("41-korektor")
        rule.onNodeWithText("Wyłączony").performScrollTo().performClick()
        rule.waitUntil(5000) { memo().tone == null }
    }

    /** Fala na liście odtwarza, dotknięcie obok otwiera nagranie. */
    @Test fun ostatnie() {
        if (style != Style.MODERN) return
        seed()
        runBlocking { jobs() }
        force(graph.player, TapePlayer::class.java, PlayerState(queue = listOf("p1"), memoId = "p1", positionMs = 70_000))
        show()
        shot("42-lista-gra")
        rule.onNodeWithText("Nagranie 1, 20 grudnia").performTouchInput { click(Offset(width * 0.3f, height * 0.16f)) }
        shot("43-po-otwarciu")
        rule.onNodeWithContentDescription("Opcje: Nagranie 1, 20 grudnia").assertIsDisplayed()
    }

    @Test fun plan() {
        seed()
        show(PlanKey)
        shot("08-plan-reczny")
        runBlocking { jobs() }
        shot("09-plan-noc")
    }

    @Test fun terminy() {
        seed()
        show(SlotsKey)
        shot("10-terminy")
        rule.onNodeWithContentDescription("Dodaj termin").performClick()
        shot("11-nowy-termin")
        rule.onNodeWithText("Dodaj").performClick()
        rule.waitUntil(5000) { runBlocking { graph.library.dao.slots().first().size } == 4 }
    }

    @Test fun szukanie() {
        seed()
        show(SearchKey())
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("glikoliz")
        Thread.sleep(300)
        rule.waitUntil(5000) { rule.onAllNodesWithText("Wykład 1, 16 grudnia").fetchSemanticsNodes().isNotEmpty() }
        shot("12-szukanie")
        rule.onNodeWithText("Wykład 1, 16 grudnia").performClick()
        shot("58-z-szukania")
        rule.onNodeWithText("Znalezione fragmenty: 1").assertIsDisplayed()
    }

    @Test fun ustawienia() { seed(models = false); show(SettingsKey); shot("13-ustawienia") }

    @Test fun grupyUstawien() {
        seed(models = false)
        show(SettingsKey)
        shot("tmp")
        SettingsGroup.entries.forEach { group ->
            rule.onNodeWithText(group.title).performScrollTo().performClick()
            shot("30-${group.name.lowercase()}")
            rule.onNodeWithContentDescription("Wstecz").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText("Ustawienia").assertIsDisplayed()
    }

    @Test fun folderyInnychAplikacji() {
        seed()
        FakeDocuments.install(
            (1..24).map { FakeDocuments.Doc("Nagrania z zegarka/Notatka $it.m4a", "audio/mp4", 9_400_000L + it, 1_760_000_000_000 + it) } +
                FakeDocuments.Doc("Standard Recordings/x.txt", "text/plain", 1, 1),
        )
        val id = runBlocking {
            graph.folders.add(FakeDocuments.tree("Standard Recordings"))
            graph.folders.add(FakeDocuments.tree("Nagrania z zegarka"))
        }
        show(SettingsGroupKey(SettingsGroup.FOLDERS))
        rule.waitUntil(5000) { rule.onAllNodesWithText("Do wczytania: 24 nagrania, 226 MB").fetchSemanticsNodes().isNotEmpty() }
        shot("33-foldery")
        rule.onNodeWithText("Nagrania z zegarka").performClick()
        shot("34-folder")
        rule.onNodeWithText("Wczytuj nowe po otwarciu").performClick()
        rule.waitUntil(5000) { runBlocking { graph.library.dao.sourceFolder(id) }!!.auto }
        rule.onNodeWithText("Odłącz folder").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Nagrania z zegarka").fetchSemanticsNodes().isEmpty() }
        assertEquals(1, runBlocking { graph.library.dao.sourceFolders().first() }.size)
    }

    @Test fun koloryZTapety() {
        seed()
        show(SettingsGroupKey(SettingsGroup.LOOK))
        shot("tmp")
        rule.onNodeWithText("Kolory systemowe").performClick()
        rule.waitUntil(5000) { runBlocking { graph.settings.flow.first() }.systemColors }
        shot("31-kolory-systemowe")
        rule.onNodeWithContentDescription("Wstecz").performClick()
        shot("32-kolory-biblioteka")
    }

    @Test fun aktualizacja() {
        seed()
        // Zajęte sprawdzanie blokuje prawdziwe zapytanie do sieci.
        val release = Release("2.4.0", "- Widżet z przyciskiem nagrywania.\n- Szybsze wyszukiwanie w tekstach.", "", 27_600_000, "")
        force(graph.updater, Updater::class.java, UpdateState(release, checking = true))
        show()
        shot("17-nowa-wersja")
        rule.onNodeWithText("Nowa wersja 2.4.0").performClick()
        shot("18-aktualizacja")
        force(graph.updater, Updater::class.java, UpdateState(release, progress = 0.4f))
        rule.onNodeWithText("Anuluj pobieranie, 40%").assertIsDisplayed()
        force(graph.updater, Updater::class.java, UpdateState(release, checking = true))
        rule.waitForIdle()
        rule.onNodeWithText("Pomiń tę wersję").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Nowa wersja 2.4.0").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithContentDescription("Ustawienia").performClick()
        shot("tmp")
        rule.onNodeWithText("Aktualizacje").performScrollTo().performClick()
        shot("19-ustawienia-wersja")
    }

    @Test fun nowePudelko() { seed(); show(); shot("tmp"); shelf(); rule.onNodeWithText("Nowe pudełko").performClick(); shot("14-nowe-pudelko") }

    private fun row(title: String): SemanticsNodeInteraction {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title))
        return rule.onNodeWithText(title)
    }

    private fun drag(title: String, by: Float) = row(title).performTouchInput {
        val step = rule.density.run { 412.dp.toPx() } * by / 10
        down(center)
        repeat(10) { moveBy(Offset(step, 0f)) }
        up()
    }

    private fun onTape() = runBlocking { graph.library.dao.memosIn(cells).first().size }

    @Test fun gestNagrania() {
        seed()
        show(CassetteKey(cells))
        shot("tmp")
        val before = onTape()
        drag("Wykład 2, 21 grudnia", -0.12f)
        shot("tmp")
        assertEquals("krótkie przeciągnięcie nic nie robi", before, onTape())
        drag("Wykład 2, 21 grudnia", 0.6f)
        shot("tmp")
        rule.onNodeWithText("Genetyka").performClick()
        rule.waitUntil(5000) { runBlocking { graph.library.dao.memo("c2") }?.cassetteId != cells }
        drag("Wykład 1, 16 grudnia", -0.6f)
        rule.waitUntil(5000) { onTape() == before - 2 }
        rule.onNodeWithText("Cofnij").performClick()
        rule.waitUntil(5000) { onTape() == before - 1 }
        shot("tmp")
        row("Wykład 1, 16 grudnia").assertIsDisplayed()
    }

    @Test fun gestKasetyITerminu() {
        seed()
        show(SlotsKey)
        shot("tmp")
        drag("Remont biura", -0.6f)
        rule.waitUntil(5000) { runBlocking { graph.library.dao.slots().first().size } == 2 }
        rule.onNodeWithContentDescription("Wstecz").performClick()
        shot("tmp")
        shelf()
        rule.onAllNodesWithText("Biologia").onFirst().performClick()
        shot("tmp")
        drag("Ekologia", -0.6f)
        rule.waitUntil(5000) { rule.onAllNodesWithText("Kaseta w koszu").fetchSemanticsNodes().isNotEmpty() }
        shot("tmp")
        rule.onAllNodesWithText("Ekologia").assertCountEquals(0)
    }

    @Test fun gestWTrakcie() {
        seed()
        show(CassetteKey(cells))
        shot("tmp")
        row("Wykład 2, 21 grudnia").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(-rule.density.run { 18.dp.toPx() }, 0f)) }
        }
        shot("15-gest")
    }

    @Test fun zmianaStylu() {
        seed()
        show(SettingsGroupKey(SettingsGroup.LOOK))
        shot("tmp")
        val other = Style.entries.first { it != style }
        rule.onNodeWithText(other.label).performClick()
        rule.waitUntil(5000) { runBlocking { graph.settings.flow.first() }.style == other }
        shot("16-po-zmianie")
        assertEquals(other == Style.MODERN, pl.jack4b.dyktafon.ui.theme.Deck.modern)
    }

    /** Duża czcionka systemowa nie może rozwalić układu. */
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 1.3f)
    fun duzaCzcionka() { seed(); show(); shot("20-duza-biblioteka"); shelf(); rule.onAllNodesWithText("Biologia").onFirst().performClick(); shot("21-duza-pudelko"); rule.onAllNodesWithText("Komórka i energia").onFirst().performClick(); shot("22-duza-kaseta"); runBlocking { lecture("c1") }; rule.onNodeWithText("Wykład 1, 16 grudnia").performClick(); shot("23-duze-nagranie") }
}

@Config(application = DyktafonApp::class, qualifiers = "w412dp-h901dp-notnight-xhdpi")
class ModernScreenshotTest : ScreenshotTest() {
    override val style = Style.MODERN
    override val prefix = "m-"
}

@Config(application = DyktafonApp::class, qualifiers = "w412dp-h901dp-night-xhdpi")
class ModernDarkScreenshotTest : ScreenshotTest() {
    override val style = Style.MODERN
    override val prefix = "d-"
}
