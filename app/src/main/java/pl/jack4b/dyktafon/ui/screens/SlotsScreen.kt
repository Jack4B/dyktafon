package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalDateTime
import pl.jack4b.dyktafon.data.Box as TapeBox
import pl.jack4b.dyktafon.data.Slot
import pl.jack4b.dyktafon.data.current
import pl.jack4b.dyktafon.data.weekIndex
import pl.jack4b.dyktafon.ui.DAYS
import pl.jack4b.dyktafon.ui.DAYS_SHORT
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.clock
import pl.jack4b.dyktafon.ui.deck.Dot
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.Segmented
import pl.jack4b.dyktafon.ui.deck.SwipeAction
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.ui.time

@Composable
fun SlotsScreen() {
    val ui = LocalUi.current
    val dao = ui.graph.library.dao
    val slots by dao.slots().collectAsStateWithLifecycle(emptyList())
    val boxes by dao.boxes().collectAsStateWithLifecycle(null)
    var adding by remember { mutableStateOf(false) }
    var newBox by remember { mutableStateOf(false) }
    val now = slots.current(LocalDateTime.now())?.id

    Screen {
        TopBar("Stałe terminy", { ui.back() })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = if (Deck.modern) 24.dp else 20.dp, vertical = 6.dp)) {
            item {
                Text(
                    "Zajęcia, wykłady i spotkania, które się powtarzają. W tym czasie nagranie samo trafi do właściwego pudełka i dostanie nazwę. Nagrywanie zawsze włączasz własnoręcznie.",
                    Modifier.padding(bottom = 10.dp), color = Deck.Dim, style = Type.Small,
                )
            }
            slots.groupBy { it.day }.forEach { (day, list) ->
                item(key = "d$day") { SectionTitle(DAYS[day - 1].replaceFirstChar(Char::titlecase), Modifier.padding(top = 14.dp, bottom = 6.dp)) }
                items(list, key = { it.id }) { slot ->
                    val box = boxes?.firstOrNull { it.id == slot.boxId }
                    val delete: () -> Unit = {
                        ui.launch {
                            dao.deleteSlot(slot.id)
                            ui.say("Usunięto termin", "Cofnij") { dao.insert(slot) }
                        }
                    }
                    SwipeRow(SwipeAction("Usuń", Icons.Trash, danger = true, removes = true, run = delete), null, Modifier.padding(vertical = 3.dp).animateItem()) {
                        SlotRow(slot, box, slot.id == now, Modifier, delete)
                    }
                }
            }
        }
        KeyBar { PianoKey("Dodaj termin", { if (boxes.isNullOrEmpty()) newBox = true else adding = true }, text = "Dodaj termin", look = KeyLook.MAIN) }
    }
    if (newBox) BoxEditor(null, { newBox = false }) { title, color, item, _ ->
        ui.launch {
            ui.graph.library.createBox(title, color, item)
            newBox = false
            adding = true
        }
    }
    val choices = boxes.orEmpty()
    if (adding && choices.isNotEmpty()) SlotEditor(choices, { adding = false }) { new ->
        adding = false
        ui.launch { new.forEach { dao.insert(it) } }
    }
}

@Composable
private fun SlotRow(slot: Slot, box: TapeBox?, now: Boolean, modifier: Modifier, onDelete: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(if (Deck.modern) 0.dp else 4.dp)).background(if (Deck.modern) Color.Transparent else if (now) Deck.VfdOff else Deck.Panel).padding(start = if (Deck.modern) 0.dp else 12.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (Deck.modern) Dot(box?.color ?: 7) else Box(Modifier.size(8.dp, 38.dp).clip(RoundedCornerShape(2.dp)).background(Deck.label(box?.color ?: 7)))
    Spacer(Modifier.width(if (Deck.modern) 18.dp else 12.dp))
    Column(Modifier.weight(1f)) {
        Text(box?.title.orEmpty(), color = Deck.Ink, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(slot.time(), slot.place.takeIf { it.isNotEmpty() }, "co 2 tygodnie".takeIf { slot.everyWeeks == 2 }, "trwa teraz".takeIf { now }).joinToString(", "),
            color = if (now) Deck.Vfd else Deck.Dim, style = Type.Small,
        )
    }
    IconKey(Icons.Close, "Usuń termin", onDelete, tint = Deck.Dim)
}

@Composable
private fun SlotEditor(boxes: List<TapeBox>, onClose: () -> Unit, onSave: (List<Slot>) -> Unit) = Sheet("Nowy termin", onClose) {
    var box by remember { mutableStateOf(boxes.first().id) }
    var days by remember { mutableStateOf(setOf(LocalDate.now().dayOfWeek.value)) }
    var start by remember { mutableIntStateOf(9 * 60) }
    var end by remember { mutableIntStateOf(10 * 60 + 30) }
    var place by remember { mutableStateOf("") }
    var cycle by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<String?>(null) }

    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            boxes.forEach { b -> FlatButton(b.title, { box = b.id }, filled = b.id == box, height = 46.dp) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
            DAYS_SHORT.forEachIndexed { i, d ->
                DayButton(d, i + 1 in days, { days = if (i + 1 in days) days - (i + 1) else days + (i + 1) }, Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            FlatButton("Od ${clock(start)}", { picking = "start" }, Modifier.weight(1f))
            FlatButton("Do ${clock(end)}", { picking = "end" }, Modifier.weight(1f))
        }
        NameField(place, { place = it }, "Sala albo miejsce (opcjonalnie)")
        Segmented(listOf(0 to "Co tydzień", 1 to "Co 2, od teraz", 2 to "Co 2, od nast."), cycle, { cycle = it }, onSheet = true)
        if (end <= start) Text("Koniec musi być po początku.", color = Deck.Rec, style = Type.Small)
        FlatButton(
            "Dodaj",
            {
                val week = weekIndex(LocalDate.now())
                onSave(
                    days.sorted().map {
                        Slot(
                            boxId = box, day = it, startMin = start, endMin = end, place = place.trim(),
                            everyWeeks = if (cycle == 0) 1 else 2,
                            weekParity = if (cycle == 0) 0 else Math.floorMod(week + cycle - 1, 2L).toInt(),
                        )
                    },
                )
            },
            Modifier.fillMaxWidth(), filled = true, enabled = days.isNotEmpty() && end > start, height = 54.dp,
        )
        Spacer(Modifier.height(2.dp))
    }
    picking?.let { which ->
        TimeDialog(if (which == "start") start else end, { picking = null }) {
            if (which == "start") {
                val length = end - start
                start = it
                if (end <= start) end = (start + length.coerceAtLeast(45)).coerceAtMost(23 * 60 + 59)
            } else {
                end = it
            }
        }
    }
}
