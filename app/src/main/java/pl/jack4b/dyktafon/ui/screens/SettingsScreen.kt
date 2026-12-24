package pl.jack4b.dyktafon.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.ai.ModelSpec
import pl.jack4b.dyktafon.ai.ModelState
import pl.jack4b.dyktafon.data.LlmBackend
import pl.jack4b.dyktafon.data.Power
import pl.jack4b.dyktafon.data.Quality
import pl.jack4b.dyktafon.data.Settings
import pl.jack4b.dyktafon.data.Style
import pl.jack4b.dyktafon.data.Swipe
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.BuildConfig
import pl.jack4b.dyktafon.ui.PlanKey
import pl.jack4b.dyktafon.ui.SettingsGroup
import pl.jack4b.dyktafon.ui.SettingsGroupKey
import pl.jack4b.dyktafon.ui.Ui
import pl.jack4b.dyktafon.ui.clock
import pl.jack4b.dyktafon.ui.SlotsKey
import pl.jack4b.dyktafon.ui.deck.FlatButton
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.Segmented
import pl.jack4b.dyktafon.ui.deck.SwitchRow
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.deck.waveBar
import pl.jack4b.dyktafon.ui.duration
import pl.jack4b.dyktafon.ui.estimate
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.size
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type
import pl.jack4b.dyktafon.ui.theme.rememberPalette
import pl.jack4b.dyktafon.work.DownloadWorker
import kotlin.math.abs
import kotlin.math.sin

/** Spis grup z tym, co jest w nich ustawione, żeby często nie trzeba było wchodzić głębiej. */
@Composable
fun SettingsScreen() {
    val ui = LocalUi.current
    val graph = ui.graph
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val models by graph.models.states.collectAsStateWithLifecycle()
    val trash by graph.library.dao.trash().collectAsStateWithLifecycle(emptyList())
    val update by graph.updater.state.collectAsStateWithLifecycle()
    val folders by graph.library.dao.sourceFolders().collectAsStateWithLifecycle(emptyList())
    val exempt = rememberExempt()
    SettingsPage("Ustawienia") {
        SettingsGroup.entries.forEach { group ->
            val (icon, note) = when (group) {
                SettingsGroup.LOOK -> Icons.Palette to s.style.label + if (s.systemColors) ", kolory systemowe" else ""
                SettingsGroup.GESTURES -> Icons.Swipe to "W lewo: ${s.swipeLeft.label.lowercase()}, w prawo: ${s.swipeRight.label.lowercase()}"
                SettingsGroup.RECORDING -> Icons.Mic to "${s.quality.label}, ${s.quality.hint}"
                SettingsGroup.FOLDERS -> Icons.Folder to if (folders.isEmpty()) "Wczytaj nagrania z ich folderów" else folders.joinToString { it.name }
                SettingsGroup.SPEECH -> Icons.Text to when {
                    models[ModelSpec.POLISH] != ModelState.Ready ->
                        if (models[ModelSpec.SPEECH] == ModelState.Ready) "Jest dokładniejszy model do polskiego" else "Pobierz model, żeby zacząć"
                    s.planEnabled -> "W nocy, ${clock(s.windowStart)}–${clock(s.windowEnd)}"
                    else -> "Tylko ręcznie"
                }
                SettingsGroup.PHONE -> Icons.Moon to if (exempt) "Oszczędzanie baterii zdjęte" else "Wymaga zgody na działanie w nocy"
                SettingsGroup.BACKUP -> Icons.Box to if (trash.isEmpty()) "Kosz pusty" else "W koszu: ${recordings(trash.size)}"
                SettingsGroup.ABOUT -> Icons.Update to (update.release?.let { "Jest wersja ${it.version}" } ?: "Wersja ${BuildConfig.VERSION_NAME}")
            }
            GroupRow(icon, group.title, note, highlight = group == SettingsGroup.ABOUT && update.release != null) { ui.open(SettingsGroupKey(group)) }
        }
    }
}

