package pl.jack4b.dyktafon.data

import androidx.room.withTransaction
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.first

val PL: Locale = Locale.forLanguageTag("pl-PL")

/** Dokąd trafi następne nagranie. */
data class RecordTarget(
    val boxId: Long? = null,
    val boxTitle: String? = null,
    val cassetteId: Long? = null,
    val cassetteTitle: String? = null,
    val color: Int = 0,
    val slot: Slot? = null,
) {
    val label: String
        get() = when {
            cassetteTitle != null && boxTitle != null -> "$boxTitle, $cassetteTitle"
            cassetteTitle != null -> cassetteTitle
            boxTitle != null -> "$boxTitle, nowa kaseta"
            else -> "Nieposegregowane"
        }
}

/** Wszystkie operacje na bibliotece. Przenoszenie zmienia tylko przypisanie, pliki zostają na miejscu. */
class Library(
    private val db: TapeDatabase,
    private val settings: SettingsStore,
    val audioDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val dao = db.dao()

    fun audioFile(memo: Memo) = File(audioDir, memo.fileName)

    fun cleanFile(memo: Memo): File? = memo.cleanName?.let { File(audioDir, it) }?.takeIf { it.exists() }

    /** To, co słychać: odszumiona kopia, jeśli jest. */
    fun playedFile(memo: Memo): File = cleanFile(memo) ?: audioFile(memo)

    /** Koniec zmniejszania wczytanego pliku. [small] zastępuje kopię, null = zostaje, jaka jest. */
    suspend fun compacted(memo: Memo, small: File?, durationMs: Long, peaks: ByteArray): Memo? {
        val old = audioFile(memo)
        val target = small?.let { File(audioDir, "${memo.id}.ogg") } ?: old
        if (small != null && !small.renameTo(target)) return null
        // Nagranie mogło tymczasem zniknąć z kosza.
        if (dao.setAudio(memo.id, memo.fileName, target.name, target.length(), durationMs, peaks) == 0) {
            if (small != null) target.delete()
            return null
        }
        if (target != old) old.delete()
        return dao.memo(memo.id)
    }

    suspend fun dropClean(memo: Memo) {
        dao.setClean(memo.id, null)
        cleanFile(memo)?.delete()
    }

    // --- pudełka

    suspend fun createBox(title: String, color: Int, itemName: String): Long =
        dao.insert(Box(title = title.trim(), color = color, itemName = itemName.trim().ifEmpty { "Nagranie" }, createdAt = clock()))

    /** Usuwa samo pudełko: kasety zostają luzem, żadne nagranie nie ginie. */
    suspend fun deleteBox(id: Long) = db.withTransaction {
        dao.unboxCassettes(id)
        dao.deleteSlotsOf(id)
        dao.deleteBoxRow(id)
    }

    // --- kasety

    suspend fun createCassette(title: String, color: Int, boxId: Long?): Long {
        val now = clock()
        return dao.insert(Cassette(boxId = boxId, title = title.trim(), color = color, createdAt = now, updatedAt = now))
    }

    suspend fun moveCassette(id: Long, boxId: Long?) {
        dao.cassette(id)?.let { dao.update(it.copy(boxId = boxId)) }
    }

    /** Zwraca znacznik czasu, którym [restoreCassette] cofnie dokładnie to usunięcie. */
    suspend fun deleteCassette(id: Long): Long {
        val at = clock()
        db.withTransaction {
            dao.deleteMemosOf(id, at)
            dao.setCassetteDeleted(id, at)
        }
        return at
    }

    suspend fun restoreCassette(id: Long, deletedAt: Long) = db.withTransaction {
        dao.setCassetteDeleted(id, null)
        dao.restoreMemosOf(id, deletedAt)
    }

    // --- nagrania

    suspend fun moveMemos(ids: List<String>, cassetteId: Long?) = db.withTransaction {
        dao.moveMemos(ids, cassetteId)
        cassetteId?.let { dao.touchCassette(it, clock()) }
    }

    suspend fun trashMemos(ids: List<String>) = dao.setMemosDeleted(ids, clock())

    suspend fun eraseMemos(memos: List<Memo>) {
        val ids = memos.map { it.id }
        db.withTransaction {
            dao.deleteJobsOf(ids)
            dao.eraseMemos(ids)
            dao.eraseEmptyDeletedCassettes()
        }
        memos.forEach {
            audioFile(it).delete()
            cleanFile(it)?.delete()
        }
    }

    /** Kosz trzyma nagrania 30 dni. */
    suspend fun purgeTrash() = eraseMemos(dao.expired(clock() - 30L * 24 * 3600 * 1000))

    suspend fun saveTranscript(memoId: String, transcript: Transcript) =
        dao.setTranscript(memoId, transcript.encode(), transcript.plainText)

    suspend fun search(query: String, boxId: Long? = null): List<Memo> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return dao.search(q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"), boxId)
    }

    // --- cel nagrania

    /** Kolejność: trwający stały termin, potem ostatnio używana kaseta, na końcu „Nieposegregowane”. */
    suspend fun suggestTarget(now: LocalDateTime = LocalDateTime.now()): RecordTarget {
        val slot = dao.slots().first().current(now)
        if (slot != null) {
            dao.box(slot.boxId)?.let { box ->
                val cassette = dao.newestCassetteIn(box.id)
                return RecordTarget(box.id, box.title, cassette?.id, cassette?.title, cassette?.color ?: box.color, slot)
            }
        }
        return settings.get().lastCassetteId?.let { targetFor(it) } ?: RecordTarget()
    }

    suspend fun targetFor(cassetteId: Long): RecordTarget? {
        val cassette = dao.cassette(cassetteId)?.takeIf { it.deletedAt == null } ?: return null
        val box = cassette.boxId?.let { dao.box(it) }
        return RecordTarget(box?.id, box?.title, cassette.id, cassette.title, cassette.color)
    }

    /** Pudełko bez kaset dostaje pierwszą dopiero wtedy, gdy naprawdę zaczyna się nagranie. */
    suspend fun materialize(target: RecordTarget): RecordTarget {
        if (target.cassetteId != null || target.boxId == null) return target
        val title = "Kaseta 1"
        val id = createCassette(title, target.color, target.boxId)
        return target.copy(cassetteId = id, cassetteTitle = title)
    }

    /** [follow] = false: następne nagranie zostaje przy dotychczasowej kasecie. */
    suspend fun addMemo(memo: Memo, follow: Boolean = true) {
        dao.insert(memo)
        memo.cassetteId?.let { id ->
            dao.touchCassette(id, clock())
            if (follow) settings.update { it.copy(lastCassetteId = id) }
        }
    }

    suspend fun autoTitle(cassetteId: Long?, createdAt: Long): String {
        val cassette = cassetteId?.let { dao.cassette(it) }
        val name = cassette?.boxId?.let { dao.box(it) }?.itemName ?: "Nagranie"
        val number = dao.countEver(cassetteId) + 1
        if (!settings.get().autoName) return "$name $number"
        val date = Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault())
        return "$name $number, ${date.format(DateTimeFormatter.ofPattern("d MMMM", PL))}"
    }

    /** Czy nowe nagranie ma samo wejść do nocnej kolejki: tylko gdy plan jest włączony i ktoś o to poprosił. */
    suspend fun wantsAutoQueue(cassetteId: Long?): Boolean {
        val s = settings.get()
        if (!s.planEnabled) return false
        if (s.autoQueue) return true
        val boxId = cassetteId?.let { dao.cassette(it) }?.boxId ?: return false
        return dao.box(boxId)?.autoQueue == true
    }
}
