package pl.jack4b.dyktafon.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.jack4b.dyktafon.ai.SummaryText
import pl.jack4b.dyktafon.audio.PlayerState
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.QueueItem
import pl.jack4b.dyktafon.data.Segment
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.data.edited
import pl.jack4b.dyktafon.data.parts
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.counter
import pl.jack4b.dyktafon.ui.date
import pl.jack4b.dyktafon.ui.deck.BigTitle
import pl.jack4b.dyktafon.ui.deck.Digits
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.TapeStrip
import pl.jack4b.dyktafon.ui.deck.TextAction
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.Vfd
import pl.jack4b.dyktafon.ui.deck.VfdText
import pl.jack4b.dyktafon.ui.deck.faded
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.ui.verb

/**
 * Jedno nagranie: streszczenie, potem tekst. Długi tekst jest zwinięty w części po pięć minut,
 * więc wykład to kilkanaście wierszy, a nie kilkadziesiąt ekranów przewijania.
 */
@Composable
fun MemoScreen(id: String, startQuery: String = "") {
    val ui = LocalUi.current
    val context = LocalContext.current
    val graph = ui.graph
    val dao = graph.library.dao
    val player = graph.player.state.collectAsStateWithLifecycle()
    // Sąsiednie nagrania oglądamy na tym samym ekranie, żeby „wstecz” zawsze wracało na kasetę.
    var at by rememberSaveable(id) { mutableStateOf(id) }
    val memo by remember(at) { dao.watch(at) }.collectAsStateWithLifecycle(null)
    val m = memo?.takeIf { it.id == at }
    val siblings by remember(m?.id, m?.cassetteId) { if (m == null) emptyFlow() else dao.memosIn(m.cassetteId) }.collectAsStateWithLifecycle(emptyList())
    val tapes by remember { dao.cassettes() }.collectAsStateWithLifecycle(emptyList())
    val queue by remember { dao.queue() }.collectAsStateWithLifecycle(emptyList())
    val cassette = tapes.firstOrNull { it.cassette.id == m?.cassetteId }?.cassette
    val color = if (Deck.modern) Deck.label(cassette?.color ?: 7) else Deck.Vfd
    val actions = rememberMemoActions()

    var searching by rememberSaveable(id) { mutableStateOf(startQuery.isNotEmpty()) }
    var query by rememberSaveable(id) { mutableStateOf(startQuery) }
    var opened by rememberSaveable(at) { mutableStateOf(emptyList<Int>()) }
    var shut by rememberSaveable(at) { mutableStateOf(emptyList<Int>()) }
    var editing by remember(at) { mutableStateOf<Int?>(null) }
    var jump by remember(at) { mutableStateOf<Int?>(null) }
    val list = remember(at) { LazyListState() }

    LaunchedEffect(m?.deletedAt) { if (m?.deletedAt != null) ui.back() }
    BackHandler(searching) { searching = false; query = "" }

    // Rozpakowanie kilku godzin tekstu trwa chwilę, więc nie na wątku interfejsu.
    val transcript by produceState<Transcript?>(null, m?.id, m?.transcript) {
        value = withContext(Dispatchers.Default) { Transcript.decode(m?.transcript) }
    }
    val segments = transcript?.segments.orEmpty()
    val parts = remember(segments) { segments.parts() }
    val summary = remember(m?.summary) { m?.summary?.let { SummaryText.parse(it) } }

    val here by remember(at) { derivedStateOf { player.value.memoId == at } }
    val playing by remember(at) { derivedStateOf { here && player.value.playing } }
    val position by rememberUpdatedState { if (here) player.value.positionMs else 0L }
    val heard by remember(at, parts) {
        derivedStateOf { if (!here || player.value.positionMs == 0L) -1 else parts.indexOfLast { segments[it.first].startMs <= player.value.positionMs } }
    }
    fun isOpen(part: Int) = parts.size == 1 || part in opened || (part == heard && part !in shut)

    // Taśma gra dalej, więc ekran przechodzi razem z nią do następnego nagrania.
    LaunchedEffect(at) {
        var was = false
        snapshotFlow { player.value.memoId }.collect { now ->
            if (now == at) was = true
            else if (was && now != null && siblings.any { it.id == now }) { searching = false; query = ""; at = now }
        }
    }

    fun play(ms: Long) {
        if (m != null) graph.player.play(siblings.ifEmpty { listOf(m) }, m.id, ms, cassette?.title ?: "Nieposegregowane")
    }
    fun go(by: Int) {
        val next = siblings.getOrNull(siblings.indexOfFirst { it.id == at } + by) ?: return
        searching = false
        query = ""
        if (playing) graph.player.play(siblings, next.id, 0, cassette?.title ?: "Nieposegregowane")
        at = next.id
    }

    val needle = query.trim().takeIf { searching && it.length >= 2 }
    val rows = remember(segments, parts, needle, opened, shut, heard) {
        buildList {
            if (needle != null) segments.forEachIndexed { i, s -> if (s.text.contains(needle, ignoreCase = true)) add(Line.Hit(i)) }
            else parts.forEachIndexed { p, range ->
                if (parts.size > 1) add(Line.Part(p))
                if (isOpen(p)) range.forEach { add(Line.Text(it)) }
            }
        }
    }
    LaunchedEffect(jump, rows) {
        val target = jump ?: return@LaunchedEffect
        val i = rows.indexOf(Line.Text(target))
        if (i >= 0) { list.scrollToItem(i + TOP_ROWS); jump = null }
    }

    Screen {
        val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        TopBar(if (Deck.modern && !scrolled && !searching) "" else m?.title.orEmpty(), { ui.back() }, hand = true, compact = true) {
            if (segments.isNotEmpty()) IconKey(
                if (searching) Icons.Close else Icons.Search, if (searching) "Zamknij szukanie" else "Szukaj w nagraniu",
                { searching = !searching; query = "" },
            )
            if (m != null) IconKey(Icons.More, "Opcje: ${m.title}", { actions.menu(m) })
        }
        if (searching) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp).focusRequester(focus),
                placeholder = { Text("Szukaj w tym nagraniu") }, singleLine = true, shape = RoundedCornerShape(if (Deck.modern) 28.dp else 4.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).imePadding(), list, contentPadding = PaddingValues(start = if (Deck.modern) 24.dp else 20.dp, end = if (Deck.modern) 16.dp else 12.dp, bottom = 24.dp)) {
            item(key = "title") {
                if (m != null && needle == null) Column(Modifier.padding(top = 6.dp, end = 8.dp, bottom = 10.dp)) {
                    if (Deck.modern) BigTitle(m.title)
                    Text(
                        listOfNotNull(
                            cassette?.title ?: "Nieposegregowane", date(m.createdAt), duration(m.durationMs), size(m.sizeBytes),
                            "dźwięk poprawiony".takeIf { m.improved },
                        ).joinToString(", "),
                        Modifier.padding(top = 6.dp), color = Deck.Dim, style = Type.Small,
                    )
                }
            }
            item(key = "summary") { if (summary != null && needle == null) SummaryCard(summary, color) }
            item(key = "status") {
                if (m != null && needle == null) StatusRow(
                    m, queue.filter { it.job.memoId == m.id }, color,
                    { type, mode -> actions.request(listOf(m.id), type, mode) }, { job -> ui.launch { graph.processing.cancel(job) } },
                )
            }
            item(key = "tools") {
                if (needle != null) Text(
                    if (rows.isEmpty()) "Nie ma tego w nagraniu." else "Znalezione fragmenty: ${rows.size}",
                    Modifier.padding(vertical = 8.dp), color = Deck.Dim, style = Type.Small,
                ) else if (parts.size > 1) Row(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val all = parts.indices.all { isOpen(it) }
                    Text("Tekst w częściach", color = Deck.Dim, style = Type.Small)
                    TextAction(if (all) "Zwiń wszystko" else "Rozwiń wszystko", color, {
                        opened = if (all) emptyList() else parts.indices.toList()
                        shut = if (all) parts.indices.toList() else emptyList()
                    }, quiet = true)
                }
            }
            items(rows, key = { it.key }, contentType = { it::class }) { row ->
                when (row) {
                    is Line.Part -> PartHead(segments, parts[row.part], isOpen(row.part), row.part == heard, color) {
                        if (isOpen(row.part)) { opened = opened - row.part; shut = shut + row.part } else { opened = opened + row.part; shut = shut - row.part }
                    }
                    is Line.Text -> Paragraph(segments[row.index], at, player, color, ::play) { editing = row.index }
                    is Line.Hit -> Column(
                        Modifier.fillMaxWidth().clickable(onClickLabel = "Pokaż w tekście") {
                            val part = parts.indexOfFirst { row.index in it }
                            opened = opened - part + part
                            shut = shut - part
                            jump = row.index
                            searching = false
                            query = ""
                        }.padding(end = 8.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        Text(duration(segments[row.index].startMs), color = color, style = Type.Strong)
                        Text(highlight(excerpt(segments[row.index].text, needle.orEmpty()).orEmpty(), needle.orEmpty()), color = Deck.Ink, style = Type.Body)
                    }
                }
            }
        }
        if (m != null) {
            val strip = @Composable {
                TapeStrip(listOf(m.durationMs to m.peaks), { position() }, ::play, marks = m.marks, done = if (Deck.modern) color else Deck.Vfd)
            }
            val index = siblings.indexOfFirst { it.id == at }
            val near = @Composable {
                if (siblings.size > 1 && index >= 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    IconKey(Icons.Back, "Poprzednie nagranie", { go(-1) }, tint = if (index > 0) Deck.Ink else Deck.Line)
                    Text("${index + 1} z ${siblings.size}", color = Deck.Dim, style = Type.Small)
                    IconKey(Icons.Back, "Następne nagranie", { go(1) }, Modifier.rotate(180f), tint = if (index < siblings.lastIndex) Deck.Ink else Deck.Line)
                }
            }
            if (Deck.modern) {
                Spacer(Modifier.height(10.dp))
                strip()
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).defaultMinSize(minHeight = 40.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(duration(position()), color = Deck.Ink, style = Type.Strong)
                    near()
                    Text(duration(m.durationMs), color = Deck.Dim, style = Type.Strong)
                }
            } else Vfd(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Digits(counter(position()), 26)
                        near()
                        VfdText(duration(m.durationMs))
                    }
                    Spacer(Modifier.height(6.dp))
                    strip()
                }
            }
        }
        KeyBar {
            PianoKey("Przewiń do tyłu", { if (here) graph.player.back() }, icon = Icons.Rewind, enabled = here)
            PianoKey(
                if (playing) "Pauza" else "Odtwórz", { if (here) graph.player.toggle() else play(0) },
                icon = if (playing) Icons.Pause else Icons.Play, held = playing, weight = 1.2f, look = KeyLook.MAIN,
            )
            PianoKey("Przewiń do przodu", { if (here) graph.player.forward() }, icon = Icons.Forward, enabled = here)
            PianoKey("Prędkość", graph.player::cycleSpeed, text = "${player.value.speed.toString().removeSuffix(".0").replace('.', ',')}×", enabled = here)
        }
    }

    actions.Sheets(cassette?.boxId)
    editing?.let { i ->
        val whole = transcript
        val segment = whole?.segments?.getOrNull(i)
        if (m == null || segment == null) editing = null else TextDialog("Popraw tekst", segment.text, { editing = null }, multiline = true) { text ->
            ui.launch {
                val fixed = whole.segments.toMutableList().also { it[i] = segment.edited(text) }.filter { it.words.isNotEmpty() }
                graph.library.saveTranscript(m.id, whole.copy(segments = fixed))
            }
        }
    }
}

