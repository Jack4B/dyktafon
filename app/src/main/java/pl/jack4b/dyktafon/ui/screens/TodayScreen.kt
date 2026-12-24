package pl.jack4b.dyktafon.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import pl.jack4b.dyktafon.audio.PlayerState
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.PL
import pl.jack4b.dyktafon.data.QueueItem
import pl.jack4b.dyktafon.data.RecentMemo
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.ui.BoxKey
import pl.jack4b.dyktafon.ui.BoxesKey
import pl.jack4b.dyktafon.ui.CassetteKey
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.MemoKey
import pl.jack4b.dyktafon.ui.PlanKey
import pl.jack4b.dyktafon.ui.SearchKey
import pl.jack4b.dyktafon.ui.SettingsKey
import pl.jack4b.dyktafon.ui.SlotsKey
import pl.jack4b.dyktafon.ui.clock
import pl.jack4b.dyktafon.ui.day
import pl.jack4b.dyktafon.ui.deck.BigTitle
import pl.jack4b.dyktafon.ui.deck.BoxLine
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.RecordLine
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.TextAction
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.WaveLine
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.ui.verb

/** Start w stylu „Jedna linia”: ostatnie nagrania jako fale, a na dole cisza z czerwoną kropką. */
@Composable
fun TodayScreen() {
    val ui = LocalUi.current
    val graph = ui.graph
    val dao = graph.library.dao
    val recent by remember { dao.recent(60) }.collectAsStateWithLifecycle(null)
    val queue by remember { dao.queue() }.collectAsStateWithLifecycle(emptyList())
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val update by graph.updater.state.collectAsStateWithLifecycle()
    val player = graph.player.state.collectAsStateWithLifecycle()
    val actions = rememberMemoActions()
    val target = rememberChosenTarget()
    OnShelfOpened()

    Screen {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 24.dp, end = 8.dp, top = 14.dp, bottom = 14.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Dzisiaj", Modifier.semantics { heading() }, color = Deck.Ink, style = Type.Huge, maxLines = 1)
                Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", PL)), color = Deck.Dim, style = Type.Small)
            }
            IconKey(Icons.Search, "Szukaj", { ui.open(SearchKey()) })
            IconKey(Icons.Settings, "Ustawienia", { ui.open(SettingsKey) })
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp)) {
            update.release?.takeIf { it.version != settings.skippedVersion }?.let { release ->
                item(key = "update") { UpdateNotice(release, Modifier.animateItem()) }
            }
            if (queue.any { it.job.state != JobState.FAILED }) {
                item(key = "queue") {
                    TextAction(queueNote(queue, settings), Deck.Vfd, { ui.open(PlanKey) }, Modifier.padding(horizontal = 24.dp))
                }
            }
            if (recent?.isEmpty() == true) {
                item(key = "empty") {
                    Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp)) {
                        Text("Na razie cisza", color = Deck.Ink, style = Type.Title)
                        Text(
                            "Dotknij czerwonej kropki i mów. Kiedy nagrań będzie więcej, w Pudełkach ułożysz je według przedmiotów, projektów albo spotkań.",
                            color = Deck.Dim, style = Type.Body,
                        )
                    }
                }
            }
            items(recent.orEmpty(), key = { it.id }) { m ->
                SwipeRow(
                    actions.swipe(settings.swipeLeft, m.id, m.cassetteId, m.hasText),
                    actions.swipe(settings.swipeRight, m.id, m.cassetteId, m.hasText), Modifier.animateItem(),
                ) {
                    RecentRow(
                        m, queue.firstOrNull { it.job.memoId == m.id }, player,
                        onOpen = { ui.open(MemoKey(m.id)) },
                        onLong = { actions.openMenu(m.id) },
                        onPlay = {
                            if (player.value.memoId == m.id) graph.player.toggle()
                            else ui.launch { dao.memo(m.id)?.let { graph.player.play(listOf(it), it.id, album = m.cassetteTitle.orEmpty()) } }
                        },
                        onTranscribe = { actions.request(listOf(m.id), JobType.TRANSCRIBE, JobMode.NOW) },
                    )
                }
            }
        }
        ModernRecordBar(target.value, target::pick, "Pudełka") { ui.open(BoxesKey) }
    }
    actions.Sheets(null)
    target.Picker()
}

