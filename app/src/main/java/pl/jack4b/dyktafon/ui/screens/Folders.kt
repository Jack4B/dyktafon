package pl.jack4b.dyktafon.ui.screens

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.jack4b.dyktafon.data.SourceFolder
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.SwitchRow
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.work.FolderStatus
import pl.jack4b.dyktafon.work.ImportState

/** Foldery innych aplikacji: lista, dodawanie i wczytywanie. */
@Composable
internal fun FolderSettings() {
    val ui = LocalUi.current
    val folders = ui.graph.folders
    val list by ui.graph.library.dao.sourceFolders().collectAsStateWithLifecycle(emptyList())
    val state by folders.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf<Long?>(null) }
    LifecycleResumeEffect(Unit) {
        ui.launch { folders.refreshAll() }
        onPauseOrDispose { }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) ui.launch {
            runCatching { folders.add(uri) }.onSuccess { open = it }.onFailure { ui.say("Nie da się otworzyć tego folderu") }
        }
    }

    Text(
        "Wskaż folder, w którym inna aplikacja trzyma nagrania. Na kasetę trafią małe kopie, a oryginały zostaną tam, gdzie są.",
        color = Deck.Dim, style = Type.Small,
    )
    Spacer(Modifier.height(10.dp))
    list.forEach { folder ->
        val status = state.folders[folder.id]
        Column(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(if (Deck.modern) 24.dp else 6.dp)).background(Deck.Panel)
                .clickable { open = folder.id }.padding(if (Deck.modern) 18.dp else 14.dp),
        ) {
            Text(folder.name, color = Deck.Ink, style = Type.Strong)
            Text(describe(folder, status, state), color = if (status?.lost == true) Deck.Rec else Deck.Dim, style = Type.Small)
        }
    }
    if (state.compacting > 0) Text(
        "Zmniejszam w tle: ${recordings(state.compacting)}. Można już ich słuchać i zamknąć aplikację.",
        Modifier.padding(vertical = 6.dp), color = Deck.Dim, style = Type.Small,
    )
    state.message?.let { Text(it, Modifier.padding(vertical = 6.dp), color = Deck.Rec, style = Type.Small) }
    Spacer(Modifier.height(8.dp))
    FlatButton("Dodaj folder", { pick.launch(RECORDER_FOLDER) }, Modifier.fillMaxWidth(), filled = list.isEmpty())
    if (list.isEmpty()) {
        Text(
            "Dyktafon Realme zapisuje zwykle w Music, Recordings. W innych aplikacjach folder znajdziesz w ich ustawieniach albo w szczegółach nagrania.",
            Modifier.padding(top = 12.dp), color = Deck.Dim, style = Type.Small,
        )
    }
    list.firstOrNull { it.id == open }?.let { FolderSheet(it, state) { open = null } }
}

/** Od tego miejsca otwiera się systemowy wybór folderu. Gdy go nie ma, system zaczyna po swojemu. */
private val RECORDER_FOLDER = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Music/Recordings")

private fun describe(folder: SourceFolder, status: FolderStatus?, state: ImportState): String = when {
    state.running == folder.id -> "Wczytuję: ${state.done} z ${state.total}" + state.current?.let { "\n$it" }.orEmpty()
    status == null -> "Sprawdzam"
    status.lost -> "Brak dostępu. Odłącz folder i dodaj go jeszcze raz"
    status.found == 0 -> "Nie ma tu nagrań"
    else -> listOfNotNull(
        if (status.fresh.isEmpty()) "Nic nowego" else "Do wczytania: ${recordings(status.fresh.size)}, ${size(status.fresh.sumOf { it.size })}",
        "nieczytelne: ${status.failed.size}".takeIf { status.failed.isNotEmpty() },
    ).joinToString()
}

@Composable
private fun FolderSheet(folder: SourceFolder, state: ImportState, onClose: () -> Unit) {
    val ui = LocalUi.current
    val dao = ui.graph.library.dao
    val tapes by dao.cassettes().collectAsStateWithLifecycle(emptyList())
    var picking by remember { mutableStateOf(false) }
    val status = state.folders[folder.id]
    val tape = tapes.firstOrNull { it.cassette.id == folder.cassetteId }?.cassette
    if (picking) {
        CassettePicker("Kaseta na te nagrania", tape?.boxId, { picking = false }, showUnsorted = false) { id ->
            picking = false
            ui.launch { dao.setSourceCassette(folder.id, id) }
        }
        return
    }
    Sheet(folder.name, onClose) {
        Text(describe(folder, status, state), color = if (status?.lost == true) Deck.Rec else Deck.Dim, style = Type.Body)
        LinkRow("Kaseta", tape?.title ?: "Nowa: ${folder.name}") { picking = true }
        SwitchRow(
            "Wczytuj nowe po otwarciu", "Tylko dźwięk, bez transkrypcji", folder.auto,
            { v -> ui.launch { dao.setSourceAuto(folder.id, v) } },
        )
        Spacer(Modifier.height(14.dp))
        val waiting = status?.fresh.orEmpty().size
        val failed = status?.failed.orEmpty().size
        if (state.running == folder.id) {
            FlatButton("Przerwij wczytywanie", { ui.graph.folders.cancel() }, Modifier.fillMaxWidth())
        } else if (waiting + failed > 0) {
            FlatButton(
                if (waiting > 0) "Wczytaj ${recordings(waiting)}" else "Spróbuj jeszcze raz",
                { ui.graph.folders.start(folder.id) }, Modifier.fillMaxWidth(), filled = true, enabled = state.running == null,
            )
        }
        if (failed > 0) Text(
            "Telefon nie czyta: " + status!!.failed.take(5).joinToString { it.name } + if (failed > 5) " i ${failed - 5} innych" else "",
            Modifier.padding(top = 10.dp), color = Deck.Dim, style = Type.Small,
        )
        Spacer(Modifier.height(8.dp))
        FlatButton("Odłącz folder", { onClose(); ui.launch { ui.graph.folders.remove(folder) } }, Modifier.fillMaxWidth())
        Text("Odłączenie nie usuwa żadnych nagrań.", Modifier.padding(top = 8.dp), color = Deck.Dim, style = Type.Small)
    }
}
