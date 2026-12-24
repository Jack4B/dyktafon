package pl.jack4b.dyktafon

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.jack4b.dyktafon.ai.downloadTo
import pl.jack4b.dyktafon.audio.TonePreset
import pl.jack4b.dyktafon.data.Backup
import pl.jack4b.dyktafon.data.Job
import pl.jack4b.dyktafon.data.JobMode
import pl.jack4b.dyktafon.data.JobState
import pl.jack4b.dyktafon.data.JobType
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.RecordTarget
import pl.jack4b.dyktafon.data.Segment
import pl.jack4b.dyktafon.data.SettingsStore
import pl.jack4b.dyktafon.data.Slot
import pl.jack4b.dyktafon.data.TapeDatabase
import pl.jack4b.dyktafon.work.Updater
import pl.jack4b.dyktafon.data.Transcript
import pl.jack4b.dyktafon.data.Word

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LibraryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val settings = store ?: SettingsStore(context).also { store = it }
    private val open = ArrayList<TapeDatabase>()
    private var now = 1_000_000L

    private fun library(name: String): Library {
        val db = Room.inMemoryDatabaseBuilder(context, TapeDatabase::class.java).build().also { open += it }
        return Library(db, settings, File(context.filesDir, name).apply { deleteRecursively(); mkdirs() }) { now }
    }

    private val lib = library("audio")
    private val dao = lib.dao

    @Before fun reset(): Unit = runBlocking { settings.update { pl.jack4b.dyktafon.data.Settings() } }

    @After fun close() = open.forEach { it.close() }

    private suspend fun memo(id: String, cassette: Long?, text: String? = null): Memo {
        val t = text?.let { Transcript(segments = listOf(Segment(0, 900, listOf(Word(it, 0, 900))))) }
        val m = Memo(id, cassette, "Nagranie $id", 1_700_000_000_000 + id.hashCode(), 900, "$id.ogg", 4, transcript = t?.encode(), searchText = text.orEmpty(), marksMs = "100,200")
        lib.audioFile(m).writeText("dane")
        lib.addMemo(m)
        return m
    }

    @Test fun `przenoszenie, usuwanie i cofanie`() = runBlocking {
        val box = lib.createBox("Projekt", 1, "Spotkanie")
        val a = lib.createCassette("A", 0, box)
        val b = lib.createCassette("B", 0, null)
        memo("m1", a); memo("m2", a); memo("m3", null)
        lib.moveMemos(listOf("m1", "m3"), b)
        assertEquals(listOf(1, 2), dao.cassettes().first().sortedBy { it.cassette.title }.map { it.memoCount })

        lib.trashMemos(listOf("m1"))
        now += 5
        val at = lib.deleteCassette(b)
        assertNull(dao.cassettes().first().firstOrNull { it.cassette.id == b })
        lib.restoreCassette(b, at)
        assertEquals("wcześniej wyrzucone zostaje w koszu", listOf("m3"), dao.memosIn(b).first().map { it.id })

        lib.deleteCassette(b)
        dao.restoreMemos(listOf("m1"))
        assertEquals("kasety już nie ma, więc wraca do nieposegregowanych", listOf("m1"), dao.memosIn(null).first().map { it.id })

        lib.deleteBox(box)
        assertNull(dao.cassette(a)!!.boxId)
        assertEquals(1, dao.memosIn(a).first().size)
    }

    @Test fun `kosz czysci sie po 30 dniach razem z plikiem`() = runBlocking {
        val m = memo("m1", null)
        lib.trashMemos(listOf("m1"))
        now += 29L * 24 * 3600 * 1000
        lib.purgeTrash()
        assertNotNull(dao.memo("m1"))
        now += 2L * 24 * 3600 * 1000
        lib.purgeTrash()
        assertNull(dao.memo("m1"))
        assertFalse(lib.audioFile(m).exists())
    }

    @Test fun `poprawiony dzwiek to kopia obok oryginalu`() = runBlocking {
        val m = memo("m1", null)
        assertFalse(m.improved)
        File(lib.audioDir, "m1-clean.ogg").writeText("czyste")
        dao.setClean("m1", "m1-clean.ogg")
        dao.setTone("m1", TonePreset.WATCH.tone.encode())
        val improved = dao.memo("m1")!!
        assertTrue(improved.improved)
        assertEquals("słychać poprawiony", "czyste", lib.playedFile(improved).readText())
        assertEquals("transkrypcja czyta oryginał", "dane", lib.audioFile(improved).readText())

        val zip = ByteArrayOutputStream().also { Backup(lib).export(it) }.toByteArray()
        val other = library("inne")
        Backup(other).import(ByteArrayInputStream(zip))
        val restored = other.dao.allMemos().single()
        assertEquals("korektor wraca z kopii", TonePreset.WATCH.tone, restored.sound)
        assertEquals("dane", other.playedFile(restored).readText())

        lib.dropClean(improved)
        assertEquals("dane", lib.playedFile(dao.memo("m1")!!).readText())
        File(lib.audioDir, "m1-clean.ogg").writeText("czyste")
        dao.setClean("m1", "m1-clean.ogg")
        lib.eraseMemos(listOf(dao.memo("m1")!!))
        assertTrue("kasowanie zabiera obie wersje", lib.audioDir.list()!!.isEmpty())
    }

    @Test fun `staly termin wskazuje pudelko i nazywa nagrania`() = runBlocking {
        val loose = lib.createCassette("Pomysły", 0, null)
        memo("m0", loose)
        val box = lib.createBox("Biologia", 3, "Wykład")
        dao.insert(Slot(boxId = box, day = 3, startMin = 600, endMin = 690, place = "306"))
        assertEquals("Pomysły", lib.suggestTarget(LocalDateTime.parse("2026-12-23T08:00")).label)
        val target = lib.suggestTarget(LocalDateTime.parse("2026-12-23T10:30"))
        assertEquals("Biologia, nowa kaseta", target.label)
        val ready = lib.materialize(target)
        assertEquals("Biologia, Kaseta 1", ready.label)
        assertTrue(lib.autoTitle(ready.cassetteId, 1_700_000_000_000).startsWith("Wykład 1, "))
        memo("m1", ready.cassetteId)
        assertTrue(lib.autoTitle(ready.cassetteId, 1_700_000_000_000).startsWith("Wykład 2, "))
        assertEquals(RecordTarget(), lib.materialize(RecordTarget()))
    }

    @Test fun `nic nie wchodzi do kolejki bez zgody`() = runBlocking {
        val box = lib.createBox("X", 0, "")
        val c = lib.createCassette("Y", 0, box)
        assertFalse(lib.wantsAutoQueue(c))
        dao.update(dao.box(box)!!.copy(autoQueue = true))
        assertFalse("plan wyłączony", lib.wantsAutoQueue(c))
        settings.update { it.copy(planEnabled = true) }
        assertTrue(lib.wantsAutoQueue(c))
        assertFalse("inne pudełko", lib.wantsAutoQueue(null))
    }

    @Test fun `przerwana transkrypcja wraca z zapisanymi porcjami`() = runBlocking {
        memo("m1", null)
        val id = dao.insert(Job(memoId = "m1", type = JobType.TRANSCRIBE, mode = JobMode.WINDOW, createdAt = 1))
        dao.setJobState(id, JobState.RUNNING)
        assertNotNull(dao.saveProgress(id, 500, byteArrayOf(1)))
        assertNotNull(dao.saveProgress(id, 900, byteArrayOf(2)))
        assertNull(dao.nextJob(JobMode.WINDOW))
        dao.releaseRunning()
        assertEquals(900L, dao.nextJob(JobMode.WINDOW)!!.progressMs)
        assertEquals(listOf(1, 2), dao.jobParts(id).map { it[0].toInt() })
        dao.runAllNow()
        assertEquals(id, dao.nextJob(JobMode.NOW)!!.id)
        dao.deleteJob(id)
        assertTrue(dao.jobParts(id).isEmpty())
        assertNull("anulowane zlecenie przerywa pracę", dao.saveProgress(id, 1, byteArrayOf()))
    }

    @Test fun `szukanie takze w pudelku i ze znakami specjalnymi`() = runBlocking {
        val box = lib.createBox("X", 0, "")
        val c = lib.createCassette("Y", 0, box)
        memo("m1", c, "Rabat 50% dla firmy"); memo("m2", null, "Rabat 500 zł")
        assertEquals(2, lib.search("rabat").size)
        assertEquals(listOf("m1"), lib.search("50%").map { it.id })
        assertEquals(listOf("m1"), lib.search("rabat", box).map { it.id })
        lib.trashMemos(listOf("m1"))
        assertTrue(lib.search("50%").isEmpty())
    }

    @Test fun `kopia odtwarza cala biblioteke i nie dubluje`() = runBlocking {
        val box = lib.createBox("Studia", 4, "Wykład")
        dao.insert(Slot(boxId = box, day = 1, startMin = 480, endMin = 570, place = "Aula", everyWeeks = 2, weekParity = 1))
        memo("m1", lib.createCassette("Prawo/rzymskie: \"1\"", 2, box), "tekst")
        memo("m2", null)
        val zip = ByteArrayOutputStream().also { Backup(lib).export(it) }.toByteArray()

        val other = library("inne")
        assertEquals(2, Backup(other).import(ByteArrayInputStream(zip)))
        val c = other.dao.cassettes().first().single()
        assertEquals("Prawo/rzymskie: \"1\"", c.cassette.title)
        assertEquals(2, c.cassette.color)
        assertEquals("Studia", other.dao.box(c.cassette.boxId!!)!!.title)
        assertEquals("Aula", other.dao.slots().first().single().place)
        val m = other.dao.memosIn(c.cassette.id).first().single()
        assertEquals("tekst", Transcript.decode(m.transcript)!!.plainText)
        assertEquals("100,200", m.marksMs)
        assertEquals("dane", other.audioFile(m).readText())
        assertEquals(1, other.dao.looseCount().first())
        assertEquals("drugi raz nic nie dodaje", 0, Backup(other).import(ByteArrayInputStream(zip)))
    }

    @Test fun `wczytuje eksport oryginalnego Diktafonu`() = runBlocking {
        val json = """{"formatVersion":1,"label":"Schůzka","colorSeed":7,"summary":null,"createdAt":"2025-05-04T10:00:00.000","memos":[
            {"id":"aa-1","createdAt":"2025-05-04T10:00:00.000","durationMs":1500,"language":"cs","summary":null,"audio":"audio/aa-1.m4a",
             "transcript":{"lang":"cs","segments":[{"s":0,"e":1500,"w":[{"t":"Dobrý","s":0,"e":700},{"t":"den","s":700,"e":1500}]}]}}]}"""
        assertEquals(1, Backup(lib).import(zip("Schůzka/cassette.json" to json, "Schůzka/audio/aa-1.m4a" to "x")))
        val c = dao.cassettes().first().single()
        assertEquals("Schůzka", c.cassette.title)
        val m = dao.memosIn(c.cassette.id).first().single()
        assertEquals("Dobrý den", m.searchText)
        assertTrue(m.fileName.endsWith(".m4a") && lib.audioFile(m).exists())
    }

    @Test fun `zlosliwa kopia nie wychodzi poza katalog`() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { Backup(lib).import(zip("../../zle.txt" to "x")) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { Backup(lib).import(zip("a.txt" to "x")) } }
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayInputStream(
        ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z -> files.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        }.toByteArray(),
    )

    @Test fun `pobieranie wznawia sie i sprawdza sume`() = runBlocking {
        val data = ByteArray(300_000) { (it * 31).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val ranges = ArrayList<String?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/m") { x ->
            val range = x.requestHeaders.getFirst("Range").also { ranges += it }
            val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            x.sendResponseHeaders(if (range != null) 206 else 200, (data.size - from).toLong())
            x.responseBody.use { it.write(data, from, data.size - from) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/m"
            val target = File(context.filesDir, "model.bin")
            File(context.filesDir, "model.bin.part").writeBytes(data.copyOf(100_000))
            downloadTo(url, target, data.size.toLong(), sha) {}
            assertEquals(listOf<String?>("bytes=100000-"), ranges)
            assertTrue(target.readBytes().contentEquals(data))
            target.delete()
            assertThrows(IOException::class.java) { runBlocking { downloadTo(url, target, data.size.toLong(), "00") {} } }
            assertFalse(target.exists() || File(target.path + ".part").exists())
        } finally {
            server.stop(0)
        }
    }

    private companion object {
        var store: SettingsStore? = null
    }

    private fun releaseJson(version: String, url: String, data: ByteArray) = """{"tag_name":"v$version","body":"## Zmiany\n- **Nowe** gesty","assets":[
        {"name":"notes.txt","size":1,"browser_download_url":"x"},
        {"name":"dyktafon.apk","size":${data.size},"digest":"sha256:${MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }}","browser_download_url":"$url"}]}"""

    @Test fun `aktualizacja sprawdza pobiera i otwiera instalator`() = runBlocking {
        val data = ByteArray(300_000) { (it * 7).toByte() }
        var latest = "2.3.0"
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val base = "http://127.0.0.1:${server.address.port}"
        fun reply(path: String, body: () -> ByteArray?) = server.createContext(path) { x ->
            val b = body()
            x.sendResponseHeaders(if (b == null) 404 else 200, b?.size?.toLong() ?: -1)
            x.responseBody.use { if (b != null) it.write(b) }
        }
        reply("/latest") { releaseJson(latest, "$base/apk", data).toByteArray() }
        reply("/none") { null }
        reply("/apk") { data }
        server.start()
        var recording = true
        var problem: String? = null
        val shadow = org.robolectric.Shadows.shadowOf(context as android.app.Application)
        fun updater(path: String = "/latest") = Updater(context, this, { recording }, base + path, "2.2.0", { problem })
        try {
            val u = updater()
            u.check()!!.join()
            assertEquals("2.3.0", u.state.value.release!!.version)
            assertEquals("- Nowe gesty", u.state.value.release!!.notes)
            assertFalse(u.state.value.ready)
            assertNull("samo sprawdzenie niczego nie pobiera", File(context.cacheDir, "update").listFiles()?.firstOrNull())

            u.start()!!.join()
            assertTrue(File(context.cacheDir, "update/2.3.0.apk").readBytes().contentEquals(data))
            assertTrue(u.state.value.ready)
            assertNull("nie wolno przerwać nagrania", shadow.nextStartedActivity)
            recording = false
            u.start()
            val intent = shadow.nextStartedActivity
            assertEquals("application/vnd.android.package-archive", intent.type)
            assertTrue(context.contentResolver.openInputStream(intent.data!!)!!.use { it.readBytes() }.contentEquals(data))

            // Po ponownym uruchomieniu pobrana paczka czeka, a gdy wersja przestaje być nowsza, znika.
            updater().run { check()!!.join(); assertTrue(state.value.ready) }
            latest = "2.2.0"
            updater().run { check()!!.join(); assertNull(state.value.release); assertEquals("Masz najnowszą wersję", state.value.message) }
            assertEquals(0, File(context.cacheDir, "update").listFiles()!!.size)

            latest = "2.3.0"
            problem = "Zły podpis"
            updater().run {
                check()!!.join()
                start()!!.join()
                assertEquals("Zły podpis", state.value.message)
                assertFalse(state.value.ready)
            }
            assertNull(shadow.nextStartedActivity)
            updater("/none").run { check()!!.join(); assertTrue(state.value.message!!.startsWith("Nie ma jeszcze")) }
            updater("/none").run { check(quiet = true)!!.join(); assertNull(state.value.message) }
        } finally {
            server.stop(0)
        }
    }
}
