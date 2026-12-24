package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import pl.jack4b.dyktafon.audio.Tone
import pl.jack4b.dyktafon.audio.TonePreset
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.Segmented
import pl.jack4b.dyktafon.ui.deck.TapeStrip
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

/** Odszumianie modelem i korektor mowy. Suwaki słychać od razu, a oryginał zawsze zostaje. */
@Composable
fun ImproveSheet(id: String, actions: MemoActions, onClose: () -> Unit) {
    val ui = LocalUi.current
    val graph = ui.graph
    val dao = graph.library.dao
    val loaded by remember(id) { dao.watch(id) }.collectAsStateWithLifecycle(null)
    val memo = loaded ?: return
    val job = dao.queue().let { flow -> remember { flow } }.collectAsStateWithLifecycle(emptyList()).value
        .firstOrNull { it.job.memoId == id && it.job.type == JobType.CLEAN }?.job
    val player = graph.player.state.collectAsStateWithLifecycle()
    var tone by remember { mutableStateOf(memo.sound ?: Tone()) }
    var original by remember { mutableStateOf(false) }
    val here = player.value.memoId == id

    DisposableEffect(Unit) { onDispose { graph.player.compare(false) } }

    fun hear(next: Tone) {
        tone = next
        graph.player.refresh(memo.copy(tone = next.encode()))
        if (original) {
            original = false
            graph.player.compare(false)
        }
    }
    fun save(next: Tone = tone) {
        hear(next)
        ui.launch { dao.setTone(id, next.takeIf { !it.isFlat }?.encode()) }
    }
    fun play(ms: Long) = graph.player.play(listOf(memo.copy(tone = tone.encode())), id, ms, memo.title)

    Sheet("Popraw dźwięk", onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            TapeStrip(listOf(memo.durationMs to memo.peaks), { if (here) player.value.positionMs else 0 }, ::play, gap = Deck.Panel)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                val playing = here && player.value.playing
                FlatButton(
                    if (playing) "Pauza" else "Posłuchaj", { if (here) graph.player.toggle() else play(0) },
                    Modifier.weight(0.42f), filled = true, height = 52.dp,
                )
                Segmented(
                    listOf(true to "Przed", false to "Po"), original,
                    { original = it; graph.player.compare(it) }, Modifier.weight(0.58f), onSheet = true,
                )
            }
            if (!memo.improved && job == null) {
                FlatButton(
                    "Popraw jednym dotknięciem",
                    { save(TonePreset.SPEECH.tone); actions.request(listOf(id), JobType.CLEAN, JobMode.NOW) },
                    Modifier.fillMaxWidth().padding(top = 8.dp), height = 52.dp,
                )
            }

            Title("Szum w tle")
            Noise(
                memo, job?.state, if (memo.durationMs > 0) ((job?.progressMs ?: 0) * 100 / memo.durationMs).toInt().coerceAtMost(100) else 0,
                job?.error, job?.mode == JobMode.WINDOW,
                onStart = { actions.request(listOf(id), JobType.CLEAN, it) },
                onCancel = { ui.launch { job?.let { graph.processing.cancel(it.id) } } },
                onDrop = {
                    ui.launch {
                        graph.player.refresh(memo.copy(cleanName = null)).join()
                        graph.library.dropClean(memo)
                    }
                },
            )

            Title("Korektor mowy")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                FlatButton("Wyłączony", { save(Tone()) }, filled = tone.isFlat, height = 44.dp)
                TonePreset.entries.forEach { p -> FlatButton(p.label, { save(p.tone) }, filled = tone == p.tone, height = 44.dp) }
                if (!tone.isFlat && TonePreset.entries.none { it.tone == tone }) FlatButton("Własny", {}, filled = true, height = 44.dp)
            }
            Spacer(Modifier.height(10.dp))
            // Suwak zaczyna od 50 Hz: niżej w mowie nic nie ma, więc lewy koniec znaczy „nie wycinaj”.
            Dial("Wytnij dudnienie", if (tone.rumbleHz == 0) "nie" else "poniżej ${tone.rumbleHz} Hz", tone.rumbleHz.coerceAtLeast(50), 50..200, 10, { hear(tone.copy(rumbleHz = if (it == 50) 0 else it)) }, { save() })
            Dial("Mulenie, 300 Hz", db(tone.mud), tone.mud, -12..12, 1, { hear(tone.copy(mud = it)) }, { save() })
            Dial("Wyrazistość, 3 kHz", db(tone.clarity), tone.clarity, -12..12, 1, { hear(tone.copy(clarity = it)) }, { save() })
            Dial("Góra, od 7 kHz", db(tone.air), tone.air, -12..12, 1, { hear(tone.copy(air = it)) }, { save() })
            Dial("Wyrównaj głośność", if (tone.level == 0) "nie" else "${tone.level}%", tone.level, 0..100, 5, { hear(tone.copy(level = it)) }, { save() })
            Text(
                "Zmiany słychać od razu podczas odtwarzania. Transkrypcja dalej korzysta z oryginału, bo na nim myli się najmniej.",
                Modifier.padding(top = 6.dp), color = Deck.Dim, style = Type.Small,
            )
        }
    }
}

