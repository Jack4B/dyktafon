package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import kotlinx.coroutines.delay
import pl.jack4b.dyktafon.data.CassetteStats
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.ui.BoxKey
import pl.jack4b.dyktafon.ui.CassetteKey
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.PlanKey
import pl.jack4b.dyktafon.ui.SearchKey
import pl.jack4b.dyktafon.ui.SettingsKey
import pl.jack4b.dyktafon.ui.SlotsKey
import pl.jack4b.dyktafon.ui.cassettes
import pl.jack4b.dyktafon.ui.clock
import pl.jack4b.dyktafon.ui.Ui
import pl.jack4b.dyktafon.ui.deck.BigTitle
import pl.jack4b.dyktafon.ui.deck.BoxArt
import pl.jack4b.dyktafon.ui.deck.Digits
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.SegmentLine
import pl.jack4b.dyktafon.ui.deck.Spine
import pl.jack4b.dyktafon.ui.deck.SwipeAction
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.TextAction
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.Vfd
import pl.jack4b.dyktafon.ui.deck.VfdText
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.shareTranscripts
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

/** Podpowiedź miejsca nagrania, odświeżana co pół minuty, bo zależy od stałych terminów. */
@Composable
private fun rememberTarget(vararg keys: Any?): RecordTarget {
    val library = LocalUi.current.graph.library
    val target by produceState(RecordTarget(), *keys) {
        while (true) {
            value = library.suggestTarget()
            delay(30_000)
        }
    }
    return target
}

/** Miejsce nagrania: podpowiedź, dopóki użytkownik nie wskaże innego. */
class ChosenTarget(private val ui: Ui) {
    internal var suggested by mutableStateOf(RecordTarget())
    private var chosen by mutableStateOf<RecordTarget?>(null)
    private var picking by mutableStateOf(false)
    val value get() = chosen ?: suggested

    fun pick() {
        picking = true
    }

    @Composable
    fun Picker() {
        if (picking) CassettePicker("Gdzie nagrywać", value.boxId, { picking = false }) { id ->
            picking = false
            ui.launch { chosen = id?.let { ui.graph.library.targetFor(it) } ?: RecordTarget() }
        }
    }
}

@Composable
fun rememberChosenTarget(): ChosenTarget {
    val ui = LocalUi.current
    val dao = ui.graph.library.dao
    val tapes by remember { dao.cassettes() }.collectAsStateWithLifecycle(emptyList())
    val slots by remember { dao.slots() }.collectAsStateWithLifecycle(emptyList())
    val now = rememberTarget(tapes, slots)
    return remember { ChosenTarget(ui) }.also { it.suggested = now }
}

/** Po otwarciu biblioteki: nowa wersja i nowe pliki w podłączonych folderach. */
@Composable
fun OnShelfOpened() {
    val graph = LocalUi.current.graph
    LaunchedEffect(Unit) {
        // Prosto z magazynu: stan ekranu zaczyna od wartości domyślnych, a tu liczy się wybór użytkownika.
        if (graph.settings.get().checkUpdates) graph.updater.checkQuietly()
    }
    LifecycleResumeEffect(Unit) {
        graph.folders.checkQuietly()
        onPauseOrDispose { }
    }
}

