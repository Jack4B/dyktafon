package pl.jack4b.dyktafon.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.SettingsStore

data class RecorderState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val target: RecordTarget = RecordTarget(),
    val elapsedMs: Long = 0,
    val skippedMs: Long = 0,
    val bytes: Long = 0,
    val rmsDb: Float = -90f,
    val peakDb: Float = -90f,
    val silent: Boolean = false,
    val marks: List<Long> = emptyList(),
    val error: String? = null,
)

/** Nagrywa mikrofon prosto do Ogg Opus. Cykl życia pilnuje [RecorderService]. */
class Recorder(
    private val context: Context,
    private val library: Library,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val onSaved: suspend (Memo) -> Unit,
) {
    private val _state = MutableStateFlow(RecorderState())
    val state = _state.asStateFlow()

    @Volatile private var stopRequested = false
    private val createdHere = System.currentTimeMillis()

    fun start(target: RecordTarget) {
        if (_state.value.active) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.value = RecorderState(error = "Brak zgody na mikrofon")
            return
        }
        stopRequested = false
        _state.value = RecorderState(active = true, target = target)
        scope.launch {
            val s = settings.get()
            val ready = runCatching { library.materialize(target) }.getOrElse {
                _state.value = RecorderState(error = "Nie da się zapisać nagrania")
                return@launch
            }
            _state.update { it.copy(target = ready) }
            val createdAt = System.currentTimeMillis()
            val part = File(library.audioDir, partName(createdAt, ready.cassetteId))
            thread(name = "recorder") {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                runCatching { capture(part, s.quality.bitrate, s.skipSilence) }
                    .onSuccess { peaks -> finish(part, createdAt, ready.cassetteId, peaks, null) }
                    .onFailure { e -> finish(part, createdAt, ready.cassetteId, ByteArray(0), e.message ?: "Błąd nagrywania") }
            }
        }
    }

    fun stop() {
        stopRequested = true
    }

    fun togglePause() = _state.update { if (it.active) it.copy(paused = !it.paused, rmsDb = -90f, peakDb = -90f) else it }

    fun mark() = _state.update { if (it.active) it.copy(marks = it.marks + it.elapsedMs) else it }

    fun clearError() = _state.update { it.copy(error = null) }

    @Suppress("MissingPermission") // sprawdzone w start()
    private fun capture(part: File, bitrate: Int, skipSilence: Boolean): ByteArray {
        val rate = OpusFileEncoder.SAMPLE_RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val mic = AudioRecord(
            MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(min, rate), // pół sekundy zapasu na zapis i kodowanie
        )
        val peaks = PeakCollector()
        try {
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon jest zajęty" }
            OpusFileEncoder(part, bitrate).use { encoder ->
                val gate = if (skipSilence) VoiceGate(OpusFileEncoder.FRAME_MS) else null
                var tick = 0
                mic.startRecording()
                while (!stopRequested) {
                    val frame = ShortArray(OpusFileEncoder.FRAME)
                    var n = 0
                    while (n < frame.size) {
                        val r = mic.read(frame, n, frame.size - n)
                        check(r >= 0) { "Utracono mikrofon ($r)" }
                        n += r
                    }
                    if (_state.value.paused) continue // mikrofon czytamy dalej, żeby wznowienie było natychmiastowe
                    val kept = gate?.push(frame) ?: listOf(frame)
                    kept.forEach {
                        encoder.encode(it)
                        peaks.add(it)
                    }
                    if (tick++ % 2 == 0) {
                        val peak = frame.maxOf { abs(it.toInt()) }
                        _state.update {
                            it.copy(
                                elapsedMs = encoder.durationMs,
                                bytes = encoder.bytesWritten,
                                skippedMs = gate?.skippedMs ?: 0,
                                silent = gate?.open == false,
                                rmsDb = frame.rmsDb(),
                                peakDb = if (peak == 0) -90f else 20 * log10(peak / 32768f),
                            )
                        }
                    }
                    if (tick % 500 == 0) check(part.usableSpace > 50L * 1024 * 1024) { "Kończy się miejsce w pamięci" }
                }
            }
        } finally {
            runCatching { mic.stop() }
            mic.release()
        }
        return peaks.result()
    }

    /** Także po błędzie zapisujemy to, co zdążyło się nagrać. */
    private fun finish(part: File, createdAt: Long, cassetteId: Long?, peaks: ByteArray, error: String?) {
        val marks = _state.value.marks
        scope.launch {
            val memo = runCatching { adopt(part, createdAt, cassetteId, peaks, marks) }.getOrNull()
            _state.value = RecorderState(error = error, target = _state.value.target)
            memo?.let { onSaved(it) }
        }
    }

    private suspend fun adopt(
        part: File, createdAt: Long, cassetteId: Long?, peaks: ByteArray, marks: List<Long>,
    ): Memo? {
        val duration = OggOpusWriter.durationMs(part)
        if (duration < 500) {
            part.delete()
            return null
        }
        val id = UUID.randomUUID().toString()
        val file = File(library.audioDir, "$id.ogg")
        check(part.renameTo(file))
        return Memo(
            id = id, cassetteId = cassetteId, title = library.autoTitle(cassetteId, createdAt),
            createdAt = createdAt, durationMs = duration, fileName = file.name, sizeBytes = file.length(),
            peaks = peaks, marksMs = marks.joinToString(","),
        ).also { library.addMemo(it) }
    }

    /** Po ubiciu aplikacji w trakcie nagrywania zostaje plik .part: przy starcie wraca do biblioteki. */
    fun recover() {
        scope.launch(Dispatchers.IO) {
            library.audioDir.listFiles { f -> f.name.endsWith(PART) }.orEmpty().forEach { part ->
                val (createdAt, cassette) = part.name.removeSuffix(PART).split('_')
                    .mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return@forEach
                if (createdAt >= createdHere) return@forEach // trwające nagranie, nie pozostałość
                val cassetteId = cassette.takeIf { it > 0 && library.targetFor(it) != null }
                runCatching { adopt(part, createdAt, cassetteId, ByteArray(0), emptyList()) }
            }
        }
    }

    private fun partName(createdAt: Long, cassetteId: Long?) = "${createdAt}_${cassetteId ?: 0}$PART"

    private companion object {
        const val PART = ".part"
    }
}