/** Wiersze przed tekstem: tytuł, streszczenie, stan, narzędzia. */
private const val TOP_ROWS = 4

private sealed interface Line {
    val key: String

    data class Part(val part: Int) : Line { override val key get() = "p$part" }
    data class Text(val index: Int) : Line { override val key get() = "t$index" }
    data class Hit(val index: Int) : Line { override val key get() = "h$index" }
}

/** Nagłówek części: czas i pierwsze zdanie, żeby było widać, gdzie zajrzeć. */
@Composable
private fun PartHead(segments: List<Segment>, range: IntRange, open: Boolean, heard: Boolean, color: Color, onClick: () -> Unit) = Column {
    HorizontalDivider(Modifier.padding(end = 8.dp), color = Deck.Line)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Zwiń" else "Rozwiń", role = Role.Button, onClick = onClick)
            .padding(end = 8.dp, top = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Text(duration(segments[range.first].startMs), Modifier.widthIn(min = 52.dp).alignByBaseline(), color = if (heard) color else Deck.Ink, style = Type.Strong)
        val words = segments[range.first].words
        if (!open) Text(
            words.take(24).joinToString(" ") { it.text }, Modifier.weight(1f).alignByBaseline(),
            color = Deck.Dim, style = Type.Small.copy(lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
        ) else Spacer(Modifier.weight(1f))
        Icon(Icons.Back, null, Modifier.size(16.dp).align(Alignment.CenterVertically).rotate(if (open) 90f else -90f), Deck.Dim)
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

/** Stan zlecenia jednym zdaniem, taki sam na liście i przy nagraniu. */
internal fun jobText(job: Job, durationMs: Long): String {
    val what = job.type.verb().replaceFirstChar(Char::titlecase)
    return when (job.state) {
        JobState.RUNNING -> if (job.type != JobType.SUMMARIZE && durationMs > 0) "$what: ${(job.progressMs * 100 / durationMs).coerceAtMost(100)}%" else "$what w toku"
        JobState.FAILED -> "$what: ${job.error ?: "nie udało się"}"
        JobState.QUEUED -> if (job.mode == JobMode.WINDOW) "$what w nocy" else "$what: czeka w kolejce"
    }
}

@Composable
private fun JobLine(job: Job, durationMs: Long, color: Color, onRequest: (JobType, JobMode) -> Unit, onCancel: (Long) -> Unit) {
    val text = jobText(job, durationMs)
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
