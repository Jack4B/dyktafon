package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.ai.ModelState
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.QueueItem
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.SettingsGroup
import pl.jack4b.dyktafon.ui.SettingsGroupKey
import pl.jack4b.dyktafon.ui.clock
import pl.jack4b.dyktafon.ui.deck.Digits
import pl.jack4b.dyktafon.ui.deck.Dot
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.IconKey
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.KeyBar
import pl.jack4b.dyktafon.ui.deck.KeyLook
import pl.jack4b.dyktafon.ui.deck.PianoKey
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.SwipeAction
import pl.jack4b.dyktafon.ui.deck.SwipeRow
import pl.jack4b.dyktafon.ui.deck.SwitchRow
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.Vfd
import pl.jack4b.dyktafon.ui.deck.VfdText
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.estimate
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.ui.verb

@Composable
fun PlanScreen() {
    val ui = LocalUi.current
    val graph = ui.graph
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val queue by graph.library.dao.queue().collectAsStateWithLifecycle(emptyList())
    val models by graph.models.states.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<String?>(null) }

    fun change(block: (Settings) -> Settings) = ui.launch {
        graph.settings.update(block)
        graph.processing.kick()
    }

    val left = queue.filter { it.job.type == JobType.TRANSCRIBE && it.job.state != JobState.FAILED }
        .sumOf { (it.durationMs - it.job.progressMs).coerceAtLeast(0) }

    Screen {
        TopBar("Transkrypcja", { ui.back() })
        Vfd(Modifier.padding(horizontal = 16.dp)) {
            Column {
                if (s.planEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Digits(clock(s.windowStart), 38)
                        VfdText("–", Modifier.padding(horizontal = 8.dp))
                        Digits(clock(s.windowEnd), 38)
                    }
                    Spacer(Modifier.height(9.dp))
                }
                VfdText(
                    when {
                        queue.any { it.job.state == JobState.RUNNING } -> "Pracuję, zostało ${duration(left)} nagrań"
                        queue.isEmpty() && !s.planEnabled -> "Nic nie rusza samo. Zlecasz przy nagraniu."
                        queue.isEmpty() -> "Kolejka pusta"
                        else -> "W kolejce: ${recordings(queue.size)}, ${duration(left)}"
                    },
                )
                estimate(left, s.measuredSpeed)?.let { VfdText("Czas pracy telefonu: $it") }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = if (Deck.modern) 24.dp else 20.dp, vertical = 14.dp)) {
            if (models[ModelSpec.POLISH] != ModelState.Ready && models[ModelSpec.SPEECH] != ModelState.Ready) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(if (Deck.modern) 24.dp else 6.dp)).background(Deck.Panel).padding(16.dp),
                        Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Do transkrypcji potrzebny jest model mowy (672 MB). Pobierasz go raz, potem działa bez internetu.", color = Deck.Ink, style = Type.Small)
                        FlatButton("Przejdź do pobierania", { ui.open(SettingsGroupKey(SettingsGroup.SPEECH)) }, Modifier.fillMaxWidth(), filled = true)
                    }
                }
            }
            item {
                SwitchRow("Pracuj w wyznaczonych godzinach", "Kolejka rusza sama tylko w tym oknie", s.planEnabled, { on -> change { it.copy(planEnabled = on) } })
            }
            if (s.planEnabled) {
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
                        FlatButton("Od ${clock(s.windowStart)}", { picking = "start" }, Modifier.weight(1f))
                        FlatButton("Do ${clock(s.windowEnd)}", { picking = "end" }, Modifier.weight(1f))
                    }
                }
                item { SwitchRow("Tylko na ładowarce", "Odłączenie zatrzymuje pracę, postęp zostaje", s.onlyCharging, { on -> change { it.copy(onlyCharging = on) } }) }
                item { SwitchRow("Kolejkuj każde nowe nagranie", "Wyłączone: decydujesz przy nagraniu albo pudełku", s.autoQueue, { on -> change { it.copy(autoQueue = on) } }) }
            }
            item { SwitchRow("Przerwa, gdy telefon się grzeje", "Wznowi, gdy ostygnie", s.pauseWhenHot, { on -> change { it.copy(pauseWhenHot = on) } }) }
            item {
                SwitchRow(
                    "Po transkrypcji zrób streszczenie",
                    if (models[ModelSpec.SUMMARY] == ModelState.Ready) "Temat, kilka zdań i zadania" else "Wymaga modelu streszczeń z ustawień",
                    s.autoSummary, { on -> change { it.copy(autoSummary = on) } },
                )
            }
            if (queue.isNotEmpty()) item { SectionTitle("Kolejka", Modifier.padding(top = 16.dp, bottom = 8.dp)) }
            items(queue, key = { it.job.id }) { item ->
                val cancel: () -> Unit = { ui.launch { graph.processing.cancel(item.job.id) } }
                SwipeRow(SwipeAction("Usuń z kolejki", Icons.Close, danger = true, removes = true, run = cancel), null, Modifier.animateItem()) {
                    QueueRow(item, Modifier, cancel)
                }
            }
        }
        if (queue.any { it.job.state == JobState.FAILED || it.job.mode == JobMode.WINDOW }) {
            KeyBar {
                PianoKey("Uruchom całą kolejkę teraz", {
                    if (models.values.none { it == ModelState.Ready }) ui.say("Najpierw pobierz model mowy", "Pobierz") { ui.open(SettingsGroupKey(SettingsGroup.SPEECH)) }
                    else ui.launch { graph.processing.runAllNow() }
                }, icon = Icons.Play, text = "Uruchom teraz", look = KeyLook.MAIN)
            }
        }
    }
    picking?.let { which ->
        TimeDialog(if (which == "start") s.windowStart else s.windowEnd, { picking = null }) { m ->
            change { if (which == "start") it.copy(windowStart = m) else it.copy(windowEnd = m) }
        }
    }
}

