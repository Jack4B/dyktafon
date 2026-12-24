package pl.jack4b.dyktafon.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pl.jack4b.dyktafon.Graph
import pl.jack4b.dyktafon.audio.RecorderService
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.ui.screens.BoxScreen
import pl.jack4b.dyktafon.ui.screens.CassetteScreen
import pl.jack4b.dyktafon.ui.screens.MemoScreen
import pl.jack4b.dyktafon.ui.screens.LibraryScreen
import pl.jack4b.dyktafon.ui.screens.PlanScreen
import pl.jack4b.dyktafon.ui.screens.RecordScreen
import pl.jack4b.dyktafon.ui.screens.SearchScreen
import pl.jack4b.dyktafon.ui.screens.SettingsGroupScreen
import pl.jack4b.dyktafon.ui.screens.SettingsScreen
import pl.jack4b.dyktafon.ui.screens.ShelfScreen
import pl.jack4b.dyktafon.ui.screens.SlotsScreen
import pl.jack4b.dyktafon.ui.screens.TodayScreen
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.DyktafonTheme

@Composable
fun App(
    graph: Graph,
    recordRequests: Int = 0,
    stack: NavBackStack<NavKey> = rememberNavBackStack(LibraryKey),
) {
    val settings by graph.settings.flow.collectAsStateWithLifecycle(null)
    // Bez tego nowy styl zaczynałby się mignięciem starego.
    settings?.let { s -> DyktafonTheme(s.style, s.systemColors) { Main(graph, recordRequests, stack) } }
}

@Composable
private fun Main(graph: Graph, recordRequests: Int, stack: NavBackStack<NavKey>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var wanted by remember { mutableStateOf<RecordTarget?>(null) }

    fun begin(target: RecordTarget?) {
        graph.player.pause()
        graph.recorder.start(target ?: RecordTarget())
        if (graph.recorder.state.value.active) RecorderService.launch(context)
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) begin(wanted)
    }
    val ui = remember(stack) {
        Ui(graph, stack, snackbar, scope) { target ->
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                begin(target)
            } else {
                wanted = target
                permissions.launch(
                    listOfNotNull(
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 },
                    ).toTypedArray(),
                )
            }
        }
    }

    // Kafelek i skrót z ikony: od razu nagrywamy na podpowiedziane miejsce.
    LaunchedEffect(recordRequests) {
        if (recordRequests > 0) ui.record(graph.library.suggestTarget())
    }

    // Ekran nagrywania wynika ze stanu nagrywarki, więc zgadza się także po powrocie z powiadomienia.
    val recording by remember { graph.recorder.state.map { it.active }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null)
    LaunchedEffect(recording) {
        if (recording == null) return@LaunchedEffect
        if (recording == true) {
            if (RecordKey !in stack) stack.add(RecordKey)
        } else if (RecordKey in stack) {
            stack.remove(RecordKey)
            val result = graph.recorder.state.value
            val key = CassetteKey(result.target.cassetteId, newest = true)
            if ((stack.lastOrNull() as? CassetteKey)?.id != key.id || stack.lastOrNull() !is CassetteKey) stack.add(key)
        }
    }
    val error by remember { graph.recorder.state.map { it.error }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
    LaunchedEffect(error) {
        error?.let {
            ui.say(it)
            graph.recorder.clearError()
        }
    }

    CompositionLocalProvider(LocalUi provides ui) {
        Box(Modifier.fillMaxSize().background(Deck.Ground)) {
            NavDisplay(
                backStack = stack,
                onBack = { ui.back() },
                transitionSpec = {
                    (slideInHorizontally(tween(220)) { it / 5 } + fadeIn(tween(160))) togetherWith fadeOut(tween(120))
                },
                popTransitionSpec = {
                    fadeIn(tween(160)) togetherWith (slideOutHorizontally(tween(220)) { it / 5 } + fadeOut(tween(140)))
                },
                entryProvider = entryProvider {
                    entry<LibraryKey> { if (Deck.modern) TodayScreen() else LibraryScreen() }
                    entry<BoxesKey> { if (Deck.modern) ShelfScreen() else LibraryScreen() }
                    entry<BoxKey> { BoxScreen(it.id) }
                    entry<CassetteKey> { CassetteScreen(it.id, it.newest) }
                    entry<MemoKey> { MemoScreen(it.id, it.query) }
                    entry<RecordKey> { RecordScreen() }
                    entry<PlanKey> { PlanScreen() }
                    entry<SlotsKey> { SlotsScreen() }
                    entry<SearchKey> { SearchScreen(it.boxId) }
                    entry<SettingsKey> { SettingsScreen() }
                    entry<SettingsGroupKey> { SettingsGroupScreen(it.group) }
                },
            )
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (Deck.modern) 132.dp else 92.dp)) {
                Snackbar(
                    it, shape = RoundedCornerShape(if (Deck.modern) 26.dp else 4.dp),
                    containerColor = Deck.Fill, contentColor = Deck.OnFill, actionColor = Deck.palette.onFillAccent,
                )
            }
        }
    }
}