private fun queueNote(queue: List<QueueItem>, s: Settings): String {
    val waiting = queue.count { it.job.state != JobState.FAILED }
    val running = queue.firstOrNull { it.job.state == JobState.RUNNING }
    return when {
        running != null && waiting > 1 -> "Teraz ${running.job.type.verb()}, w kolejce ${recordings(waiting - 1)}"
        running != null -> "Teraz ${running.job.type.verb()}: ${running.memoTitle}"
        s.planEnabled -> "W kolejce ${recordings(waiting)}, start o ${clock(s.windowStart)}"
        else -> "W kolejce ${recordings(waiting)}"
    }
}

@Composable
private fun RecentRow(
    m: RecentMemo, item: QueueItem?, player: State<PlayerState>,
    onOpen: () -> Unit, onLong: () -> Unit, onPlay: () -> Unit, onTranscribe: () -> Unit,
) {
    val color = Deck.label(m.color ?: 7)
    val here by remember(m.id) { derivedStateOf { player.value.memoId == m.id } }
    val playing by remember(m.id) { derivedStateOf { player.value.memoId == m.id && player.value.playing } }
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClickLabel = "Opcje nagrania", onLongClick = onLong).padding(top = 14.dp, bottom = 2.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
            Text(m.title, Modifier.weight(1f).alignByBaseline(), color = Deck.Ink, style = Type.Hand, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Licznik czytany w osobnym miejscu, żeby co klatkę nie przerysowywać całego wiersza.
            if (here) Clock(player, color, Modifier.alignByBaseline())
            else Text(duration(m.durationMs), Modifier.alignByBaseline(), color = Deck.Dim, style = Type.Small)
        }
        Spacer(Modifier.height(8.dp))
        WaveLine(
            m.peaks, color, Modifier.clickable(onClickLabel = if (playing) "Pauza" else "Odtwórz", role = Role.Button, onClick = onPlay),
        ) { if (here) player.value.positionMs.toFloat() / m.durationMs.coerceAtLeast(1) else null }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(
                "${m.cassetteTitle ?: "Nieposegregowane"}, ${day(m.createdAt)}", Modifier.weight(1f),
                color = Deck.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val job = item?.job
            when {
                job != null -> State(
                    when (job.state) {
                        JobState.RUNNING -> job.type.verb() + if (job.type == JobType.SUMMARIZE) "" else " ${(job.progressMs * 100 / m.durationMs.coerceAtLeast(1)).coerceAtMost(100)}%"
                        JobState.FAILED -> "nie udało się"
                        JobState.QUEUED -> if (job.mode == JobMode.WINDOW) "w nocy" else "w kolejce"
                    },
                    if (job.state == JobState.FAILED) Deck.Rec else color,
                )
                m.hasSummary -> State("streszczenie", color)
                m.hasText -> State("tekst", color)
                else -> TextAction("Transkrybuj", Deck.Ink, onTranscribe, quiet = true)
            }
        }
    }
}

@Composable
private fun Clock(player: State<PlayerState>, color: androidx.compose.ui.graphics.Color, modifier: Modifier) =
    Text(duration(player.value.positionMs), modifier, color = color, style = Type.Strong)

@Composable
private fun State(text: String, color: androidx.compose.ui.graphics.Color) =
    Box(Modifier.height(48.dp), Alignment.CenterEnd) { Text(text, color = color, style = Type.Small) }

