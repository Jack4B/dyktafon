package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.jack4b.dyktafon.BuildConfig
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.SwipeAction
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.SwitchRow
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.work.Release

/** Wiadomość w bibliotece. Przeciągnięcie w lewo pomija tę wersję. */
@Composable
internal fun UpdateNotice(release: Release, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    var open by remember { mutableStateOf(false) }
    val skip: () -> Unit = { ui.launch { ui.graph.settings.update { it.copy(skippedVersion = release.version) } } }
    SwipeRow(SwipeAction("Pomiń", Icons.Close, removes = true, run = skip), null, modifier) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(if (Deck.modern) 0.dp else 5.dp)).background(Deck.VfdOff)
                .clickable { open = true }.padding(horizontal = if (Deck.modern) 24.dp else 16.dp, vertical = 16.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            Text("Nowa wersja ${release.version}", color = Deck.Ink, style = Type.Strong)
            Text("Zobacz", color = Deck.Vfd, style = Type.Strong)
        }
    }
    if (open) UpdateSheet(release, onSkip = skip) { open = false }
}

/** Część ustawień: wersja, ręczne sprawdzenie i zgoda na sprawdzanie przy otwarciu. */
@Composable
internal fun UpdateSettings(auto: Boolean, onAuto: (Boolean) -> Unit) {
    val updater = LocalUi.current.graph.updater
    val state by updater.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val release = state.release
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (release != null) "Jest wersja ${release.version}" else "Wersja ${BuildConfig.VERSION_NAME}", color = Deck.Ink, style = Type.Strong)
            val note = state.message.takeIf { !open } ?: if (release != null) "Masz ${BuildConfig.VERSION_NAME}" else null
            if (note != null) Text(note, color = Deck.Dim, style = Type.Small)
        }
        if (release != null) {
            FlatButton("Zobacz", { open = true }, filled = true, height = 44.dp)
        } else {
            FlatButton(if (state.checking) "Sprawdzam" else "Sprawdź", { updater.check() }, enabled = !state.checking, height = 44.dp)
        }
    }
    SwitchRow("Sprawdzaj po otwarciu", "Tylko pyta GitHuba o numer wersji, niczego nie pobiera", auto, onAuto)
    if (open && release != null) UpdateSheet(release) { open = false }
}

@Composable
private fun UpdateSheet(release: Release, onSkip: (() -> Unit)? = null, onClose: () -> Unit) {
    val updater = LocalUi.current.graph.updater
    val state by updater.state.collectAsStateWithLifecycle()
    Sheet("Wersja ${release.version}", onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (release.notes.isNotEmpty()) Text(release.notes, color = Deck.Ink, style = Type.Body)
            Text("Nagrania, teksty i ustawienia zostają.", Modifier.padding(top = 10.dp), color = Deck.Dim, style = Type.Small)
        }
        state.message?.let { Text(it, Modifier.padding(top = 10.dp), color = Deck.Rec, style = Type.Strong) }
        Spacer(Modifier.height(16.dp))
        val progress = state.progress
        if (progress != null) {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Deck.VfdOff)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Deck.Vfd))
            }
            Spacer(Modifier.height(10.dp))
            FlatButton("Anuluj pobieranie, ${(progress * 100).toInt()}%", { updater.cancel() }, Modifier.fillMaxWidth())
        } else {
            FlatButton(if (state.ready) "Zainstaluj" else "Pobierz i zainstaluj, ${size(release.bytes)}", { updater.start() }, Modifier.fillMaxWidth(), filled = true)
            if (onSkip != null) {
                Spacer(Modifier.height(8.dp))
                FlatButton("Pomiń tę wersję", { onClose(); onSkip() }, Modifier.fillMaxWidth())
            }
        }
    }
}
