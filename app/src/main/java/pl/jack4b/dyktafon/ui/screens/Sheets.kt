@file:OptIn(ExperimentalMaterial3Api::class)

package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.jack4b.dyktafon.data.Box as TapeBox
import pl.jack4b.dyktafon.data.Cassette
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.deck.Dot
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.SwitchRow
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

@Composable
fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onClose,
    sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    containerColor = Deck.Panel,
    shape = RoundedCornerShape(if (Deck.modern) 34.dp else 14.dp).copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
) {
    Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = if (Deck.modern) 24.dp else 16.dp).padding(bottom = 16.dp)) {
        Text(title, color = Deck.Ink, style = if (Deck.modern) Type.Title.copy(fontSize = 28.sp(), lineHeight = 34.sp()) else Type.Title.copy(fontSize = 25.sp()))
        Spacer(Modifier.height(12.dp))
        content()
    }
}

private fun Int.sp() = androidx.compose.ui.unit.TextUnit(toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

@Composable
fun ColorRow(selected: Int, onSelect: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.SpaceBetween,
) {
    val names = listOf("czerwony", "żółty", "niebieski", "morski", "różowy", "zielony", "fioletowy", "szary")
    Deck.Labels.forEachIndexed { i, color ->
        val on = i == Math.floorMod(selected, Deck.Labels.size)
        Box(
            Modifier.size(38.dp, if (Deck.modern) 38.dp else 44.dp).clip(RoundedCornerShape(if (Deck.modern) 19.dp else 4.dp))
                .then(if (on) Modifier.border(3.dp, Deck.Ink, RoundedCornerShape(if (Deck.modern) 19.dp else 4.dp)) else Modifier)
                .padding(if (on) 5.dp else 0.dp).clip(RoundedCornerShape(if (Deck.modern) 19.dp else 3.dp)).background(color)
                .clickable(role = Role.RadioButton) { onSelect(i) }
                .semantics { contentDescription = names[i]; this.selected = on },
        )
    }
}

@Composable
fun NameField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(if (Deck.modern) 18.dp else 4.dp),
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

@Composable
fun BoxEditor(box: TapeBox?, onClose: () -> Unit, onSave: (title: String, color: Int, itemName: String, autoQueue: Boolean) -> Unit) =
    Sheet(if (box == null) "Nowe pudełko" else "Pudełko", onClose) {
        var title by remember { mutableStateOf(box?.title.orEmpty()) }
        var color by remember { mutableIntStateOf(box?.color ?: 3) }
        var item by remember { mutableStateOf(box?.itemName ?: "Nagranie") }
        var auto by remember { mutableStateOf(box?.autoQueue ?: false) }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            NameField(title, { title = it }, "Przedmiot, projekt albo obszar")
            ColorRow(color) { color = it }
            Text("Nazwa kolejnych nagrań", color = Deck.Ink, style = Type.Strong)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
                listOf("Nagranie", "Wykład", "Lekcja", "Ćwiczenia", "Spotkanie", "Wywiad", "Pomysł").forEach {
                    FlatButton(it, { item = it }, filled = item == it, height = 44.dp)
                }
            }
            NameField(item, { item = it }, "Albo własna nazwa")
            SwitchRow("Transkrybuj to pudełko w nocy", "Nowe nagrania same wejdą do nocnej kolejki", auto, { auto = it })
        }
        Spacer(Modifier.height(10.dp))
        FlatButton("Zapisz", { onSave(title.trim(), color, item, auto) }, Modifier.fillMaxWidth(), filled = true, enabled = title.isNotBlank(), height = 54.dp)
    }

@Composable
fun CassetteEditor(cassette: Cassette?, onClose: () -> Unit, defaultColor: Int = 0, onSave: (title: String, color: Int) -> Unit) =
    Sheet(if (cassette == null) "Nowa kaseta" else "Kaseta", onClose) {
        var title by remember { mutableStateOf(cassette?.title.orEmpty()) }
        var color by remember { mutableIntStateOf(cassette?.color ?: defaultColor) }
        NameField(title, { title = it }, "Temat")
        ColorRow(color) { color = it }
        FlatButton("Zapisz", { onSave(title.trim(), color) }, Modifier.fillMaxWidth(), filled = true, enabled = title.isNotBlank(), height = 54.dp)
    }

@Composable
private fun BoxTabs(boxes: List<TapeBox>, selected: Long?, onSelect: (Long?) -> Unit, looseLabel: String) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 14.dp), Arrangement.spacedBy(7.dp),
) {
    boxes.forEach { b ->
        val on = b.id == selected
        Box(
            Modifier.height(44.dp).clip(RoundedCornerShape(if (Deck.modern) 22.dp else 5.dp)).background(if (on) Deck.label(b.color) else Deck.Ground)
                .clickable(role = Role.Tab) { onSelect(b.id) }.padding(horizontal = 15.dp), Alignment.Center,
        ) { Text(b.title, color = if (on) Deck.onLabel(b.color) else Deck.Ink, style = Type.Strong) }
    }
    Box(
        Modifier.height(44.dp).clip(RoundedCornerShape(if (Deck.modern) 22.dp else 5.dp)).background(if (selected == null) Deck.Fill else Deck.Ground)
            .clickable(role = Role.Tab) { onSelect(null) }.padding(horizontal = 15.dp), Alignment.Center,
    ) { Text(looseLabel, color = if (selected == null) Deck.OnFill else Deck.Ink, style = Type.Strong) }
}

