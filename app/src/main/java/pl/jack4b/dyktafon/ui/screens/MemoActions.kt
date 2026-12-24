package pl.jack4b.dyktafon.ui.screens

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.Swipe
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.SettingsGroup
import pl.jack4b.dyktafon.ui.SettingsGroupKey
import pl.jack4b.dyktafon.ui.Ui
import pl.jack4b.dyktafon.ui.deck.Icons
import pl.jack4b.dyktafon.ui.deck.SwipeAction
import pl.jack4b.dyktafon.ui.recordings
import pl.jack4b.dyktafon.ui.shareAudio
import pl.jack4b.dyktafon.ui.shareTranscripts
import pl.jack4b.dyktafon.work.canRun
import pl.jack4b.dyktafon.work.model

/** To, co można zrobić z nagraniem, takie samo na kasecie i na liście ostatnich. */
class MemoActions(private val ui: Ui, private val context: Context) {
    private enum class Page { MENU, RENAME, IMPROVE }

    private val graph = ui.graph
    private var memo by mutableStateOf<Memo?>(null)
    private var page by mutableStateOf(Page.MENU)
    private var moving by mutableStateOf<List<String>>(emptyList())
    private var from: Long? = null

    fun menu(m: Memo) {
        memo = m
        page = Page.MENU
    }

    fun move(ids: List<String>, cassetteId: Long?) {
        moving = ids
        from = cassetteId
    }

    fun request(ids: List<String>, type: JobType, mode: JobMode) {
        if (!graph.models.canRun(type)) {
            ui.say("Najpierw pobierz model: ${type.model!!.title.lowercase()}", "Pobierz") { ui.open(SettingsGroupKey(SettingsGroup.SPEECH)) }
            return
        }
        ui.launch {
            graph.processing.request(ids, type, mode)
            if (mode == JobMode.WINDOW) ui.say("Dodano do nocnej kolejki")
        }
    }

    fun trash(ids: List<String>) = ui.launch {
        if (graph.player.state.value.memoId in ids) graph.player.stop()
        graph.library.trashMemos(ids)
        ui.say("Przeniesiono do kosza: ${recordings(ids.size)}", "Cofnij") { graph.library.dao.restoreMemos(ids) }
    }

    private fun load(id: String, block: suspend (Memo) -> Unit) = ui.launch { graph.library.dao.memo(id)?.let { block(it) } }

    fun openMenu(id: String) = load(id) { menu(it) }

    fun swipe(what: Swipe, id: String, cassetteId: Long?, hasText: Boolean): SwipeAction? = when (what) {
        Swipe.DELETE -> SwipeAction("Usuń", Icons.Trash, danger = true, removes = true) { trash(listOf(id)) }
        Swipe.MOVE -> SwipeAction("Przenieś", Icons.Move) { move(listOf(id), cassetteId) }
        Swipe.SHARE -> SwipeAction("Wyślij", Icons.Share) { load(id) { shareAudio(context, graph, listOf(it)) } }
        // Gest nie nadpisuje gotowego tekstu: ponowna transkrypcja jest w menu nagrania.
        Swipe.NIGHT, Swipe.NOW -> SwipeAction(if (what == Swipe.NIGHT) "W nocy" else "Transkrybuj", if (what == Swipe.NIGHT) Icons.Moon else Icons.Text) {
            if (hasText) ui.say("To nagranie ma już tekst")
            else request(listOf(id), JobType.TRANSCRIBE, if (what == Swipe.NIGHT) JobMode.WINDOW else JobMode.NOW)
        }
        Swipe.NONE -> null
    }

    /** Menu i okna otwierane przez akcje. Ekran umieszcza je raz. */
    @Composable
    fun Sheets(startBox: Long?, onMoved: () -> Unit = {}) {
        memo?.let { m ->
            when (page) {
                Page.MENU -> MenuSheet(m.title, items(m)) { memo = null }
                Page.RENAME -> TextDialog("Nazwa nagrania", m.title, { memo = null }) { ui.launch { graph.library.dao.renameMemo(m.id, it) } }
                Page.IMPROVE -> ImproveSheet(m.id, this) { memo = null }
            }
        }
        if (moving.isNotEmpty()) CassettePicker("Przenieś na kasetę", startBox, { moving = emptyList() }, exclude = from, showUnsorted = from != null) { to ->
            val ids = moving
            val back = from
            moving = emptyList()
            onMoved()
            ui.launch {
                graph.library.moveMemos(ids, to)
                ui.say("Przeniesiono: ${recordings(ids.size)}", "Cofnij") { graph.library.moveMemos(ids, back) }
            }
        }
    }

    private fun show(m: Memo, to: Page) {
        memo = m
        page = to
    }

    private fun items(m: Memo) = listOfNotNull(
        MenuItem("Popraw dźwięk") { show(m, Page.IMPROVE) },
        MenuItem("Zmień nazwę") { show(m, Page.RENAME) },
        MenuItem("Przenieś na inną kasetę") { move(listOf(m.id), m.cassetteId) },
        MenuItem(if (m.improved) "Wyślij poprawiony dźwięk" else "Wyślij dźwięk") { ui.launch { shareAudio(context, graph, listOf(m)) } },
        MenuItem("Wyślij oryginał") { ui.launch { shareAudio(context, graph, listOf(m), original = true) } }.takeIf { m.improved },
        MenuItem("Wyślij transkrypcję") { ui.launch { shareTranscripts(context, m.title, listOf(m)) } }.takeIf { m.transcript != null },
        MenuItem("Streść teraz") { request(listOf(m.id), JobType.SUMMARIZE, JobMode.NOW) }.takeIf { m.searchText.isNotEmpty() },
        MenuItem("Streść w nocy") { request(listOf(m.id), JobType.SUMMARIZE, JobMode.WINDOW) }.takeIf { m.searchText.isNotEmpty() },
        MenuItem("Transkrybuj od nowa") { request(listOf(m.id), JobType.TRANSCRIBE, JobMode.NOW) }.takeIf { m.transcript != null },
        MenuItem("Usuń", danger = true) { trash(listOf(m.id)) },
    )
}

@Composable
fun rememberMemoActions(): MemoActions {
    val ui = LocalUi.current
    val context = LocalContext.current
    return remember(ui, context) { MemoActions(ui, context) }
}