@Composable
fun SettingsGroupScreen(group: SettingsGroup) = SettingsPage(group.title) {
    when (group) {
        SettingsGroup.LOOK -> LookSettings()
        SettingsGroup.GESTURES -> GestureSettings()
        SettingsGroup.RECORDING -> RecordingSettings()
        SettingsGroup.FOLDERS -> FolderSettings()
        SettingsGroup.SPEECH -> SpeechSettings()
        SettingsGroup.PHONE -> PhoneSettings()
        SettingsGroup.BACKUP -> BackupSettings()
        SettingsGroup.ABOUT -> AboutSettings()
    }
}

@Composable
private fun SettingsPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    Screen {
        TopBar(title, { ui.back() })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = if (Deck.modern) 24.dp else 20.dp).navigationBarsPadding().padding(top = 12.dp, bottom = 24.dp),
            content = content,
        )
    }
}

@Composable
private fun GroupRow(icon: ImageVector, title: String, note: String, highlight: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (Deck.modern) Modifier else Modifier.padding(vertical = 5.dp).clip(RoundedCornerShape(6.dp)).background(Deck.Panel))
        .clickable(onClick = onClick).padding(horizontal = if (Deck.modern) 0.dp else 18.dp, vertical = 15.dp),
    Arrangement.spacedBy(18.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(26.dp), if (Deck.modern) Deck.Ink else Deck.Vfd)
    Column(Modifier.weight(1f)) {
        Text(title, color = Deck.Ink, style = Type.Strong)
        Text(note, color = if (highlight) Deck.Vfd else Deck.Dim, style = Type.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Czy system pozwala pracować w tle; sprawdzane po każdym powrocie na ekran. */
@Composable
private fun rememberExempt(): Boolean {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        exempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        onPauseOrDispose { }
    }
    return exempt
}

private fun Ui.change(block: (Settings) -> Settings) = launch { graph.settings.update(block) }

@Composable
private fun LookSettings() {
    val ui = LocalUi.current
    val graph = ui.graph
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Style.entries.forEach { style ->
            StyleCard(style, s.style == style, s.systemColors, Modifier.weight(1f)) { ui.change { it.copy(style = style) } }
        }
    }
    Spacer(Modifier.height(12.dp))
    SwitchRow(
        "Kolory systemowe",
        if (Deck.modern) "Barwy z tapety telefonu. Pudełka zostają w swoich kolorach." else "Wyświetlacz świeci barwą z tapety telefonu.",
        s.systemColors, { v -> ui.change { it.copy(systemColors = v) } },
    )
    if (Deck.modern) Text("Jasny albo ciemny, tak jak ustawiony jest telefon.", Modifier.padding(top = 8.dp), color = Deck.Dim, style = Type.Small)
}

@Composable
private fun GestureSettings() {
    val ui = LocalUi.current
    val graph = ui.graph
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    var swiping by remember { mutableStateOf<String?>(null) }
    LinkRow("Nagranie w lewo", s.swipeLeft.label) { swiping = "left" }
    LinkRow("Nagranie w prawo", s.swipeRight.label) { swiping = "right" }
    Text(
        "Na liście kaset w lewo usuwa, a w prawo przekłada do innego pudełka. Przeciągnięcie po fali przewija, a po ${if (Deck.modern) "liczniku" else "kasecie"} zmienia nagranie.",
        color = Deck.Dim, style = Type.Small,
    )
    swiping?.let { side ->
        MenuSheet(
            if (side == "left") "W lewo" else "W prawo",
            Swipe.entries.map { w -> MenuItem(w.label) { ui.change { if (side == "left") it.copy(swipeLeft = w) else it.copy(swipeRight = w) } } },
        ) { swiping = null }
    }
}

