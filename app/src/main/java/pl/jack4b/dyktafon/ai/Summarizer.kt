package pl.jack4b.dyktafon.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.Closeable
import java.io.File
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import pl.jack4b.dyktafon.data.LlmBackend
import pl.jack4b.dyktafon.data.SettingsStore

/** Gemma 4 E2B przez LiteRT-LM: na GPU Mali-G720 (OpenCL) albo na procesorze. */
class Summarizer private constructor(private val engine: Engine) : Closeable {
    suspend fun summarize(transcript: String): SummaryText {
        var parts = SummaryText.split(transcript)
        while (parts.size > 1) {
            val notes = parts.map {
                currentCoroutineContext().ensureActive()
                ask(SummaryText.partPrompt(it))
            }
            val joined = notes.joinToString("\n")
            // Gdyby model nie skracał, ucięcie jest lepsze niż praca bez końca.
            parts = SummaryText.split(if (joined.length < parts.sumOf { it.length } * 3 / 4) joined else joined.take(7_000))
        }
        currentCoroutineContext().ensureActive()
        return SummaryText.parse(ask(SummaryText.prompt(parts.single())))
    }

    private fun ask(prompt: String): String =
        engine.createConversation(
            ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1, seed = 1)),
        ).use { it.sendMessage(prompt).toString().trim() }

    override fun close() = engine.close()

    companion object {
        private fun open(context: Context, models: ModelStore, backend: LlmBackend, threads: Int): Summarizer {
            val engine = Engine(
                EngineConfig(
                    modelPath = models.file(ModelSpec.SUMMARY, ModelSpec.SUMMARY.files.single().name).path,
                    backend = if (backend == LlmBackend.GPU) Backend.GPU() else Backend.CPU(threads),
                    maxNumTokens = 4096,
                    cacheDir = File(context.cacheDir, "litert").apply { mkdirs() }.path,
                ),
            )
            try {
                engine.initialize()
            } catch (e: Throwable) {
                runCatching { engine.close() }
                throw e
            }
            return Summarizer(engine)
        }

        /** Otwiera model na sprawdzonym układzie; przy pierwszym użyciu najpierw go wybiera. */
        suspend fun create(context: Context, models: ModelStore, settings: SettingsStore): Summarizer {
            var s = settings.get()
            if (s.llmBackend == LlmBackend.AUTO) {
                calibrate(context, models, settings)
                s = settings.get()
            }
            return open(context, models, s.llmBackend, s.power.threads)
        }

        /**
         * Porównuje GPU z procesorem na tym telefonie. Na niektórych Mali zgłaszano przekłamane liczby,
         * dlatego GPU musi najpierw bezbłędnie przepisać ciąg liczb, a dopiero potem liczy się czas.
         */
        suspend fun calibrate(context: Context, models: ModelStore, settings: SettingsStore) {
            // Flaga na wypadek, gdyby sterownik zabił proces: przy następnym starcie wybierzemy procesor.
            settings.update { it.copy(gpuProbeRunning = true) }
            val gpu = probe { open(context, models, LlmBackend.GPU, 4) }
            settings.update { it.copy(gpuProbeRunning = false) }
            val threads = settings.get().power.threads
            val cpu = probe { open(context, models, LlmBackend.CPU, threads) }
            val useGpu = gpu is Probe.Good && (cpu !is Probe.Good || gpu.time <= cpu.time)
            settings.update {
                it.copy(
                    llmBackend = if (useGpu) LlmBackend.GPU else LlmBackend.CPU,
                    llmReport = "GPU: ${gpu.text}, procesor: ${cpu.text}",
                )
            }
        }

        private suspend fun probe(open: () -> Summarizer): Probe {
            currentCoroutineContext().ensureActive()
            return try {
                open().use { model ->
                    val mark = TimeSource.Monotonic.markNow()
                    val answer = model.ask("Przepisz dokładnie, bez żadnych zmian:\n$SAMPLE")
                    if (sampleIntact(answer)) Probe.Good(mark.elapsedNow()) else Probe.Bad("przekłamuje liczby")
                }
            } catch (e: Exception) {
                Probe.Bad("nie działa")
            }
        }

        private const val SAMPLE = "Faktura 4817 z 27 marca, kwota 1362 zł, telefon 605 938 214, sala 306, godzina 9:45."

        fun sampleIntact(answer: String): Boolean {
            val numbers = Regex("\\d+")
            return numbers.findAll(answer).map { it.value }.toList() == numbers.findAll(SAMPLE).map { it.value }.toList()
        }
    }

    private sealed interface Probe {
        val text: String

        data class Good(val time: Duration) : Probe {
            override val text get() = "%.1f s".format(time.inWholeMilliseconds / 1000.0)
        }

        data class Bad(override val text: String) : Probe
    }
}