@Composable
private fun QueueRow(item: QueueItem, modifier: Modifier, onCancel: () -> Unit) = Row(
    modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (Deck.modern) Dot(item.cassetteColor ?: 7) else Box(Modifier.size(8.dp, 40.dp).clip(RoundedCornerShape(2.dp)).background(Deck.label(item.cassetteColor ?: 7)))
    Spacer(Modifier.width(if (Deck.modern) 18.dp else 12.dp))
    Column(Modifier.weight(1f)) {
        Text(item.memoTitle, color = Deck.Ink, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val job = item.job
        val status = when (job.state) {
            JobState.FAILED -> job.error ?: "nie udało się"
            JobState.RUNNING -> if (job.type != JobType.SUMMARIZE) "${job.type.verb()} ${(job.progressMs * 100 / item.durationMs.coerceAtLeast(1)).coerceAtMost(100)}%" else "streszczam"
            JobState.QUEUED -> job.type.verb() + if (job.mode == JobMode.NOW) ", zaraz ruszy" else ", w nocy"
        }
        Text("${item.cassetteTitle ?: "Nieposegregowane"}, ${duration(item.durationMs)}", color = Deck.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(status, color = if (job.state == JobState.FAILED) Deck.Rec else Deck.Vfd, style = Type.Small)
    }
    IconKey(Icons.Close, "Usuń z kolejki: ${item.memoTitle}", onCancel, tint = Deck.Dim)
}

/** Dzień, godziny i cykl dla stałego terminu. */
@Composable
fun DayButton(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
    modifier.height(46.dp).clip(RoundedCornerShape(if (Deck.modern) 23.dp else 5.dp)).background(if (on) Deck.Fill else Deck.Ground)
        .clickable(role = Role.Checkbox, onClick = onClick), Alignment.Center,
) { Text(label, color = if (on) Deck.OnFill else Deck.Ink, style = Type.Strong) }