@Composable
private fun RecordingSettings() {
    val ui = LocalUi.current
    val graph = ui.graph
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    Segmented(Quality.entries.map { it to it.label }, s.quality, { v -> ui.change { it.copy(quality = v) } })
    Text("Opus ${s.quality.bitrate / 1000} kb/s, ${s.quality.hint}", Modifier.padding(top = 6.dp), color = Deck.Dim, style = Type.Small)
    SwitchRow("Pomijaj ciszę", "Taśma staje, gdy nikt nie mówi", s.skipSilence, { v -> ui.change { it.copy(skipSilence = v) } })
    SwitchRow("Data w nazwie nagrania", "Na przykład: Wykład 3, 16 grudnia", s.autoName, { v -> ui.change { it.copy(autoName = v) } })
    LinkRow("Stałe terminy", "Zajęcia, wykłady, spotkania") { ui.open(SlotsKey) }
}

@Composable
private fun SpeechSettings() {
    val ui = LocalUi.current
    val graph = ui.graph
    val context = LocalContext.current
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val models by graph.models.states.collectAsStateWithLifecycle()
    var download by remember { mutableStateOf<ModelSpec?>(null) }
    var remove by remember { mutableStateOf<ModelSpec?>(null) }
    Text("Wszystko liczy się na miejscu. Internet jest potrzebny tylko do pobrania.", color = Deck.Dim, style = Type.Small)
    Spacer(Modifier.height(8.dp))
    ModelSpec.entries.forEach { spec ->
        ModelRow(
            spec, models[spec] ?: ModelState.Missing,
            {
                val metered = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
                if (metered) download = spec else DownloadWorker.start(context, spec, wifiOnly = true)
            },
            { DownloadWorker.cancel(context, spec) }) { remove = spec }
    }
    if (s.llmReport.isNotEmpty() || models[ModelSpec.SUMMARY] == ModelState.Ready) {
        Text("Streszczenia licz na", Modifier.padding(top = 10.dp, bottom = 6.dp), color = Deck.Ink, style = Type.Strong)
        Segmented(
            listOf(LlmBackend.AUTO to "Sam wybierz", LlmBackend.GPU to "GPU", LlmBackend.CPU to "Procesor"),
            s.llmBackend, { v -> ui.change { it.copy(llmBackend = v, llmReport = if (v == LlmBackend.AUTO) "" else it.llmReport) } },
        )
        Text(
            s.llmReport.ifEmpty { "Przy pierwszym streszczeniu telefon porówna GPU z procesorem i wybierze szybszy, który nie myli liczb." },
            Modifier.padding(top = 6.dp), color = Deck.Dim, style = Type.Small,
        )
    }

    Section("Moc transkrypcji")
    Segmented(Power.entries.map { it to it.label }, s.power, { v -> ui.change { it.copy(power = v) } })
    Text(
        s.power.hint + if (s.measuredSpeed > 0) ". Godzina nagrania zajmuje teraz ${estimate(3_600_000, s.measuredSpeed)}" else "",
        Modifier.padding(top = 6.dp), color = Deck.Dim, style = Type.Small,
    )
    LinkRow("Godziny pracy i kolejka", if (s.planEnabled) "Plan włączony" else "Tylko ręcznie") { ui.open(PlanKey) }
    download?.let { spec ->
        Sheet("Pobrać przez dane komórkowe?", { download = null }) {
            Text("Model waży ${size(spec.totalBytes)}. Możesz też poczekać na Wi-Fi, pobieranie ruszy wtedy samo.", color = Deck.Dim, style = Type.Body)
            Spacer(Modifier.height(16.dp))
            FlatButton("Poczekaj na Wi-Fi", { DownloadWorker.start(context, spec, wifiOnly = true); download = null }, Modifier.fillMaxWidth(), filled = true)
            Spacer(Modifier.height(8.dp))
            FlatButton("Pobierz teraz", { DownloadWorker.start(context, spec, wifiOnly = false); download = null }, Modifier.fillMaxWidth())
        }
    }
    remove?.let { spec ->
        ConfirmDialog("Usunąć model?", "Zwolni ${size(spec.totalBytes)}. Gotowe teksty zostaną, model można pobrać ponownie.", "Usuń", { remove = null }) { graph.models.delete(spec) }
    }
}