@Composable
private fun SlimSpine(title: String, note: String, color: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(if (Deck.modern) 27.dp else 3.dp)).background(if (Deck.modern) Color.Transparent else Deck.Paper).clickable(onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (Deck.modern) Dot(color, Modifier.padding(start = 0.dp)) else Box(Modifier.width(14.dp).fillMaxHeight().background(Deck.label(color)))
    Text(title, Modifier.weight(1f).padding(horizontal = 12.dp), color = Deck.OnPaper, style = Type.Hand, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(note, Modifier.padding(end = 12.dp), color = Deck.OnPaperDim, style = Type.Small)
}

/** Wybór kasety: przy przenoszeniu nagrań i przy wskazywaniu, gdzie nagrywać. */
@Composable
fun CassettePicker(title: String, startBox: Long?, onClose: () -> Unit, exclude: Long? = null, showUnsorted: Boolean = true, onPick: (Long?) -> Unit) {
    val ui = LocalUi.current
    val boxes by ui.graph.library.dao.boxes().collectAsStateWithLifecycle(emptyList())
    val all by ui.graph.library.dao.cassettes().collectAsStateWithLifecycle(emptyList())
    var box by remember { mutableStateOf(startBox) }
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        CassetteEditor(null, { creating = false }, defaultColor = boxes.firstOrNull { it.id == box }?.color ?: 0) { name, color ->
            ui.launch { onPick(ui.graph.library.createCassette(name, color, box)) }
        }
        return
    }
    Sheet(title, onClose) {
        if (boxes.isNotEmpty()) BoxTabs(boxes, box, { box = it }, "Luzem")
        Column(
            Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp),
        ) {
            all.filter { it.cassette.boxId == box && it.cassette.id != exclude }.forEach {
                SlimSpine(it.cassette.title, recordings(it.memoCount), it.cassette.color) { onPick(it.cassette.id) }
            }
            if (box == null && showUnsorted) SlimSpine("Nieposegregowane", "", 7) { onPick(null) }
            FlatButton("Nowa kaseta", { creating = true }, Modifier.fillMaxWidth(), height = 52.dp)
        }
    }
}

@Composable
fun BoxPicker(onClose: () -> Unit, onPick: (Long?) -> Unit) {
    val boxes by LocalUi.current.graph.library.dao.boxes().collectAsStateWithLifecycle(emptyList())
    Sheet("Przełóż do pudełka", onClose) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            boxes.forEach { b -> SlimSpine(b.title, "", b.color) { onPick(b.id) } }
            FlatButton("Bez pudełka", { onPick(null) }, Modifier.fillMaxWidth(), height = 52.dp)
        }
    }
}

data class MenuItem(val label: String, val danger: Boolean = false, val onClick: () -> Unit)

@Composable
fun MenuSheet(title: String, items: List<MenuItem>, onClose: () -> Unit) = Sheet(title, onClose) {
    // Przy dużej czcionce menu bywa wyższe niż ekran.
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { items.forEach { item ->
        Text(
            item.label,
            Modifier.fillMaxWidth().clickable {
                onClose()
                item.onClick()
            }.padding(vertical = 15.dp),
            color = if (item.danger) Deck.Rec else Deck.Ink, style = Type.Body,
        )
    } }
}

@Composable
fun TextDialog(title: String, initial: String, onClose: () -> Unit, multiline: Boolean = false, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = Deck.Panel, shape = RoundedCornerShape(if (Deck.modern) 30.dp else 10.dp),
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = !multiline,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = { TextButton({ onSave(text.trim()); onClose() }, enabled = multiline || text.isNotBlank()) { Text("Zapisz") } },
        dismissButton = { TextButton(onClose) { Text("Anuluj") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, containerColor = Deck.Panel, shape = RoundedCornerShape(if (Deck.modern) 30.dp else 10.dp),
    title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ onConfirm(); onClose() }) { Text(action, color = Deck.Rec) } },
    dismissButton = { TextButton(onClose) { Text("Anuluj") } },
)

@Composable
fun TimeDialog(minutes: Int, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onClose, containerColor = Deck.Panel, shape = RoundedCornerShape(if (Deck.modern) 30.dp else 10.dp),
        text = { TimePicker(state) },
        confirmButton = { TextButton({ onPick(state.hour * 60 + state.minute); onClose() }) { Text("Ustaw") } },
        dismissButton = { TextButton(onClose) { Text("Anuluj") } },
    )
}

@Composable
fun Tick(on: Boolean) = Box(
    Modifier.size(24.dp).clip(RoundedCornerShape(4.dp))
        .then(if (on) Modifier.background(Deck.Vfd) else Modifier.border(2.dp, Deck.Outline, RoundedCornerShape(4.dp))),
    Alignment.Center,
) { if (on) Icon(Icons.Check, null, Modifier.size(18.dp), Deck.OnVfd) }
