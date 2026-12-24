@file:OptIn(ExperimentalFoundationApi::class)

package pl.jack4b.dyktafon.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.ai.ModelState
import pl.jack4b.dyktafon.ai.SummaryText
import pl.jack4b.dyktafon.audio.PlayerState
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.QueueItem
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Segment
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.data.Swipe
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.data.edited
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.SettingsGroup
import pl.jack4b.dyktafon.ui.SettingsGroupKey
import pl.jack4b.dyktafon.ui.counter
import pl.jack4b.dyktafon.ui.date
import pl.jack4b.dyktafon.ui.deck.BigTitle
import pl.jack4b.dyktafon.ui.deck.CassetteArt
import pl.jack4b.dyktafon.ui.deck.Digits
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.SwipeAction
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.TapeStrip
import pl.jack4b.dyktafon.ui.deck.TextAction
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.Vfd
import pl.jack4b.dyktafon.ui.deck.faded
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
import pl.jack4b.dyktafon.ui.verb

@Composable
fun CassetteScreen(id: Long?, openMemo: String?) {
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
    var paragraph by remember { mutableStateOf<Pair<Memo, Int>?>(null) }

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
    // Teksty całego semestru to megabajty: rozpakowujemy je poza wątkiem interfejsu i tylko po zmianie.
    val cache = remember { java.util.concurrent.ConcurrentHashMap<String, Pair<Memo, List<Line>>>() }
    val rows by produceState(emptyList<Line>(), memos) {
        value = withContext(Dispatchers.Default) {
            memos.flatMap { m -> cache[m.id]?.takeIf { it.first == m }?.second ?: rowsOf(m).also { cache[m.id] = m to it } }
        }
    }
    LaunchedEffect(rows) {
        if (scrolled || rows.isEmpty()) return@LaunchedEffect
        scrolled = true
        val i = if (openMemo != null) rows.indexOfFirst { it.memo.id == openMemo } else -1
        if (i > 0) list.scrollToItem(i + 1)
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
            itemsIndexed(rows, key = { _, r -> r.key }, contentType = { _, r -> r::class }) { _, row ->
                when (row) {
                    is Line.Head -> SwipeRow(
                        if (selected.isEmpty()) swipe(settings.swipeLeft, row.memo) else null,
                        if (selected.isEmpty()) swipe(settings.swipeRight, row.memo) else null,
                    ) { MemoHead(
                        row.memo, row.memo.id in selected, selected.isNotEmpty(), here && player.value.memoId == row.memo.id, color,
                        onClick = {
                            if (selected.isEmpty()) { if (player.value.memoId == row.memo.id) graph.player.toggle() else playAt(row.memo) } else selected = if (row.memo.id in selected) selected - row.memo.id else selected + row.memo.id
                        },
                        onLong = { selected = selected + row.memo.id },
                        onMenu = { actions.menu(row.memo) },
                    ) }
                    is Line.Text -> Paragraph(row.segment, row.memo.id, player, color, { playAt(row.memo, it) }) { paragraph = row.memo to row.index }
                    is Line.Summary -> SummaryCard(row.text, color)
                    is Line.Status -> StatusRow(
                        row.memo, queue.filter { it.job.memoId == row.memo.id },
                        color, { type, mode -> request(listOf(row.memo.id), type, mode) },
                        { job -> ui.launch { graph.processing.cancel(job) } },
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

    actions.Sheets(cassette?.boxId) { selected = emptySet() }
    if (editing && cassette != null) CassetteEditor(cassette, { editing = false }) { t, c ->
        editing = false
        ui.launch { library.dao.update(cassette.copy(title = t, color = c)) }
    }
    if (boxing && cassette != null) BoxPicker({ boxing = false }) {
        boxing = false
        ui.launch { library.moveCassette(cassette.id, it) }
    }
    paragraph?.let { (m, i) ->
        val transcript = remember(m.id, i) { Transcript.decode(m.transcript) }
        val segment = transcript?.segments?.getOrNull(i)
        if (segment == null) paragraph = null else TextDialog("Popraw tekst", segment.text, { paragraph = null }, multiline = true) { text ->
            ui.launch {
                val fixed = transcript.segments.toMutableList().also { it[i] = segment.edited(text) }.filter { it.words.isNotEmpty() }
                library.saveTranscript(m.id, transcript.copy(segments = fixed))
            }
        }
    }
}

/** Długie transkrypcje rozbijamy na akapity, żeby lista rysowała tylko to, co widać. */
private sealed interface Line {
    val memo: Memo
    val key: String

    data class Head(override val memo: Memo) : Line { override val key get() = "h${memo.id}" }
    data class Summary(override val memo: Memo, val text: SummaryText) : Line { override val key get() = "s${memo.id}" }
    data class Text(override val memo: Memo, val index: Int, val segment: Segment) : Line { override val key get() = "t${memo.id}$index" }
    data class Status(override val memo: Memo) : Line { override val key get() = "q${memo.id}" }
}

private fun rowsOf(memo: Memo): List<Line> = buildList {
    add(Line.Head(memo))
    memo.summary?.let { add(Line.Summary(memo, SummaryText.parse(it))) }
    Transcript.decode(memo.transcript)?.segments?.forEachIndexed { i, s -> add(Line.Text(memo, i, s)) }
    add(Line.Status(memo))
}

@Composable
private fun MemoHead(
    memo: Memo, checked: Boolean, selecting: Boolean, current: Boolean, color: Color,
    onClick: () -> Unit, onLong: () -> Unit, onMenu: () -> Unit,
) = Column {
    if (Deck.modern) Spacer(Modifier.height(10.dp)) else HorizontalDivider(Modifier.padding(end = 8.dp), color = Deck.Line)
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            Tick(checked)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                memo.title, color = if (Deck.modern && current) color else Deck.Ink,
                style = if (Deck.modern) Type.Hand.copy(fontSize = 21.sp, lineHeight = 27.sp) else Type.Strong.copy(fontSize = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(date(memo.createdAt), duration(memo.durationMs), size(memo.sizeBytes), "dźwięk poprawiony".takeIf { memo.improved }).joinToString(", "),
                color = Deck.Dim, style = Type.Small,
            )
        }
        if (!selecting) IconKey(Icons.More, "Opcje: ${memo.title}", onMenu, tint = Deck.Dim)
    }
}

@Composable
private fun SummaryCard(s: SummaryText, color: Color) = if (Deck.modern) Column(
    Modifier.fillMaxWidth().padding(end = 8.dp, top = 6.dp, bottom = 20.dp), Arrangement.spacedBy(8.dp),
) {
    if (s.title.isNotEmpty()) Text(s.title, color = color, style = Type.Strong)
    Text(s.body, color = Deck.Ink, style = Type.Body.copy(lineHeight = 26.sp, fontWeight = FontWeight.Normal))
    s.tasks.forEach {
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(12.dp)) {
            Box(Modifier.padding(top = 2.dp).size(17.dp).border(1.5.dp, color, RoundedCornerShape(5.dp)))
            Text(it, color = color, style = Type.Strong)
        }
    }
} else Column(
    Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp, bottom = 10.dp).clip(RoundedCornerShape(3.dp)).background(Deck.Paper).padding(14.dp),
    Arrangement.spacedBy(5.dp),
) {
    if (s.title.isNotEmpty()) Text(s.title, color = Deck.OnPaper, style = Type.Hand)
    Text(s.body, color = Deck.OnPaper, style = Type.Body.copy(fontSize = 16.sp, lineHeight = 23.sp))
    s.tasks.forEach { Text("▢  $it", color = Deck.OnPaper, style = Type.Strong) }
}

