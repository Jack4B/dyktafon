package pl.jack4b.dyktafon

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.ui.App
import pl.jack4b.dyktafon.ui.importAudio

class MainActivity : ComponentActivity() {
    private var recordRequests by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false
        // Panel GT 7T ma 120 Hz: prosimy o najwyższe odświeżanie przy tej samej rozdzielczości.
        display?.let { d ->
            val best = d.supportedModes.filter { it.physicalWidth == d.mode.physicalWidth }.maxByOrNull { it.refreshRate }
            window.attributes = window.attributes.apply { preferredRefreshRate = best?.refreshRate ?: 0f }
        }
        if (savedInstanceState == null) handle(intent)
        setContent { App(graph, recordRequests) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            ACTION_RECORD -> recordRequests++
            // Plik udostępniony z innej aplikacji, np. z WhatsAppa.
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.let { uri -> graph.scope.launch { importAudio(this@MainActivity, graph, listOf(uri), null) } }
        }
    }

    companion object {
        const val ACTION_RECORD = "pl.jack4b.dyktafon.RECORD"
    }
}