private fun db(v: Int) = if (v > 0) "+$v dB" else if (v < 0) "−${-v} dB" else "0 dB"

@Composable
private fun Title(text: String) = SectionTitle(text, Modifier.padding(top = 22.dp, bottom = 8.dp))

@Composable
private fun Noise(
    memo: Memo, state: JobState?, percent: Int, error: String?, night: Boolean,
    onStart: (JobMode) -> Unit, onCancel: () -> Unit, onDrop: () -> Unit,
) {
    val text = when {
        state == JobState.RUNNING -> "Odszumiam, $percent%"
        state == JobState.QUEUED -> if (night) "Odszumi się w nocy" else "Czeka w kolejce"
        state == JobState.FAILED -> error ?: "Nie udało się"
        memo.cleanName != null -> "Odszumione. Oryginał (${size(memo.sizeBytes)}) zostaje obok."
        else -> "Model ścisza tło o 9 dB i zostawia głos. Długi wykład może zająć kilkadziesiąt minut, telefonu można wtedy używać."
    }
    Text(text, color = if (state == JobState.FAILED) Deck.Rec else if (state != null) Deck.Vfd else Deck.Dim, style = Type.Small)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        when {
            state == JobState.RUNNING || state == JobState.QUEUED -> FlatButton("Anuluj", onCancel, Modifier.weight(1f))
            memo.cleanName != null -> FlatButton("Usuń odszumioną wersję", onDrop, Modifier.weight(1f))
            else -> {
                FlatButton("Odszum teraz", { onStart(JobMode.NOW) }, Modifier.weight(1f))
                FlatButton("Odszum w nocy", { onStart(JobMode.WINDOW) }, Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dial(label: String, shown: String, value: Int, range: IntRange, step: Int, onChange: (Int) -> Unit, onDone: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
        Text(label, color = Deck.Ink, style = Type.Strong)
        Text(shown, color = Deck.Dim, style = Type.Strong)
    }
    val colors = SliderDefaults.colors(thumbColor = Deck.Vfd, activeTrackColor = Deck.Vfd, inactiveTrackColor = Deck.Raised)
    val state = remember { SliderState(value.toFloat(), trackRange = range.first.toFloat()..range.last.toFloat()) }
    // Gotowe ustawienie przesuwa suwaki spoza nich samych.
    SideEffect { if (state.value != value.toFloat()) state.value = value.toFloat() }
    Slider(
        state, { onChange((it / step).roundToInt() * step) },
        Modifier.semantics { contentDescription = label; stateDescription = shown }, onValueChangeFinished = onDone, colors = colors,
        // Decybele rosną i maleją od środka, reszta od lewej.
        track = { if (range.first < 0) SliderDefaults.CenteredTrack(it, colors = colors) else SliderDefaults.Track(it, colors = colors) },
    )
}
