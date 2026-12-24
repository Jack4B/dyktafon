package pl.jack4b.dyktafon

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.data.SettingsStore
import pl.jack4b.dyktafon.data.TapeDatabase
import pl.jack4b.dyktafon.work.FolderImport
import pl.jack4b.dyktafon.work.isAudio
import pl.jack4b.dyktafon.work.recordedAt

/** Udaje systemowego dostawcę plików: identyfikator dokumentu to jego ścieżka. */
class FakeDocuments : ContentProvider() {
    data class Doc(val id: String, val mime: String, val size: Long = 0, val modified: Long = 0)

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): MatrixCursor {
        if (broken) throw SecurityException("cofnięte")
        val id = DocumentsContract.getDocumentId(uri)
        val rows = if (uri.lastPathSegment == "children") docs.filter { it.id.substringBeforeLast('/', "") == id } else listOf(Doc(id, Document.MIME_TYPE_DIR))
        return MatrixCursor(projection!!).apply {
            rows.forEach { d ->
                addRow(
                    projection.map {
                        when (it) {
                            Document.COLUMN_DOCUMENT_ID -> d.id
                            Document.COLUMN_DISPLAY_NAME -> d.id.substringAfterLast('/')
                            Document.COLUMN_MIME_TYPE -> d.mime
                            Document.COLUMN_SIZE -> d.size
                            else -> d.modified
                        }
                    },
                )
            }
        }
    }

    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        const val AUTHORITY = "test.documents"
        var docs = emptyList<Doc>()
        var broken = false

        fun install(files: List<Doc>) {
            docs = files
            broken = false
            Robolectric.buildContentProvider(FakeDocuments::class.java).create(AUTHORITY)
        }

        fun tree(id: String): Uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, id)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FolderImportTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val dir = Document.MIME_TYPE_DIR
    private val old = 1_700_000_000_000

    @Test fun `folder wczytuje sie raz i nie rusza reszty`() = runBlocking {
        FakeDocuments.install(
            listOf(
                FakeDocuments.Doc("Zegarek/a.m4a", "audio/mp4", 10, old),
                FakeDocuments.Doc("Zegarek/2024", dir),
                FakeDocuments.Doc("Zegarek/2024/b.3gp", "video/3gpp", 20, old + 1),
                FakeDocuments.Doc("Zegarek/2024/a.m4a", "audio/mp4", 10, old),
                FakeDocuments.Doc("Zegarek/zepsuty.amr", "audio/amr", 5, old + 2),
                FakeDocuments.Doc("Zegarek/notatka.txt", "text/plain", 5, old),
                FakeDocuments.Doc("Zegarek/.trashed-1-c.m4a", "audio/mp4", 5, old),
                FakeDocuments.Doc("Zegarek/pusty.wav", "audio/wav", 0, old),
            ),
        )
        val db = Room.inMemoryDatabaseBuilder(context, TapeDatabase::class.java).build()
        val settings = store ?: SettingsStore(context).also { store = it }
        val lib = Library(db, settings, File(context.filesDir, "folder").apply { mkdirs() })
        val dao = lib.dao
        settings.update { it.copy(lastCassetteId = 77) }
        var broken = setOf("zepsuty")
        val folders = FolderImport(context, lib, CoroutineScope(Dispatchers.Unconfined), { false }) { a, cassette ->
            if (a.title in broken) throw IOException("uszkodzony")
            lib.addMemo(Memo(a.memoId, cassette, a.title, a.modified, 1000, "${a.memoId}.ogg", 4), follow = false)
        }
        val id = folders.add(FakeDocuments.tree("Zegarek"))
        assertEquals("ten sam folder nie dubluje się na liście", id, folders.add(FakeDocuments.tree("Zegarek")))
        assertEquals("Zegarek", dao.sourceFolder(id)!!.name)
        assertEquals(listOf("a.m4a", "b.3gp", "zepsuty.amr"), folders.state.value.folders[id]!!.fresh.map { it.name }.sorted())
        assertTrue("samo dodanie niczego nie wczytuje", dao.allMemos().isEmpty())
        assertTrue(dao.cassettes().first().isEmpty())

        val progress = ArrayList<Int>()
        folders.run(id) { done, _ -> progress += done }
        assertEquals(listOf(0, 1, 2), progress)
        val tape = dao.cassettes().first().single()
        assertEquals("Zegarek" to 2, tape.cassette.title to tape.memoCount)
        assertTrue("nic nie wchodzi do kolejki", dao.queue().first().isEmpty())
        assertEquals("następne nagranie idzie tam, gdzie szło", 77L, settings.get().lastCassetteId)
        folders.state.value.folders[id]!!.let { assertEquals(0 to 1, it.fresh.size to it.failed.size) }
        assertNull(folders.state.value.running)

        // Skasowane na dobre nie wraca, a naprawiony plik można spróbować jeszcze raz.
        lib.eraseMemos(dao.allMemos().filter { it.title == "a" })
        broken = emptySet()
        folders.run(id) { _, _ -> }
        assertEquals(listOf("b", "zepsuty"), dao.allMemos().map { it.title }.sorted())

        // Samodzielnie tylko za zgodą i bez pliku, który może się jeszcze nagrywać.
        FakeDocuments.docs += FakeDocuments.Doc("Zegarek/nowy.m4a", "audio/mp4", 30, old + 9)
        FakeDocuments.docs += FakeDocuments.Doc("Zegarek/trwa.m4a", "audio/mp4", 30, System.currentTimeMillis())
        folders.run(null) { _, _ -> }
        assertEquals(2, dao.allMemos().size)
        dao.setSourceAuto(id, true)
        folders.run(null) { _, _ -> }
        assertEquals(listOf("b", "nowy", "zepsuty"), dao.allMemos().map { it.title }.sorted())

        // Wyrzuconą kasetę zastępuje nowa, a jej nagrania się nie powtarzają.
        lib.deleteCassette(tape.cassette.id)
        folders.run(id) { _, _ -> }
        dao.cassettes().first().single().let {
            assertNotEquals(tape.cassette.id, it.cassette.id)
            assertEquals(listOf("trwa"), dao.memosIn(it.cassette.id).first().map { m -> m.title })
        }

        FakeDocuments.broken = true
        assertTrue(folders.refresh(id).lost)
        FakeDocuments.broken = false
        folders.remove(dao.sourceFolder(id)!!)
        assertTrue(dao.sourceFolders().first().isEmpty() && dao.sourceFiles().isEmpty())
        assertEquals("odłączenie zostawia nagrania", listOf("trwa"), dao.allMemos().map { it.title })
        db.close()
    }

    @Test fun `wczytane pliki zmniejszaja sie w tle i nic nie ginie`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TapeDatabase::class.java).build()
        val settings = store ?: SettingsStore(context).also { store = it }
        val lib = Library(db, settings, File(context.filesDir, "zmniejszanie").apply { deleteRecursively(); mkdirs() })
        val dao = lib.dao
        for (i in 1..9) {
            lib.addMemo(Memo("m$i", null, "$i", i.toLong(), 1000, "m$i.m4a", 100), follow = false)
            File(lib.audioDir, "m$i.m4a").writeText("duży")
        }
        lib.addMemo(Memo("stare", null, "stare", 99, 1000, "stare.ogg", 4, peaks = byteArrayOf(5)), follow = false)
        val left = ArrayList<Int>()
        val folders = FolderImport(context, lib, CoroutineScope(Dispatchers.Unconfined), { false }, compact = { id, _ ->
            val memo = dao.memo(id)!!
            when (id) {
                "m3" -> lib.compacted(memo, null, 1000, byteArrayOf(0)) // nie udało się: kopia zostaje
                "m4" -> { // skasowane w trakcie
                    lib.eraseMemos(listOf(memo))
                    assertNull(lib.compacted(memo, File(lib.audioDir, "x").apply { writeText("mały") }, 900, byteArrayOf(9)))
                }
                "m5" -> Unit // nie zrobione: nie kręcimy się w kółko
                else -> lib.compacted(memo, File(lib.audioDir, "$id.tmp").apply { writeText("mały") }, 900, byteArrayOf(9))
            }
        }) { _, _ -> }
        folders.compactAll { synchronized(left) { left += it } }
        assertEquals(9, left.max())
        assertEquals(0, left.min())
        assertEquals(0, folders.state.value.compacting)
        assertEquals("tylko niezrobione czeka na następny raz", listOf("m5"), dao.uncompacted())
        dao.memo("m1")!!.let { assertEquals(Triple("m1.ogg", 900L, "mały"), Triple(it.fileName, it.durationMs, lib.audioFile(it).readText())) }
        assertEquals("duży", lib.audioFile(dao.memo("m3")!!).readText())
        assertEquals(setOf("m3.m4a", "m5.m4a") + listOf(1, 2, 6, 7, 8, 9).map { "m$it.ogg" }, lib.audioDir.list()!!.toSet())
        db.close()
    }

    @Test fun `biblioteka z poprzedniej wersji otwiera sie bez strat`() = (1..2).forEach { version -> runBlocking {
        val schema = JSONObject(File("schemas/pl.jack4b.dyktafon.data.TapeDatabase/$version.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("old.db").apply { parentFile!!.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) entities.getJSONObject(i).let { e ->
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                e.optJSONArray("indices")?.let { ix -> for (k in 0 until ix.length()) db.execSQL(ix.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", table)) }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO memo (id, cassetteId, title, createdAt, durationMs, fileName, sizeBytes, peaks, marksMs, searchText) VALUES ('m1', NULL, 'Stare', 1, 2, 'm1.ogg', 3, x'', '', 'tekst')")
            db.version = version
        }
        val db = Room.databaseBuilder(context, TapeDatabase::class.java, "old.db").build()
        assertEquals("Stare", db.dao().allMemos().single().title)
        assertNull(db.dao().allMemos().single().sound)
        assertTrue(db.dao().sourceFolders().first().isEmpty())
        db.close()
    } }

    @Test fun `data nagrania i rodzaj pliku`() {
        val zone = ZoneId.of("Europe/Warsaw")
        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val now = at("2026-12-24T12:00")
        val copied = at("2026-12-20T18:00")
        fun check(name: String, expected: String, modified: Long = copied) = assertEquals(name, at(expected), recordedAt(name, modified, 60_000, now, zone))
        check("Recording_20240512_101530.m4a", "2024-05-12T10:15:30")
        check("2024-05-12 10.15.30.mp3", "2024-05-12T10:15:30")
        check("20240512101530.amr", "2024-05-12T10:15:30")
        check("PTT-20240512-WA0003.opus", "2024-05-12T12:00")
        check("AUD-20261220-WA0003.opus", "2026-12-20T17:59")
        check("Wykład 3.m4a", "2026-12-20T17:59")
        check("20991301_999999.m4a", "2026-12-20T17:59")
        check("Nagranie 20270101.m4a", "2026-12-20T17:59")
        check("+48202012345.m4a", "2026-12-20T17:59")
        check("bez daty.m4a", "2026-12-24T11:59", modified = 0)

        assertTrue(isAudio("x.3gp", "video/3gpp") && isAudio("x.OGG", "application/ogg") && isAudio("dziwny", "audio/x-coś"))
        assertFalse(isAudio("film.mp4", "video/mp4") || isAudio("lista.m3u", "audio/x-mpegurl") || isAudio("x.txt", "text/plain"))
    }

    private companion object {
        // DataStore pozwala na jeden egzemplarz na plik.
        var store: SettingsStore? = null
    }
}
