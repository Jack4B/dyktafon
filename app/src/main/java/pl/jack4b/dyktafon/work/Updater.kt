package pl.jack4b.dyktafon.work

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import pl.jack4b.dyktafon.BuildConfig
import pl.jack4b.dyktafon.ai.downloadTo

data class Release(val version: String, val notes: String, val url: String, val bytes: Long, val sha256: String)

/**
 * @param release nowsza wersja, jeśli jest
 * @param progress ułamek pobranego pliku albo null, gdy nic się nie pobiera
 * @param ready plik jest pobrany i sprawdzony, wystarczy go zainstalować
 */
data class UpdateState(
    val release: Release? = null,
    val checking: Boolean = false,
    val progress: Float? = null,
    val ready: Boolean = false,
    val message: String? = null,
)

/** Aktualizacje z wydań na GitHubie. Sama tylko sprawdza; pobranie i instalacja wymagają dotknięcia. */
class Updater(
    private val context: Context,
    private val scope: CoroutineScope,
    private val isRecording: () -> Boolean,
    private val latestUrl: String = "https://api.github.com/repos/Jack4B/dyktafon/releases/latest",
    private val current: String = BuildConfig.VERSION_NAME,
    private val problemWith: (File) -> String? = { apkProblem(context, it) },
) {
    private val dir = File(context.cacheDir, "update")
    private val _state = MutableStateFlow(UpdateState())
    val state = _state.asStateFlow()
    private var checkedAt = 0L
    private var download: Job? = null

    /** Ciche sprawdzenie po otwarciu biblioteki, najwyżej raz na 12 godzin. */
    fun checkQuietly() {
        if (checkedAt == 0L || SystemClock.elapsedRealtime() - checkedAt > 12 * 3_600_000L) check(quiet = true)
    }

    fun check(quiet: Boolean = false): Job? {
        val now = _state.value
        if (now.checking || now.progress != null) return null
        checkedAt = SystemClock.elapsedRealtime()
        _state.value = now.copy(checking = true, message = null)
        return scope.launch {
            _state.value = try {
                val found = withContext(Dispatchers.IO) {
                    val latest = parseRelease(fetchText(latestUrl))?.takeIf { isNewer(it.version, current) }
                    // Pobrana paczka jest potrzebna tylko do czasu instalacji.
                    dir.listFiles()?.filter { !it.name.startsWith("${latest?.version}.apk") }?.forEach { it.delete() }
                    latest
                }
                UpdateState(found, ready = found != null && file(found).length() == found.bytes, message = if (found == null && !quiet) "Masz najnowszą wersję" else null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                now.copy(message = if (quiet) null else if (e is NoRelease || e is JSONException) "Nie ma jeszcze wydania do pobrania" else "Nie udało się sprawdzić. Potrzebny jest internet.")
            }
        }
    }

    fun start(): Job? {
        val release = _state.value.release ?: return null
        if (_state.value.progress != null) return null
        if (_state.value.ready) {
            install(release)
            return null
        }
        _state.update { it.copy(progress = 0f, message = null) }
        return scope.launch {
            try {
                val target = file(release)
                val problem = withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    if (dir.usableSpace < release.bytes * 3) throw IOException("Za mało miejsca w pamięci telefonu")
                    downloadTo(release.url, target, release.bytes, release.sha256) {
                        val done = File(target.path + ".part").length().toFloat() / release.bytes
                        _state.update { it.copy(progress = done) }
                    }
                    problemWith(target)?.also { target.delete() }
                }
                _state.value = UpdateState(release, ready = problem == null, message = problem)
                if (problem == null) install(release)
            } catch (e: CancellationException) {
                _state.value = UpdateState(release)
                throw e
            } catch (e: IOException) {
                _state.value = UpdateState(release, message = e.message ?: "Nie udało się pobrać")
            }
        }.also { download = it }
    }

    fun cancel() = download?.cancel()

    private fun file(release: Release) = File(dir, "${release.version}.apk")

    /** Instalator zamyka aplikację, więc nie może wystartować w trakcie nagrania. */
    private fun install(release: Release) {
        if (isRecording()) {
            _state.update { it.copy(message = "Trwa nagrywanie. Zainstaluj po jego zakończeniu.") }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file(release))
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(intent) }
            .onFailure { _state.update { it.copy(message = "Telefon nie otworzył instalatora") } }
    }
}

private class NoRelease : IOException()

private fun fetchText(url: String): String {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    connection.setRequestProperty("Accept", "application/vnd.github+json")
    // Bez tego Android wysłałby w nagłówku model telefonu.
    connection.setRequestProperty("User-Agent", "Dyktafon")
    try {
        if (connection.responseCode == 404) throw NoRelease()
        if (connection.responseCode != 200) throw IOException("Serwer odpowiedział błędem ${connection.responseCode}")
        return connection.inputStream.use { it.readBytes().decodeToString() }
    } finally {
        connection.disconnect()
    }
}

/** null, gdy wydanie nie ma paczki z sumą kontrolną, którą GitHub liczy sam. */
internal fun parseRelease(json: String): Release? {
    val o = JSONObject(json)
    val version = o.getString("tag_name").removePrefix("v")
    // Trafia do nazwy pliku.
    if (!version.matches(Regex("""\d+(\.\d+)*"""))) return null
    val assets = o.getJSONArray("assets")
    val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
    val sha = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:") ?: return null
    val notes = o.optString("body").replace("**", "").lines().filter { !it.startsWith("#") }.joinToString("\n").trim()
    return Release(version, notes, apk.getString("browser_download_url"), apk.getLong("size"), sha)
}

internal fun isNewer(version: String, than: String): Boolean {
    fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(version)
    val b = parts(than)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
        if (d != 0) return d > 0
    }
    return false
}

/** System i tak odrzuci obcy podpis, ale komunikatem, z którego nic nie wynika. */
private fun apkProblem(context: Context, file: File): String? {
    val pm = context.packageManager
    val flags = PackageManager.GET_SIGNING_CERTIFICATES
    val new = pm.getPackageArchiveInfo(file.path, flags) ?: return "Pobrana paczka jest uszkodzona"
    val own = pm.getPackageInfo(context.packageName, flags)
    return when {
        new.packageName != own.packageName -> "To paczka innej aplikacji"
        new.signingInfo?.apkContentsSigners?.toSet() != own.signingInfo?.apkContentsSigners?.toSet() ->
            "Ta wersja ma inny podpis niż zainstalowana, więc telefon by jej nie przyjął"
        else -> null
    }
}