/** Akapit z podświetlonym słowem. Dotknięcie słowa odtwarza od niego, przytrzymanie poprawia tekst. */
@Composable
private fun Paragraph(segment: Segment, memoId: String, player: State<PlayerState>, color: Color, onSeek: (Long) -> Unit, onEdit: () -> Unit) {
    val offsets = remember(segment) { segment.words.runningFold(0) { at, w -> at + w.text.length + 1 } }
    // Pozycja zmienia się kilkanaście razy na sekundę, indeks słowa dużo rzadziej.
    val active by remember(segment, memoId) {
        derivedStateOf {
            val p = player.value
            if (p.memoId != memoId || p.positionMs !in segment.startMs..segment.endMs + 400) -1
            else segment.words.indexOfLast { it.startMs <= p.positionMs }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val edit by rememberUpdatedState(onEdit)
    Text(
        segment.text,
        Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 12.dp)
            .drawBehind {
                val l = layout ?: return@drawBehind
                val word = segment.words.getOrNull(active) ?: return@drawBehind
                val end = (offsets[active] + word.text.length).coerceAtMost(l.layoutInput.text.length)
                if (offsets[active] >= end) return@drawBehind
                val path = l.getPathForRange(offsets[active], end)
                // W nowym stylu słowo dostaje pas pod spodem, jak pociągnięcie zakreślaczem.
                if (Deck.modern) clipRect(top = path.getBounds().let { it.bottom - it.height * 0.46f }, bottom = path.getBounds().bottom - 4.dp.toPx()) { drawPath(path, faded(color)) }
                else drawPath(path, Deck.Vfd.copy(alpha = 0.34f))
            }
            .pointerInput(segment) {
                detectTapGestures(onLongPress = { edit() }) { at ->
                    val char = layout?.getOffsetForPosition(at) ?: return@detectTapGestures
                    segment.words.getOrNull(offsets.indexOfLast { it <= char }.coerceIn(segment.words.indices))?.let { seek(it.startMs) }
                }
            },
        color = Deck.Ink, style = Type.Body, onTextLayout = { layout = it },
    )
}

@Composable
private fun StatusRow(memo: Memo, jobs: List<QueueItem>, color: Color, onRequest: (JobType, JobMode) -> Unit, onCancel: (Long) -> Unit) = Column {
    jobs.forEach { JobLine(it.job, memo.durationMs, color, onRequest, onCancel) }
    val busy = jobs.any { it.job.type == JobType.TRANSCRIBE }
    if (memo.transcript == null && !busy) {
        val now = { onRequest(JobType.TRANSCRIBE, JobMode.NOW) }
        val night = { onRequest(JobType.TRANSCRIBE, JobMode.WINDOW) }
        if (Deck.modern) Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(28.dp)) {
            TextAction("Transkrybuj teraz", color, now)
            TextAction("W nocy", Deck.Dim, night)
        } else Row(Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            FlatButton("Transkrybuj teraz", now, Modifier.weight(1f), filled = true)
            FlatButton("Zaplanuj na noc", night, Modifier.weight(1f))
        }
    } else if (memo.transcript != null && memo.searchText.isEmpty()) {
        Text("Nie wykryto mowy.", Modifier.padding(bottom = 14.dp), color = Deck.Dim, style = Type.Small)
    } else {
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun JobLine(job: Job, durationMs: Long, color: Color, onRequest: (JobType, JobMode) -> Unit, onCancel: (Long) -> Unit) {
    val what = job.type.verb().replaceFirstChar(Char::titlecase)
    val text = when (job.state) {
        JobState.RUNNING -> if (job.type != JobType.SUMMARIZE && durationMs > 0) "$what: ${(job.progressMs * 100 / durationMs).coerceAtMost(100)}%" else "$what w toku"
        JobState.FAILED -> "$what: ${job.error ?: "nie udało się"}"
        JobState.QUEUED -> if (job.mode == JobMode.WINDOW) "$what w nocy" else "$what: czeka w kolejce"
    }
    val again = if (job.state == JobState.FAILED) "Ponów" else "Teraz"
    val canStart = job.state == JobState.FAILED || (job.state == JobState.QUEUED && job.mode == JobMode.WINDOW)
    Row(Modifier.fillMaxWidth().padding(end = 8.dp, bottom = if (Deck.modern) 2.dp else 12.dp), Arrangement.spacedBy(if (Deck.modern) 20.dp else 8.dp), Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = if (job.state == JobState.FAILED) Deck.Rec else color, style = Type.Strong)
        if (Deck.modern) {
            if (canStart) TextAction(again, Deck.Ink, { onRequest(job.type, JobMode.NOW) })
            TextAction("Anuluj", Deck.Dim, { onCancel(job.id) })
        } else {
            if (canStart) FlatButton(again, { onRequest(job.type, JobMode.NOW) }, height = 44.dp)
            FlatButton("Anuluj", { onCancel(job.id) }, height = 44.dp)
        }
    }
}