@SuppressLint("BatteryLife") // Aplikacja instalowana poza sklepem, praca w oknie nocnym to jej główna funkcja.
@Composable
private fun PhoneSettings() {
    val context = LocalContext.current
    val exempt = rememberExempt()
    Text(
        "Realme UI potrafi uśpić aplikację w nocy. Zdejmij oszczędzanie baterii, a w informacjach o aplikacji zezwól na autostart i działanie w tle.",
        color = Deck.Dim, style = Type.Small,
    )
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FlatButton(
            if (exempt) "Oszczędzanie zdjęte" else "Zdejmij oszczędzanie",
            { context.startActivity(Intent(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))) },
            Modifier.weight(1f), filled = !exempt, enabled = !exempt,
        )
        FlatButton(
            "Informacje o aplikacji",
            { context.startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) },
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun BackupSettings() {
    val ui = LocalUi.current
    val graph = ui.graph
    val context = LocalContext.current
    val trash by graph.library.dao.trash().collectAsStateWithLifecycle(emptyList())
    var showTrash by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }

    fun backupJob(label: String, block: suspend () -> String) {
        busy = label
        // W zakresie aplikacji: wyjście z ekranu nie urywa kopii w połowie.
        graph.scope.launch {
            val message = runCatching { block() }.getOrElse { it.message ?: "Nie udało się" }
            busy = null
            ui.say(message)
        }
    }
    val app = context.applicationContext
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) backupJob("Zapisuję kopię") { graph.backup.export(app, uri); "Kopia zapisana" }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backupJob("Wczytuję kopię") { "Wczytano: ${recordings(graph.backup.import(app, uri))}" }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FlatButton("Zapisz kopię", { export.launch("dyktafon-${LocalDate.now()}.zip") }, Modifier.weight(1f), enabled = busy == null)
        FlatButton("Wczytaj kopię", { import.launch(arrayOf("application/zip", "application/octet-stream")) }, Modifier.weight(1f), enabled = busy == null)
    }
    Text(busy ?: "Wczytuje też eksport z oryginalnego Diktafonu.", Modifier.padding(top = 6.dp), color = if (busy != null) Deck.Vfd else Deck.Dim, style = Type.Small)
    LinkRow("Kosz", if (trash.isEmpty()) "Pusty" else "${recordings(trash.size)}, znikną po 30 dniach") { showTrash = true }
    if (showTrash) Sheet("Kosz", { showTrash = false }) {
        if (trash.isEmpty()) Text("Kosz jest pusty.", color = Deck.Dim, style = Type.Body)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            trash.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.title, color = Deck.Ink, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${duration(m.durationMs)}, ${size(m.sizeBytes)}", color = Deck.Dim, style = Type.Small)
                    }
                    FlatButton("Przywróć", { ui.launch { graph.library.dao.restoreMemos(listOf(m.id)) } }, height = 44.dp)
                }
            }
        }
        if (trash.isNotEmpty()) {
            var sure by remember { mutableStateOf(false) }
            Spacer(Modifier.height(10.dp))
            FlatButton(
                if (sure) "Na pewno? Tego nie da się cofnąć" else "Opróżnij kosz",
                { if (sure) ui.launch { graph.library.eraseMemos(trash) } else sure = true },
                Modifier.fillMaxWidth(), color = Deck.Rec,
            )
        }
    }
}

@Composable
private fun AboutSettings() {
    val ui = LocalUi.current
    val graph = ui.graph
    val s by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    UpdateSettings(s.checkUpdates) { v -> ui.change { it.copy(checkUpdates = v) } }

    Text(
        "Transkrypcja: Parakeet TDT 0.6b v3 (NVIDIA, CC BY 4.0) i sherpa-onnx. Odszumianie: DPDFNet (Ceva, Apache 2.0). Streszczenia: Gemma 4 E2B (Google, Apache 2.0). Pomysł: Diktafon, Jaromír Janisch (MIT).",
        Modifier.padding(top = 24.dp), color = Deck.Dim, style = Type.Small,
    )
}

