package pl.jack4b.dyktafon.ai

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class ModelFile(val name: String, val bytes: Long, val sha256: String)

enum class ModelSpec(val title: String, val about: String, val baseUrl: String, val files: List<ModelFile>) {
    /** Parakeet v3 dostrojony do polskiego przez shefowl. Przepis na te pliki jest w katalogu model. */
    POLISH(
        "Transkrypcja po polsku",
        "Parakeet dostrojony do polskiego, najmniej błędów",
        "https://github.com/Jack4B/dyktafon/releases/download/model-pl-1/",
        listOf(
            ModelFile("tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
            ModelFile("joiner.int8.onnx", 6_355_277, "fc772b18678bb6ab2b6998bee466c186b4354b2449b5d4ac2fd1c192440c6020"),
            ModelFile("decoder.int8.onnx", 11_845_274, "dd4f5fc6f6988356e9820578b9aefa6db828bedfd67dcd8acf991d2c07d2bd60"),
            ModelFile("encoder.int8.onnx", 653_297_128, "3338ff226a9a8c4010ec805cb11ad4a20355f3f42a9ce281814731a6fb6b33a6"),
        ),
    ),
    SPEECH(
        "Transkrypcja wielojęzyczna",
        "Parakeet v3, 25 języków. Działa, gdy nie ma polskiego",
        "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/47ae16ffe8296c615b38407145d645adf5f9e8c0/",
        listOf(
            ModelFile("tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
            ModelFile("joiner.int8.onnx", 6_355_277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
            ModelFile("decoder.int8.onnx", 11_845_274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
            ModelFile("encoder.int8.onnx", 653_312_901, "269c3819b33395c9a85b68afa6378d76cb52ccb2f38cb9e657285c23e0a1ebe8"),
        ),
    ),
    SUMMARY(
        "Streszczenia",
        "Gemma 4 E2B, streszcza i wyłapuje zadania",
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/",
        listOf(
            ModelFile("gemma-4-E2B-it.litertlm", 2_481_831_936, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"),
        ),
    ),
    ;

    val totalBytes get() = files.sumOf { it.bytes }
}

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val fraction: Float) : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

/** Modele leżą w pamięci aplikacji. Pobieranie rusza tylko na wyraźne życzenie i umie się wznowić. */
class ModelStore(private val root: File) {
    private val _states = MutableStateFlow(ModelSpec.entries.associateWith { if (isReady(it)) ModelState.Ready else ModelState.Missing })
    val states = _states.asStateFlow()

    fun file(spec: ModelSpec, name: String) = File(File(root, spec.name.lowercase()), name)

    fun isReady(spec: ModelSpec) = spec.files.all { file(spec, it.name).length() == it.bytes }

    /** Model mowy do użycia: polski, a bez niego wielojęzyczny pobrany wcześniej. */
    val speech: ModelSpec? get() = listOf(ModelSpec.POLISH, ModelSpec.SPEECH).firstOrNull(::isReady)

    private fun set(spec: ModelSpec, state: ModelState) = _states.update { it + (spec to state) }

    fun markWaiting(spec: ModelSpec) = set(spec, ModelState.Downloading(fraction(spec)))

    fun markStopped(spec: ModelSpec) = set(spec, if (isReady(spec)) ModelState.Ready else ModelState.Missing)

    fun fail(spec: ModelSpec, message: String) = set(spec, ModelState.Failed(message))

    fun delete(spec: ModelSpec) {
        file(spec, "").deleteRecursively()
        set(spec, ModelState.Missing)
    }

    private fun fraction(spec: ModelSpec): Float =
        spec.files.sumOf { maxOf(file(spec, it.name).length(), file(spec, it.name + PART).length()) }.toFloat() / spec.totalBytes

    suspend fun download(spec: ModelSpec, onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        file(spec, "").mkdirs()
        val missing = spec.totalBytes - (fraction(spec) * spec.totalBytes).toLong()
        if (root.usableSpace < missing + 200_000_000) error("Za mało miejsca w pamięci telefonu")
        for (f in spec.files) {
            val target = file(spec, f.name)
            if (target.length() == f.bytes) continue
            downloadTo(spec.baseUrl + f.name, target, f.bytes, f.sha256) {
                val done = fraction(spec)
                set(spec, ModelState.Downloading(done))
                onProgress(done)
            }
        }
        set(spec, ModelState.Ready)
    }
}

private const val PART = ".part"

/** Pobiera do pliku obok, wznawia przerwane i podmienia cel dopiero po zgodnej sumie SHA-256. */
internal suspend fun downloadTo(url: String, target: File, size: Long, sha256: String, onProgress: suspend () -> Unit) {
    val part = File(target.path + PART)
    fetch(url, part, size, onProgress)
    if (sha256(part) != sha256) {
        part.delete()
        throw IOException("Pobrany plik jest uszkodzony, spróbuj ponownie")
    }
    if (!part.renameTo(target)) throw IOException("Nie da się zapisać modelu")
}

private suspend fun fetch(url: String, part: File, size: Long, onProgress: suspend () -> Unit) {
    if (part.length() > size) part.delete()
    if (part.length() == size) return
    val have = part.length()
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 20_000
    connection.readTimeout = 30_000
    if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
    try {
        val code = connection.responseCode
        if (code != 200 && code != 206) throw IOException("Serwer odpowiedział błędem $code")
        RandomAccessFile(part, "rw").use { out ->
            if (code == 206) out.seek(have) else out.setLength(0)
            val buffer = ByteArray(1 shl 18)
            var last = 0L
            connection.inputStream.use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    val now = System.nanoTime()
                    if (now - last > 400_000_000) {
                        last = now
                        onProgress()
                    }
                }
            }
        }
        if (part.length() != size) throw IOException("Pobieranie przerwane")
    } finally {
        connection.disconnect()
    }
}

private suspend fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
