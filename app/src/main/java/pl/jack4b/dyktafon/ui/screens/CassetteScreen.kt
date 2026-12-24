@file:OptIn(ExperimentalFoundationApi::class)

package pl.jack4b.dyktafon.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.ai.SummaryText
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.data.Swipe
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.MemoKey
import pl.jack4b.dyktafon.ui.counter
import pl.jack4b.dyktafon.ui.date
import pl.jack4b.dyktafon.ui.deck.BigTitle
import pl.jack4b.dyktafon.ui.deck.CassetteArt
import pl.jack4b.dyktafon.ui.deck.Digits
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.TapeStrip
import pl.jack4b.dyktafon.ui.deck.TextAction
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.Vfd
import pl.jack4b.dyktafon.ui.deck.VfdText
import pl.jack4b.dyktafon.ui.deck.rememberReelAngle
import pl.jack4b.dyktafon.ui.deck.swipeToSkip
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.importAudio
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.shareAudio
import pl.jack4b.dyktafon.ui.shareTranscripts
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

@Composable
fun CassetteScreen(id: Long?, newest: Boolean = false) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val graph = ui.graph
    val library = graph.library
    val loaded by remember(id) { library.dao.memosIn(id) }.collectAsStateWithLifecycle(null)
    val memos = loaded.orEmpty()
    val tapes by library.dao.cassettes().collectAsStateWithLifecycle(null)
    val boxes by library.dao.boxes().collectAsStateWithLifecycle(emptyList())
    val queue by library.dao.queue().collectAsStateWithLifecycle(emptyList())
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val player = graph.player.state.collectAsStateWithLifecycle()
    val cassette = tapes?.firstOrNull { it.cassette.id == id }?.cassette
    val color = if (Deck.modern) Deck.label(cassette?.color ?: 7) else Deck.Vfd
    val title = cassette?.title ?: if (id == null) "Nieposegregowane" else ""
    val box = boxes.firstOrNull { it.id == cassette?.boxId }

    var selected by remember { mutableStateOf(emptySet<String>()) }
    var menu by remember { mutableStateOf(false) }
    val actions = rememberMemoActions()
    var editing by remember { mutableStateOf(false) }
    var boxing by remember { mutableStateOf(false) }
    var again by remember { mutableStateOf(false) }

    LaunchedEffect(tapes) { if (id != null && tapes != null && cassette == null) ui.back() }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }

    val here by remember(memos) { derivedStateOf { memos.any { it.id == player.value.memoId } } }
    val playing by remember(memos) { derivedStateOf { player.value.playing && here } }
    val angle = rememberReelAngle(playing && !Deck.modern, player.value.speed)
    val starts = remember(memos) { memos.runningFold(0L) { a, m -> a + m.durationMs } }
    val total = starts.lastOrNull() ?: 0L
    val position by rememberUpdatedState {
        val i = memos.indexOfFirst { it.id == player.value.memoId }
        if (i < 0) 0L else starts[i] + player.value.positionMs
    }

    fun playAt(memo: Memo, ms: Long = 0) = graph.player.play(memos, memo.id, ms, title)
    val request = actions::request
    fun swipe(what: Swipe, m: Memo) = actions.swipe(what, m.id, id, m.transcript != null)
    fun skip(by: Int) {
        val at = memos.indexOfFirst { it.id == player.value.memoId }
        memos.getOrNull(if (at < 0) 0 else at + by)?.let { playAt(it) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) graph.scope.launch { importAudio(context.applicationContext, graph, uris, id) }
    }

    val list = rememberLazyListState()
    var scrolled by remember { mutableStateOf(false) }
    val scrolledPastTitle by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    LaunchedEffect(memos) {
        if (scrolled || memos.isEmpty()) return@LaunchedEffect
        scrolled = true
        if (newest) list.scrollToItem(memos.size)
    }

    Screen {
        if (selected.isEmpty()) {
            // W nowym stylu tytuł jest pierwszym wierszem listy i wraca na pasek, gdy odjedzie.
            TopBar(if (Deck.modern && !scrolledPastTitle) "" else title, { ui.back() }, hand = true, compact = true) { IconKey(Icons.More, "Więcej", { menu = true }) }
        } else {
            TopBar("Zaznaczono ${selected.size}", { selected = emptySet() }, compact = true) {
                Text("Wszystkie", Modifier.clip(RoundedCornerShape(5.dp)).clickable { selected = memos.map { it.id }.toSet() }.padding(12.dp), color = Deck.Vfd, style = Type.Strong)
            }
        }
        if (memos.isNotEmpty() && !Deck.modern) {
            Vfd(Modifier.padding(horizontal = 14.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Digits(counter(position()), 30)
                        val index = memos.indexOfFirst { it.id == player.value.memoId }
                        VfdText(if (index >= 0) "${index + 1} z ${memos.size}" else duration(total))
                    }
                    Spacer(Modifier.height(8.dp))
                    TapeStrip(
                        memos.map { it.durationMs to it.peaks }, { position() },
                        { ms ->
                            val i = (starts.indexOfLast { it <= ms }).coerceIn(memos.indices)
                            playAt(memos[i], ms - starts[i])
                        },
                        marks = memos.flatMapIndexed { i, m -> m.marks.map { starts[i] + it } },
                    )
                }
            }
        }
        LazyColumn(Modifier.weight(1f), list, contentPadding = if (Deck.modern) PaddingValues(start = 24.dp, end = 16.dp, bottom = 24.dp) else PaddingValues(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 24.dp)) {
            if (Deck.modern) item(key = "title") {
                Column(Modifier.padding(top = 6.dp, bottom = 14.dp)) {
                    BigTitle(title)
                    if (memos.isNotEmpty()) Text(
                        listOfNotNull(box?.title, recordings(memos.size), duration(total)).joinToString(", "),
                        Modifier.padding(top = 6.dp), color = Deck.Dim, style = Type.Small,
                    )
                }
            } else item(key = "tape") {
                Box(Modifier.swipeToSkip({ skip(-1) }, { skip(1) }).fillMaxWidth().padding(end = 8.dp, bottom = 12.dp), Alignment.Center) {
                    CassetteArt(
                        title, cassette?.color ?: 7, Modifier.width(230.dp), note = box?.title.orEmpty(),
                        progress = { if (total == 0L) 0f else position().toFloat() / total }, angle = { angle.floatValue },
                    )
                }
            }
            if (loaded?.isEmpty() == true) {
                item { Text("Tu jeszcze nic nie ma. ${if (Deck.modern) "Dotknij czerwonej kropki" else "Naciśnij czerwony klawisz"} i mów.", Modifier.padding(end = 8.dp), color = Deck.Dim, style = Type.Body) }
            }
            items(memos, key = { it.id }) { m ->
                SwipeRow(
                    if (selected.isEmpty()) swipe(settings.swipeLeft, m) else null,
                    if (selected.isEmpty()) swipe(settings.swipeRight, m) else null,
                    Modifier.animateItem(),
                ) {
                    val current by remember(m.id) { derivedStateOf { player.value.memoId == m.id } }
                    MemoRow(
                        m, queue.firstOrNull { it.job.memoId == m.id }?.job, m.id in selected, selected.isNotEmpty(), current, current && playing, color,
                        onClick = {
                            if (selected.isEmpty()) ui.open(MemoKey(m.id)) else selected = if (m.id in selected) selected - m.id else selected + m.id
                        },
                        onLong = { selected = selected + m.id },
                        onMenu = { actions.menu(m) },
                        onPlay = { if (current) graph.player.toggle() else playAt(m) },
                        onTranscribe = { request(listOf(m.id), JobType.TRANSCRIBE, JobMode.NOW) },
                    )
                }
            }
        }
        if (selected.isEmpty()) {
            if (Deck.modern && memos.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                TapeStrip(
                    memos.map { it.durationMs to it.peaks }, { position() },
                    { ms ->
                        val i = (starts.indexOfLast { it <= ms }).coerceIn(memos.indices)
                        playAt(memos[i], ms - starts[i])
                    },
                    marks = memos.flatMapIndexed { i, m -> m.marks.map { starts[i] + it } }, done = color,
                )
                Row(Modifier.fillMaxWidth().swipeToSkip({ skip(-1) }, { skip(1) }).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.SpaceBetween) {
                    Text(duration(position()), color = Deck.Ink, style = Type.Strong)
                    val index = memos.indexOfFirst { it.id == player.value.memoId }
                    if (memos.size > 1 && index >= 0) Text("${index + 1} z ${memos.size}", color = Deck.Dim, style = Type.Small)
                    Text(duration(total), color = Deck.Dim, style = Type.Strong)
                }
            }
            KeyBar {
                PianoKey("Przewiń do tyłu", { if (here) graph.player.back() }, icon = Icons.Rewind, enabled = memos.isNotEmpty())
                PianoKey(
                    if (playing) "Pauza" else "Odtwórz",
                    { if (here) graph.player.toggle() else memos.firstOrNull()?.let { playAt(it) } },
                    icon = if (playing) Icons.Pause else Icons.Play, held = playing, enabled = memos.isNotEmpty(), weight = 1.2f, look = KeyLook.MAIN,
                )
                PianoKey("Przewiń do przodu", { if (here) graph.player.forward() }, icon = Icons.Forward, enabled = memos.isNotEmpty())
                PianoKey("Prędkość", graph.player::cycleSpeed, text = "${player.value.speed.toString().removeSuffix(".0").replace('.', ',')}×", enabled = here)
                PianoKey(
                    "Nagraj na tę kasetę",
                    { ui.record(RecordTarget(box?.id, box?.title, id, cassette?.title, cassette?.color ?: 7)) },
                    icon = Icons.Record, look = KeyLook.RECORD, weight = 1.2f,
                )
            }
        } else {
            KeyBar {
                PianoKey("Przenieś", { actions.move(selected.toList(), id) }, text = "Przenieś", weight = 1.2f)
                PianoKey("Transkrybuj w nocy", {
                    request(memos.filter { it.id in selected && it.transcript == null }.map { it.id }, JobType.TRANSCRIBE, JobMode.WINDOW)
                    selected = emptySet()
                }, text = "W nocy")
                PianoKey("Udostępnij", { ui.launch { shareAudio(context, graph, memos.filter { it.id in selected }); selected = emptySet() } }, text = "Wyślij")
                PianoKey("Usuń", { actions.trash(selected.toList()); selected = emptySet() }, text = "Usuń", look = KeyLook.RECORD)
            }
        }
    }

    val untranscribed = memos.filter { it.transcript == null }.map { it.id }
    if (menu) MenuSheet(
        title.ifEmpty { "Kaseta" },
        listOfNotNull(
            MenuItem("Transkrybuj w nocy wszystkie bez tekstu") { request(untranscribed, JobType.TRANSCRIBE, JobMode.WINDOW) }.takeIf { untranscribed.isNotEmpty() },
            MenuItem("Transkrybuj teraz wszystkie bez tekstu") { request(untranscribed, JobType.TRANSCRIBE, JobMode.NOW) }.takeIf { untranscribed.isNotEmpty() },
            MenuItem("Transkrybuj wszystko od nowa w nocy") { again = true }.takeIf { memos.any { it.transcript != null } },
            MenuItem("Zaznacz nagrania") { selected = setOfNotNull(memos.firstOrNull()?.id) }.takeIf { memos.isNotEmpty() },
            MenuItem("Wczytaj pliki audio") { picker.launch(arrayOf("audio/*", "application/ogg")) },
            MenuItem("Udostępnij transkrypcje") { ui.launch { shareTranscripts(context, title, memos) } }.takeIf { memos.any { it.transcript != null } },
            MenuItem("Zmień nazwę i kolor") { editing = true }.takeIf { cassette != null },
            MenuItem("Przełóż do pudełka") { boxing = true }.takeIf { cassette != null },
            MenuItem("Usuń kasetę", danger = true) {
                ui.trashCassette(id!!)
            }.takeIf { cassette != null },
        ),
    ) { menu = false }

    if (again) ConfirmDialog(
        "Zrobić teksty od nowa?", "Nowe teksty zastąpią obecne, razem z ręcznymi poprawkami. Praca ruszy w nocy, według planu.", "Od nowa", { again = false },
    ) { request(memos.map { it.id }, JobType.TRANSCRIBE, JobMode.WINDOW) }
    actions.Sheets(cassette?.boxId) { selected = emptySet() }
    if (editing && cassette != null) CassetteEditor(cassette, { editing = false }) { t, c ->
        editing = false
        ui.launch { library.dao.update(cassette.copy(title = t, color = c)) }
    }
    if (boxing && cassette != null) BoxPicker({ boxing = false }) {
        boxing = false
        ui.launch { library.moveCassette(cassette.id, it) }
    }
}

