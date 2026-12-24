package pl.jack4b.dyktafon.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import pl.jack4b.dyktafon.Graph
import pl.jack4b.dyktafon.data.RecordTarget

@Serializable data object LibraryKey : NavKey

/** Spis pudełek; w nowym stylu osobny ekran, w wieży to samo co biblioteka. */
@Serializable data object BoxesKey : NavKey

@Serializable data class BoxKey(val id: Long) : NavKey

/** [id] = null to „Nieposegregowane”. [newest] przewija do ostatniego nagrania. */
@Serializable data class CassetteKey(val id: Long?, val newest: Boolean = false) : NavKey

/** Jedno nagranie z tekstem. [query] od razu szuka w jego treści. */
@Serializable data class MemoKey(val id: String, val query: String = "") : NavKey

@Serializable data object RecordKey : NavKey

@Serializable data object PlanKey : NavKey

@Serializable data object SlotsKey : NavKey

@Serializable data class SearchKey(val boxId: Long? = null) : NavKey

@Serializable data object SettingsKey : NavKey

enum class SettingsGroup(val title: String) {
    LOOK("Wygląd"), GESTURES("Gesty"), RECORDING("Nagrywanie"), FOLDERS("Inne aplikacje"), SPEECH("Transkrypcja"),
    PHONE("Praca w tle"), BACKUP("Kopia i kosz"), ABOUT("Aktualizacje"),
}

@Serializable data class SettingsGroupKey(val group: SettingsGroup) : NavKey

/** To, czego ekrany potrzebują od aplikacji: nawigacja, komunikaty i start nagrania. */
class Ui(
    val graph: Graph,
    private val stack: MutableList<NavKey>,
    val snackbar: SnackbarHostState,
    val scope: CoroutineScope,
    val record: (RecordTarget?) -> Unit,
) {
    fun open(key: NavKey) {
        if (stack.lastOrNull() != key) stack.add(key)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Kaseta do kosza, z cofnięciem. */
    fun trashCassette(id: Long) = scope.launch {
        val playing = graph.player.state.value.memoId
        if (playing != null && graph.library.dao.memo(playing)?.cassetteId == id) graph.player.stop()
        val at = graph.library.deleteCassette(id)
        say("Kaseta w koszu", "Cofnij") { graph.library.restoreCassette(id, at) }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    fun say(message: String, action: String? = null, onAction: suspend () -> Unit = {}) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(message, action, duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) onAction()
    }
}

val LocalUi = staticCompositionLocalOf<Ui> { error("Brak Ui") }