@Composable
fun NewShelfItems(box: Boolean, cassette: Boolean, onClose: () -> Unit) {
    val ui = LocalUi.current
    val library = ui.graph.library
    if (box) BoxEditor(null, onClose) { title, color, item, auto ->
        onClose()
        ui.launch {
            val id = library.createBox(title, color, item)
            if (auto) {
                library.dao.box(id)?.let { library.dao.update(it.copy(autoQueue = true)) }
                ui.graph.settings.update { it.copy(planEnabled = true) }
            }
        }
    }
    if (cassette) CassetteEditor(null, onClose) { title, color ->
        onClose()
        ui.launch { library.createCassette(title, color, null) }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, color = Deck.Ink, style = Type.Strong.copy(fontSize = 17.sp))

@Composable
fun LibraryScreen() {
    val ui = LocalUi.current
    val library = ui.graph.library
    val loadedBoxes by library.dao.boxes().collectAsStateWithLifecycle(null)
    val boxes = loadedBoxes.orEmpty()
    val tapes by library.dao.cassettes().collectAsStateWithLifecycle(emptyList())
    val loose by library.dao.looseCount().collectAsStateWithLifecycle(0)
    val queue by library.dao.queue().collectAsStateWithLifecycle(emptyList())
    val settings by ui.graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val update by ui.graph.updater.state.collectAsStateWithLifecycle()
    OnShelfOpened()
    val target = rememberChosenTarget()
    val suggested = target.suggested
    var newBox by remember { mutableStateOf(false) }
    var newCassette by remember { mutableStateOf(false) }
    var moving by remember { mutableLongStateOf(0) }

    Screen {
        TopBar("Dyktafon") {
            IconKey(Icons.Search, "Szukaj", { ui.open(SearchKey()) })
            IconKey(Icons.Clock, "Stałe terminy", { ui.open(SlotsKey) })
            IconKey(Icons.Settings, "Ustawienia", { ui.open(SettingsKey) })
        }
        val waiting = queue.count { it.job.state != JobState.FAILED }
        val running = queue.any { it.job.state == JobState.RUNNING }
        Vfd(Modifier.padding(horizontal = 16.dp), onClick = { ui.open(PlanKey) }) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val slot = suggested.slot
                val (text, digits) = when {
                    running -> "Transkrybuję\nw kolejce: $waiting" to clock(now())
                    slot != null -> "Teraz: ${suggested.boxTitle}\ndo ${clock(slot.endMin)}${slot.place.let { if (it.isEmpty()) "" else ", $it" }}" to clock(slot.startMin)
                    waiting > 0 && settings.planEnabled -> "W kolejce: ${recordings(waiting)}\nstart w nocy" to clock(settings.windowStart)
                    waiting > 0 -> "W kolejce: ${recordings(waiting)}\nczeka na start" to clock(now())
                    settings.planEnabled -> "Plan transkrypcji\nkolejka pusta" to clock(settings.windowStart)
                    else -> "Transkrypcja:\ntylko ręcznie" to clock(now())
                }
                VfdText(text, Modifier.weight(1f).padding(end = 12.dp))
                Digits(digits, 40)
            }
        }
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.weight(1f).fillMaxWidth().background(Deck.Shelf),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            update.release?.takeIf { it.version != settings.skippedVersion }?.let { release ->
                item(key = "update", span = { GridItemSpan(2) }) { UpdateNotice(release, Modifier.animateItem()) }
            }
            if (loadedBoxes?.isEmpty() == true && tapes.isEmpty() && loose == 0) {
                item(span = { GridItemSpan(2) }) {
                    Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                        Text("Pusta półka", color = Deck.Ink, style = Type.Hand.copy(fontSize = 27.sp, lineHeight = 30.sp))
                        Text(
                            "Naciśnij Nagraj, żeby zacząć od razu, albo załóż pudełko na przedmiot, projekt lub spotkania. W pudełku trzymasz kasety z tematami, a na kasecie dowolnie wiele nagrań.",
                            color = Deck.Dim, style = Type.Body,
                        )
                    }
                }
            }
            items(boxes, key = { "b${it.id}" }) { box ->
                val inside = tapes.filter { it.cassette.boxId == box.id }
                BoxArt(
                    box.title, "${cassettes(inside.size)}, ${recordings(inside.sumOf { it.memoCount })}",
                    box.color, inside.map { it.cassette.color }, { ui.open(BoxKey(box.id)) }, Modifier.animateItem(),
                )
            }
            item(key = "new") {
                FlatButton(
                    "Nowe pudełko", { newBox = true }, Modifier.padding(top = 34.dp).fillMaxWidth(),
                    height = 76.dp, color = Deck.Dim,
                )
            }
            val free = tapes.filter { it.cassette.boxId == null }
            item(key = "loose", span = { GridItemSpan(2) }) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    SectionTitle("Kasety luzem")
                    Text("Nowa kaseta", Modifier.clip(RoundedCornerShape(5.dp)).clickable { newCassette = true }.padding(10.dp), color = Deck.Vfd, style = Type.Strong)
                }
            }
            items(free, key = { "c${it.cassette.id}" }, span = { GridItemSpan(2) }) {
                CassetteRow(it, "${recordings(it.memoCount)}, ${duration(it.durationMs)}, ${size(it.sizeBytes)}", Modifier.animateItem()) { moving = it.cassette.id }
            }
            if (loose > 0) {
                item(key = "unsorted", span = { GridItemSpan(2) }) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(Deck.Panel).clickable { ui.open(CassetteKey(null)) }.padding(16.dp),
                        Arrangement.SpaceBetween,
                    ) {
                        Text("Nieposegregowane", color = Deck.Ink, style = Type.Strong)
                        Text(recordings(loose), color = Deck.Dim, style = Type.Small)
                    }
                }
            }
        }
        RecordBar(target.value, target::pick) { ui.record(target.value) }
    }

    NewShelfItems(newBox, newCassette) { newBox = false; newCassette = false }
    MoveCassette(moving) { moving = 0 }
    target.Picker()
}