/** Linia nagrywania z miejscem docelowym po prawej. Dotknięcie miejsca pozwala je zmienić. */
@Composable
fun ModernRecordBar(target: RecordTarget, onChange: (() -> Unit)?, leftText: String? = null, onLeft: () -> Unit = {}) {
    val ui = LocalUi.current
    val where = target.boxTitle ?: target.cassetteTitle ?: "Nieposegregowane"
    val more = when {
        target.slot != null -> "do ${clock(target.slot.endMin)}"
        target.boxTitle != null -> target.cassetteTitle ?: "nowa kaseta"
        else -> "zmień miejsce".takeIf { onChange != null }
    }
    RecordLine(
        "Nagraj, trafi do: ${target.label}", { ui.record(target) },
        left = { if (leftText != null) TextAction(leftText, Deck.Ink, onLeft, Modifier.padding(start = 12.dp)) },
        right = {
            Column(
                Modifier.then(if (onChange != null) Modifier.clickable(onClickLabel = "Zmień miejsce nagrania", onClick = onChange) else Modifier).padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(where, color = Deck.Ink, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                more?.let { Text(it, color = Deck.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End) }
            }
        },
    )
}

/** Pudełka w stylu „Jedna linia”: każde ma linię z odcinków tak długich jak jego kasety. */
@Composable
fun ShelfScreen() {
    val ui = LocalUi.current
    val library = ui.graph.library
    val boxes by library.dao.boxes().let { f -> remember { f } }.collectAsStateWithLifecycle(emptyList())
    val tapes by library.dao.cassettes().let { f -> remember { f } }.collectAsStateWithLifecycle(emptyList())
    val loose by library.dao.looseCount().let { f -> remember { f } }.collectAsStateWithLifecycle(0)
    val queue by library.dao.queue().let { f -> remember { f } }.collectAsStateWithLifecycle(emptyList())
    val settings by ui.graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val target = rememberChosenTarget()
    var newBox by remember { mutableStateOf(false) }
    var newCassette by remember { mutableStateOf(false) }
    var moving by remember { mutableLongStateOf(0) }

    Screen {
        TopBar("", { ui.back() }) {
            IconKey(Icons.Search, "Szukaj", { ui.open(SearchKey()) })
            IconKey(Icons.Clock, "Stałe terminy", { ui.open(SlotsKey) })
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
            item(key = "title") { BigTitle("Pudełka", Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) }
            items(boxes, key = { "b${it.id}" }) { box ->
                val inside = tapes.filter { it.cassette.boxId == box.id }
                BoxLine(
                    box.title, recordings(inside.sumOf { it.memoCount }),
                    inside.filter { it.durationMs > 0 }.map { it.durationMs to Deck.label(it.cassette.color) },
                    { ui.open(BoxKey(box.id)) }, Modifier.animateItem(),
                )
            }
            item(key = "new") { TextAction("Nowe pudełko", Deck.Vfd, { newBox = true }, Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) }
            item(key = "loose") {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    SectionTitle("Kasety luzem")
                    TextAction("Nowa kaseta", Deck.Vfd, { newCassette = true })
                }
            }
            items(tapes.filter { it.cassette.boxId == null }, key = { "c${it.cassette.id}" }) {
                CassetteRow(it, "${recordings(it.memoCount)}, ${duration(it.durationMs)}", Modifier.animateItem()) { moving = it.cassette.id }
            }
            if (loose > 0) item(key = "unsorted") {
                pl.jack4b.dyktafon.ui.deck.Spine("Nieposegregowane", recordings(loose), 7, { ui.open(CassetteKey(null)) })
            }
            item(key = "plan") {
                Column(Modifier.fillMaxWidth().clickable { ui.open(PlanKey) }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                    Text("Transkrypcja", color = Deck.Ink, style = Type.Strong)
                    Text(
                        if (queue.any { it.job.state != JobState.FAILED }) queueNote(queue, settings)
                        else if (settings.planEnabled) "W nocy od ${clock(settings.windowStart)}, kolejka pusta" else "Tylko ręcznie, nic nie rusza samo",
                        color = Deck.Dim, style = Type.Small,
                    )
                }
            }
        }
        ModernRecordBar(target.value, target::pick)
    }
    NewShelfItems(newBox, newCassette) { newBox = false; newCassette = false }
    MoveCassette(moving) { moving = 0 }
    target.Picker()
}
