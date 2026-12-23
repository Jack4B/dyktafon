package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.counter
import pl.jack4b.dyktafon.ui.deck.CassetteArt
import pl.jack4b.dyktafon.ui.deck.Digits
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.Vfd
import pl.jack4b.dyktafon.ui.deck.VfdText
import pl.jack4b.dyktafon.ui.deck.VuMeter
import pl.jack4b.dyktafon.ui.deck.rememberReelAngle
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.plural
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

/** Umowna długość taśmy do rysowania szpul: strona kasety C-90. */
private const val SIDE_MS = 45 * 60_000f

@Composable
fun RecordScreen() {
    val ui = LocalUi.current
    val recorder = ui.graph.recorder
    val s by recorder.state.collectAsStateWithLifecycle()
    val settings by ui.graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val moving = s.active && !s.paused && !s.silent
    val angle = rememberReelAngle(moving)

    Screen {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val color = if (s.paused) Deck.Amber else Deck.Rec
                Icon(if (s.paused) Icons.Pause else Icons.Record, null, Modifier.size(20.dp), color)
                Spacer(Modifier.width(8.dp))
                Text(if (s.paused) "Pauza" else if (s.silent) "Czekam na głos" else "Nagrywanie", color = color, style = Type.Key)
            }
            Text("Opus ${settings.quality.bitrate / 1000} kb/s", color = Deck.Dim, style = Type.Small)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            // Długie nagranie nie potrzebuje 120 Hz: 60 klatek wystarcza szpulom i oszczędza baterię.
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Deck.Shelf).padding(16.dp).preferredFrameRate(60f),
                Alignment.Center,
            ) {
                CassetteArt(
                    s.target.cassetteTitle ?: "Nieposegregowane", s.target.color, Modifier.fillMaxWidth(),
                    note = s.target.boxTitle.orEmpty(),
                    progress = { (s.elapsedMs / SIDE_MS) % 1f }, angle = { angle.floatValue },
                )
            }
            Spacer(Modifier.height(14.dp))
            Vfd {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Digits(counter(s.elapsedMs), if (s.elapsedMs >= 3_600_000) 44 else 58)
                    VfdText(
                        listOfNotNull(
                            size(s.bytes),
                            "bez ciszy ${duration(s.skippedMs)}".takeIf { settings.skipSilence },
                            plural(s.marks.size, "znacznik", "znaczniki", "znaczników").takeIf { s.marks.isNotEmpty() },
                        ).joinToString("\n"),
                        align = TextAlign.End,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().preferredFrameRate(60f), Arrangement.spacedBy(10.dp)) {
                VuMeter("VU", { s.rmsDb + 4 }, Modifier.weight(1f))
                VuMeter("SZCZYT", { s.peakDb - 6 }, Modifier.weight(1f))
            }
            Text(
                if (settings.skipSilence) "Dłuższa cisza jest pomijana, więc plik wyjdzie krótszy niż spotkanie." else "Możesz zgasić ekran, nagrywanie trwa dalej.",
                Modifier.fillMaxWidth().padding(vertical = 14.dp), color = Deck.Dim, style = Type.Small, textAlign = TextAlign.Center,
            )
        }
        KeyBar {
            PianoKey("Dodaj znacznik", recorder::mark, icon = Icons.Flag, enabled = !s.paused)
            PianoKey(if (s.paused) "Wznów" else "Pauza", recorder::togglePause, icon = Icons.Pause, held = s.paused)
            PianoKey("Zatrzymaj i zapisz", recorder::stop, icon = Icons.Stop, text = "Stop", weight = 1.6f)
            PianoKey("Nagrywanie włączone", {}, icon = Icons.Record, look = KeyLook.RECORD, held = !s.paused, enabled = false)
        }
    }
}