/** Kaseta na półce. W lewo do kosza, w prawo do innego pudełka. */
@Composable
fun CassetteRow(tape: CassetteStats, note: String, modifier: Modifier, selected: Boolean = false, onMove: () -> Unit) {
    val ui = LocalUi.current
    SwipeRow(
        SwipeAction("Usuń", Icons.Trash, danger = true, removes = true) { ui.trashCassette(tape.cassette.id) },
        SwipeAction("Przełóż", Icons.Move, run = onMove),
        modifier,
    ) {
        Spine(tape.cassette.title, note, tape.cassette.color, { ui.open(CassetteKey(tape.cassette.id)) }, selected = selected, onLongClick = onMove)
    }
}

@Composable
fun MoveCassette(id: Long, onClose: () -> Unit) {
    val ui = LocalUi.current
    if (id != 0L) BoxPicker(onClose) { to ->
        onClose()
        ui.launch { ui.graph.library.moveCassette(id, to) }
    }
}

private fun now() = LocalTime.now().let { it.hour * 60 + it.minute }

@Composable
fun RecordBar(target: RecordTarget, onChange: (() -> Unit)?, onRecord: () -> Unit) = if (Deck.modern) ModernRecordBar(target, onChange) else KeyBar {
    Column(
        Modifier.weight(1.15f).height(76.dp).then(if (onChange != null) Modifier.clickable(onClickLabel = "Zmień miejsce nagrania", onClick = onChange) else Modifier).padding(horizontal = 6.dp),
        Arrangement.Center,
    ) {
        Text("Nagranie trafi do", color = Deck.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(target.label, color = Deck.Ink, style = Type.Hand.copy(fontSize = 21.sp, lineHeight = 23.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    PianoKey("Nagraj", onRecord, icon = Icons.Record, text = "Nagraj", look = KeyLook.RECORD)
}

@Composable
fun BoxScreen(id: Long) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val library = ui.graph.library
    val boxes by library.dao.boxes().collectAsStateWithLifecycle(null)
    val tapes by library.dao.cassettes().collectAsStateWithLifecycle(emptyList())
    val box = boxes?.firstOrNull { it.id == id }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var moving by remember { mutableLongStateOf(0) }

    LaunchedEffect(boxes) { if (boxes != null && box == null) ui.back() }
    if (box == null) return Screen {}
    val inside = tapes.filter { it.cassette.boxId == id }
    val target = inside.firstOrNull()?.let { RecordTarget(id, box.title, it.cassette.id, it.cassette.title, it.cassette.color) }
        ?: RecordTarget(id, box.title, color = box.color)

    Screen {
        if (Deck.modern) {
            TopBar("", { ui.back() }) {
                IconKey(Icons.Search, "Szukaj w pudełku", { ui.open(SearchKey(id)) })
                IconKey(Icons.More, "Więcej", { menu = true })
            }
            BigTitle(box.title, Modifier.padding(horizontal = 24.dp).padding(top = 10.dp, bottom = 6.dp))
            Text(
                "${cassettes(inside.size)}, ${recordings(inside.sumOf { it.memoCount })}, ${duration(inside.sumOf { it.durationMs })}, ${size(inside.sumOf { it.sizeBytes })}",
                Modifier.padding(horizontal = 24.dp), color = Deck.Dim, style = Type.Small,
            )
            SegmentLine(inside.filter { it.durationMs > 0 }.map { it.durationMs to Deck.label(it.cassette.color) }, Modifier.padding(top = 18.dp, bottom = 10.dp))
        } else Column(Modifier.fillMaxWidth().background(Deck.label(box.color))) {
            // Kolor pudełka wchodzi pod pasek stanu.
            Row(Modifier.fillMaxWidth()) {
                TopBar("", { ui.back() }, modifier = Modifier.weight(1f), tint = Deck.onLabel(box.color)) {
                    IconKey(Icons.Search, "Szukaj w pudełku", { ui.open(SearchKey(id)) }, tint = Deck.onLabel(box.color))
                    IconKey(Icons.More, "Więcej", { menu = true }, tint = Deck.onLabel(box.color))
                }
            }
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp).clip(RoundedCornerShape(3.dp)).background(Deck.Paper).padding(horizontal = 14.dp, vertical = 9.dp)) {
                Text(box.title, Modifier.semantics { heading() }, color = Deck.OnPaper, style = Type.Hand.copy(fontSize = 31.sp, lineHeight = 35.sp))
                Text(
                    "${cassettes(inside.size)}, ${recordings(inside.sumOf { it.memoCount })}, ${duration(inside.sumOf { it.durationMs })}, ${size(inside.sumOf { it.sizeBytes })}",
                    color = Deck.OnPaperDim, style = Type.Small,
                )
            }
        }
        val edge = if (Deck.modern) 24.dp else 0.dp
        LazyColumn(
            Modifier.weight(1f).background(Deck.Shelf), contentPadding = if (Deck.modern) PaddingValues(bottom = 16.dp) else PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(if (Deck.modern) 0.dp else 7.dp),
        ) {
            if (inside.any { it.memoCount > 0 }) {
                item {
                    val playAll: () -> Unit = {
                        ui.launch {
                            val memos = library.dao.memosInBox(id)
                            memos.firstOrNull()?.let {
                                ui.graph.player.play(memos, it.id, album = box.title)
                                ui.say("Odtwarzam ${recordings(memos.size)} po kolei")
                            }
                        }
                    }
                    if (Deck.modern) TextAction("Odsłuchaj całe pudełko", Deck.Vfd, playAll, Modifier.padding(horizontal = edge))
                    else FlatButton("Odsłuchaj całe pudełko", playAll, Modifier.fillMaxWidth().padding(bottom = 8.dp))
                }
            }
            items(inside, key = { it.cassette.id }) {
                CassetteRow(it, "${recordings(it.memoCount)}, ${duration(it.durationMs)}", Modifier.animateItem(), selected = moving == it.cassette.id) {
                    moving = it.cassette.id
                }
            }
            item {
                if (Deck.modern) TextAction("Nowa kaseta z tematem", Deck.Vfd, { adding = true }, Modifier.padding(horizontal = edge))
                else FlatButton("Nowa kaseta z tematem", { adding = true }, Modifier.fillMaxWidth(), color = Deck.Dim, height = 54.dp)
            }
        }
        RecordBar(target, null) { ui.record(target) }
    }

    if (menu) MenuSheet(
        box.title,
        listOf(
            MenuItem("Zmień nazwę, kolor i ustawienia") { editing = true },
            MenuItem("Stałe terminy") { ui.open(SlotsKey) },
            MenuItem("Udostępnij wszystkie transkrypcje") {
                ui.launch { shareTranscripts(context, box.title, library.dao.memosInBox(id)) }
            },
            MenuItem("Usuń pudełko", danger = true) { deleting = true },
        ),
    ) { menu = false }
    if (editing) BoxEditor(box, { editing = false }) { title, color, item, auto ->
        editing = false
        ui.launch {
            library.dao.update(box.copy(title = title, color = color, itemName = item.trim().ifEmpty { "Nagranie" }, autoQueue = auto))
            if (auto) ui.graph.settings.update { it.copy(planEnabled = true) }
        }
    }
    if (adding) CassetteEditor(null, { adding = false }, defaultColor = box.color) { title, color ->
        adding = false
        ui.launch { library.createCassette(title, color, id) }
    }
    if (deleting) ConfirmDialog(
        "Usunąć pudełko?", "Kasety i nagrania zostaną, będą leżeć luzem na półce. Znikną tylko pudełko i jego stałe terminy.", "Usuń pudełko", { deleting = false },
    ) { ui.launch { library.deleteBox(id) } }
    MoveCassette(moving) { moving = 0 }
}

@Composable
fun Empty(text: String) = Box(Modifier.fillMaxSize().padding(32.dp), Alignment.TopCenter) {
    Text(text, color = Deck.Dim, style = Type.Body)
}