/** Nagranie na kasecie: tytuł, dwie linijki tego, o czym jest, i stan. Cały tekst ma swój ekran. */
@Composable
private fun MemoRow(
    memo: Memo, job: Job?, checked: Boolean, selecting: Boolean, current: Boolean, playing: Boolean, color: Color,
    onClick: () -> Unit, onLong: () -> Unit, onMenu: () -> Unit, onPlay: () -> Unit, onTranscribe: () -> Unit,
) = Column {
    if (!Deck.modern) HorizontalDivider(Modifier.padding(end = 8.dp), color = Deck.Line)
    val accent = if (Deck.modern) color else Deck.Vfd
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(vertical = if (Deck.modern) 10.dp else 8.dp),
    ) {
        if (selecting) Box(Modifier.size(48.dp), Alignment.CenterStart) { Tick(checked) }
        else IconKey(
            if (playing) Icons.Pause else Icons.Play, "${if (playing) "Pauza" else "Odtwórz"}: ${memo.title}", onPlay,
            Modifier.offset(x = (-12).dp), tint = if (current) accent else Deck.Ink,
        )
        Column(Modifier.weight(1f).padding(top = 3.dp)) {
            Text(
                memo.title, color = if (current) accent else Deck.Ink,
                style = if (Deck.modern) Type.Hand.copy(fontSize = 21.sp, lineHeight = 27.sp) else Type.Strong.copy(fontSize = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(date(memo.createdAt), duration(memo.durationMs), "dźwięk poprawiony".takeIf { memo.improved }).joinToString(", "),
                color = Deck.Dim, style = Type.Small,
            )
            val gist = remember(memo) { gist(memo) }
            if (gist.isNotEmpty()) Text(gist, Modifier.padding(top = 4.dp), color = Deck.Ink, style = Type.Small.copy(lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                job != null -> Text(jobText(job, memo.durationMs), Modifier.padding(top = 4.dp), color = if (job.state == JobState.FAILED) Deck.Rec else accent, style = Type.Small)
                memo.transcript == null && !selecting -> TextAction("Transkrybuj", accent, onTranscribe, quiet = true)
            }
        }
        if (!selecting) IconKey(Icons.More, "Opcje: ${memo.title}", onMenu, tint = Deck.Dim)
    }
}

/** O czym jest nagranie: temat ze streszczenia, a bez niego początek tekstu. */
private fun gist(memo: Memo): String {
    val s = memo.summary?.let { SummaryText.parse(it) }
    return when {
        s != null -> listOf(s.title, s.body).filter { it.isNotEmpty() }.joinToString(". ")
        memo.transcript != null -> memo.searchText.take(200).replace('\n', ' ').ifEmpty { "Nie wykryto mowy." }
        else -> ""
    }
}