/** Miniatura rysowana barwami danego stylu, więc pokazuje to, co się wybiera. */
@Composable
private fun StyleCard(style: Style, on: Boolean, system: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.selectable(on, role = Role.RadioButton, onClick = onClick), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    val p = rememberPalette(style, system)
    val corner = if (style == Style.MODERN) 26.dp else 8.dp
    Canvas(
        Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(corner)).background(p.ground)
            .border(if (on) 3.dp else 1.dp, if (on) Deck.Vfd else Deck.Outline, RoundedCornerShape(corner)),
    ) {
        val u = size.width / 100f
        val r = CornerRadius(1.5f * u)
        if (p.modern) {
            // Dwie fale i linia ciszy z kropką: cały styl w pigułce.
            repeat(2) { row ->
                repeat(25) { i -> waveBar((2 + i * 4) * u, 0.15f + 0.8f * abs(sin(i * 0.9f + row * 2) * sin(i * 0.31f + 1)), p.labels[3 - row], 15 * u, (14 + row * 19) * u) }
            }
            val y = size.height - 13 * u
            drawLine(p.ink, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
            drawCircle(p.ground, 11 * u, Offset(size.width / 2, y))
            drawCircle(p.rec, 8 * u, Offset(size.width / 2, y))
        } else {
            drawRoundRect(p.accentSoft, Offset(9 * u, 10 * u), Size(82 * u, 15 * u), r)
            repeat(12) { i -> drawRect(p.accent, Offset((14 + i * 6) * u, (18 - i % 4 * 2) * u), Size(2 * u, (3 + i % 4 * 2) * u)) }
            repeat(2) { i ->
                drawRoundRect(p.paper, Offset(9 * u, (31 + i * 12) * u), Size(82 * u, 9 * u), r)
                drawRect(p.labels[i * 3], Offset(9 * u, (31 + i * 12) * u), Size(12 * u, 9 * u))
            }
            repeat(4) { i -> drawRoundRect(if (i == 3) p.rec else Color(0xFFCFC8BA), Offset((9 + i * 21) * u, size.height - 16 * u), Size(19 * u, 13 * u), r) }
        }
    }
    Text(style.label, color = if (on) Deck.Vfd else Deck.Ink, style = Type.Strong)
}

@Composable
private fun Section(title: String) = SectionTitle(title, Modifier.padding(top = 26.dp, bottom = 8.dp))

@Composable
internal fun LinkRow(title: String, note: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp),
) {
    Text(title, color = Deck.Ink, style = Type.Strong)
    Text(note, color = Deck.Dim, style = Type.Small)
}

@Composable
private fun ModelRow(spec: ModelSpec, state: ModelState, onDownload: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(if (Deck.modern) 24.dp else 6.dp)).background(Deck.Panel).padding(if (Deck.modern) 18.dp else 14.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(spec.title, color = Deck.Ink, style = Type.Strong)
            Text("${spec.about}. ${size(spec.totalBytes)}", color = Deck.Dim, style = Type.Small)
            if (state is ModelState.Failed) Text(state.message, color = Deck.Rec, style = Type.Small)
        }
        when (state) {
            ModelState.Ready -> FlatButton("Usuń", onDelete, height = 44.dp)
            is ModelState.Downloading -> FlatButton("Anuluj", onCancel, height = 44.dp)
            else -> FlatButton("Pobierz", onDownload, filled = true, height = 44.dp)
        }
    }
    if (state is ModelState.Downloading) {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(8.dp).clip(RoundedCornerShape(2.dp)).background(Deck.VfdOff)) {
            Box(Modifier.fillMaxWidth(state.fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Deck.Vfd))
        }
        Text("${(state.fraction * 100).toInt()}%", Modifier.padding(top = 4.dp), color = Deck.Vfd, style = Type.Small)
    }
}
