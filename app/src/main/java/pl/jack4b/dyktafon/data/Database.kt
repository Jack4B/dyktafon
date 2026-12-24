package pl.jack4b.dyktafon.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import pl.jack4b.dyktafon.audio.Tone

/** Pudełko: jeden przedmiot, projekt albo obszar życia. */
@Entity(tableName = "box")
data class Box(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val color: Int,
    /** Jak nazywać kolejne nagrania: „Wykład”, „Spotkanie”, „Lekcja”… */
    val itemName: String = "Nagranie",
    /** Nowe nagrania z tego pudełka same trafiają do nocnej kolejki. */
    val autoQueue: Boolean = false,
    val createdAt: Long,
)

/** Kaseta: jeden temat z wieloma nagraniami. Bez pudełka leży luzem. */
@Entity(tableName = "cassette", indices = [Index("boxId")])
data class Cassette(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val boxId: Long? = null,
    val title: String,
    val color: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Entity(tableName = "memo", indices = [Index("cassetteId"), Index("deletedAt")])
data class Memo(
    @PrimaryKey val id: String,
    /** null = nieposegregowane. */
    val cassetteId: Long?,
    val title: String,
    val createdAt: Long,
    val durationMs: Long,
    val fileName: String,
    val sizeBytes: Long,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val peaks: ByteArray = ByteArray(0),
    val marksMs: String = "",
    /** Spakowany [Transcript]. */
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val transcript: ByteArray? = null,
    /** Czysty tekst, tylko do wyszukiwania. */
    val searchText: String = "",
    val summary: String? = null,
    val deletedAt: Long? = null,
    /** Odszumiona kopia w katalogu nagrań. Transkrypcja jej nie używa. */
    val cleanName: String? = null,
    /** Zapisany [Tone] korektora. */
    val tone: String? = null,
) {
    val sound: Tone? get() = Tone.decode(tone)
    val improved: Boolean get() = cleanName != null || sound?.isFlat == false
    val marks: List<Long> get() = marksMs.split(',').mapNotNull { it.toLongOrNull() }

    override fun equals(other: Any?) =
        other is Memo && id == other.id && cassetteId == other.cassetteId && title == other.title &&
            transcript.contentEquals(other.transcript) && summary == other.summary &&
            durationMs == other.durationMs && sizeBytes == other.sizeBytes &&
            marksMs == other.marksMs && cleanName == other.cleanName && tone == other.tone && deletedAt == other.deletedAt &&
            peaks.contentEquals(other.peaks)

    override fun hashCode() = id.hashCode()
}

enum class JobType { TRANSCRIBE, SUMMARIZE, CLEAN }

/** NOW startuje od razu, WINDOW czeka na okno z planu. */
enum class JobMode { NOW, WINDOW }

enum class JobState { QUEUED, RUNNING, FAILED }

@Entity(tableName = "job", indices = [Index("memoId", "type", unique = true)])
data class Job(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memoId: String,
    val type: JobType,
    val mode: JobMode,
    val state: JobState = JobState.QUEUED,
    /** Dokąd transkrypcja już doszła. Po przerwie rusza stąd, nie od zera. */
    val progressMs: Long = 0,
    val error: String? = null,
    val createdAt: Long,
)

/** Gotowy kawałek trwającej transkrypcji. Dopisywany, więc długie nagranie nie przepisuje się w kółko. */
@Entity(
    tableName = "job_part",
    foreignKeys = [ForeignKey(entity = Job::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("jobId")],
)
data class JobPart(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val content: ByteArray,
)

/** Stały termin: w tym czasie nagrania same trafiają do wskazanego pudełka. */
@Entity(tableName = "slot", indices = [Index("boxId")])
data class Slot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val boxId: Long,
    /** 1 = poniedziałek … 7 = niedziela. */
    val day: Int,
    val startMin: Int,
    val endMin: Int,
    val place: String = "",
    /** Co ile tygodni: 1 albo 2. */
    val everyWeeks: Int = 1,
    /** Przy cyklu dwutygodniowym: parzystość tygodnia, w którym termin wypada. */
    val weekParity: Int = 0,
)

/** Folder innej aplikacji, z którego wczytujemy kopie nagrań. */
@Entity(tableName = "source_folder", indices = [Index("uri", unique = true)])
data class SourceFolder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val name: String,
    /** null = kaseta o nazwie folderu powstanie przy pierwszym wczytaniu. */
    val cassetteId: Long? = null,
    /** Nowe pliki wczytują się po otwarciu aplikacji. */
    val auto: Boolean = false,
)

/** Plik już obsłużony. Dzięki temu nagranie skasowane w bibliotece nie wraca z folderu. */
@Entity(
    tableName = "source_file", primaryKeys = ["folderId", "memoId"],
    foreignKeys = [ForeignKey(entity = SourceFolder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.CASCADE)],
)
data class SourceFile(val folderId: Long, val memoId: String, val failed: Boolean)

data class CassetteStats(
    @Embedded val cassette: Cassette,
    val memoCount: Int,
    val durationMs: Long,
    val sizeBytes: Long,
)

/** Nagranie na liście ostatnich: bez tekstu, który potrafi ważyć megabajty. */
class RecentMemo(
    val id: String,
    val cassetteId: Long?,
    val title: String,
    val createdAt: Long,
    val durationMs: Long,
    val peaks: ByteArray,
    val hasText: Boolean,
    val hasSummary: Boolean,
    val cassetteTitle: String?,
    val color: Int?,
    val boxTitle: String?,
)

data class QueueItem(
    @Embedded val job: Job,
    val memoTitle: String,
    val durationMs: Long,
    val cassetteTitle: String?,
    val cassetteColor: Int?,
)

@Dao
interface TapeDao {
    // Pudełka
    @Query("SELECT * FROM box ORDER BY createdAt")
    fun boxes(): Flow<List<Box>>

    @Query("SELECT * FROM box WHERE id = :id")
    suspend fun box(id: Long): Box?

    @Insert suspend fun insert(box: Box): Long

    @Update suspend fun update(box: Box)

    @Query("DELETE FROM box WHERE id = :id")
    suspend fun deleteBoxRow(id: Long)

    @Query("UPDATE cassette SET boxId = NULL WHERE boxId = :boxId")
    suspend fun unboxCassettes(boxId: Long)

    // Kasety
    @Query(
        """SELECT c.*, COUNT(m.id) AS memoCount, COALESCE(SUM(m.durationMs), 0) AS durationMs,
           COALESCE(SUM(m.sizeBytes), 0) AS sizeBytes
           FROM cassette c LEFT JOIN memo m ON m.cassetteId = c.id AND m.deletedAt IS NULL
           WHERE c.deletedAt IS NULL GROUP BY c.id ORDER BY c.updatedAt DESC""",
    )
    fun cassettes(): Flow<List<CassetteStats>>

    @Query("SELECT * FROM cassette WHERE id = :id")
    suspend fun cassette(id: Long): Cassette?

    @Query("SELECT * FROM cassette WHERE boxId = :boxId AND deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1")
    suspend fun newestCassetteIn(boxId: Long): Cassette?

    @Insert suspend fun insert(cassette: Cassette): Long

    @Update suspend fun update(cassette: Cassette)

    @Query("UPDATE cassette SET updatedAt = :at WHERE id = :id")
    suspend fun touchCassette(id: Long, at: Long)

    @Query("UPDATE cassette SET deletedAt = :at WHERE id = :id")
    suspend fun setCassetteDeleted(id: Long, at: Long?)

    // Nagrania
    @Query("SELECT * FROM memo WHERE cassetteId IS :cassetteId AND deletedAt IS NULL ORDER BY createdAt")
    fun memosIn(cassetteId: Long?): Flow<List<Memo>>

    @Query(
        """SELECT m.* FROM memo m JOIN cassette c ON c.id = m.cassetteId
           WHERE c.boxId = :boxId AND c.deletedAt IS NULL AND m.deletedAt IS NULL
           ORDER BY m.createdAt""",
    )
    suspend fun memosInBox(boxId: Long): List<Memo>

    @Query(
        """SELECT m.id, m.cassetteId, m.title, m.createdAt, m.durationMs, m.peaks,
           m.transcript IS NOT NULL AS hasText, m.summary IS NOT NULL AS hasSummary,
           c.title AS cassetteTitle, c.color AS color, b.title AS boxTitle
           FROM memo m LEFT JOIN cassette c ON c.id = m.cassetteId LEFT JOIN box b ON b.id = c.boxId
           WHERE m.deletedAt IS NULL ORDER BY m.createdAt DESC LIMIT :limit""",
    )
    fun recent(limit: Int): Flow<List<RecentMemo>>

    @Query("SELECT * FROM memo WHERE id = :id")
    fun watch(id: String): Flow<Memo?>

    @Query("UPDATE memo SET cleanName = :name WHERE id = :id")
    suspend fun setClean(id: String, name: String?): Int

    @Query("UPDATE memo SET tone = :tone WHERE id = :id")
    suspend fun setTone(id: String, tone: String?)

    /** Wczytane pliki bez fali czekają na zmniejszenie. Czytanych właśnie przez transkrypcję nie ruszamy. */
    @Query(
        """SELECT id FROM memo WHERE length(peaks) = 0 AND deletedAt IS NULL
           AND id NOT IN (SELECT memoId FROM job WHERE state = 'RUNNING') ORDER BY createdAt DESC""",
    )
    suspend fun uncompacted(): List<String>

    @Query(
        """UPDATE memo SET fileName = :new, sizeBytes = :size, durationMs = :durationMs, peaks = :peaks
           WHERE id = :id AND fileName = :old""",
    )
    suspend fun setAudio(id: String, old: String, new: String, size: Long, durationMs: Long, peaks: ByteArray): Int

    @Query("SELECT COUNT(*) FROM memo WHERE cassetteId IS NULL AND deletedAt IS NULL")
    fun looseCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM memo WHERE cassetteId IS :cassetteId")
    suspend fun countEver(cassetteId: Long?): Int

    @Query("SELECT * FROM memo WHERE id = :id")
    suspend fun memo(id: String): Memo?

    @Query("SELECT * FROM memo WHERE id IN (:ids)")
    suspend fun memos(ids: List<String>): List<Memo>

    @Query("SELECT * FROM memo WHERE deletedAt IS NULL ORDER BY createdAt")
    suspend fun allMemos(): List<Memo>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(memo: Memo): Long

    @Query("UPDATE memo SET cassetteId = :cassetteId WHERE id IN (:ids)")
    suspend fun moveMemos(ids: List<String>, cassetteId: Long?)

    @Query("UPDATE memo SET title = :title WHERE id = :id")
    suspend fun renameMemo(id: String, title: String)

    @Query("UPDATE memo SET transcript = :packed, searchText = :text WHERE id = :id")
    suspend fun setTranscript(id: String, packed: ByteArray?, text: String)

    @Query("UPDATE memo SET summary = :summary WHERE id = :id")
    suspend fun setSummary(id: String, summary: String?)

    @Query("UPDATE memo SET deletedAt = :at WHERE id IN (:ids)")
    suspend fun setMemosDeleted(ids: List<String>, at: Long?)

    @Query("UPDATE memo SET deletedAt = :at WHERE cassetteId = :cassetteId AND deletedAt IS NULL")
    suspend fun deleteMemosOf(cassetteId: Long, at: Long)

    @Query("UPDATE memo SET deletedAt = NULL WHERE cassetteId = :cassetteId AND deletedAt = :at")
    suspend fun restoreMemosOf(cassetteId: Long, at: Long)

    @Query("SELECT * FROM memo WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun trash(): Flow<List<Memo>>

    @Query("SELECT * FROM memo WHERE deletedAt < :before")
    suspend fun expired(before: Long): List<Memo>

    @Query(
        """UPDATE memo SET deletedAt = NULL, cassetteId = CASE WHEN cassetteId IN
           (SELECT id FROM cassette WHERE deletedAt IS NULL) THEN cassetteId ELSE NULL END
           WHERE id IN (:ids)""",
    )
    suspend fun restoreMemos(ids: List<String>)

    @Query("DELETE FROM memo WHERE id IN (:ids)")
    suspend fun eraseMemos(ids: List<String>)

    @Query(
        "DELETE FROM cassette WHERE deletedAt IS NOT NULL AND id NOT IN (SELECT cassetteId FROM memo WHERE cassetteId IS NOT NULL)",
    )
    suspend fun eraseEmptyDeletedCassettes()

    @Query(
        """SELECT * FROM memo WHERE deletedAt IS NULL AND
           (searchText LIKE '%' || :q || '%' ESCAPE '\' OR title LIKE '%' || :q || '%' ESCAPE '\'
            OR summary LIKE '%' || :q || '%' ESCAPE '\')
           AND (:boxId IS NULL OR cassetteId IN (SELECT id FROM cassette WHERE boxId = :boxId))
           ORDER BY createdAt DESC LIMIT 200""",
    )
    suspend fun search(q: String, boxId: Long?): List<Memo>

    // Kolejka
    @Query(
        """SELECT j.*, m.title AS memoTitle, m.durationMs AS durationMs,
           c.title AS cassetteTitle, c.color AS cassetteColor
           FROM job j JOIN memo m ON m.id = j.memoId LEFT JOIN cassette c ON c.id = m.cassetteId
           WHERE m.deletedAt IS NULL ORDER BY j.state = 'RUNNING' DESC, j.mode, j.createdAt, j.id""",
    )
    fun queue(): Flow<List<QueueItem>>

    @Query("SELECT * FROM job WHERE memoId = :memoId AND type = :type")
    suspend fun job(memoId: String, type: JobType): Job?

    @Query("SELECT * FROM job WHERE id = :id")
    suspend fun job(id: Long): Job?

    @Query(
        """SELECT j.* FROM job j JOIN memo m ON m.id = j.memoId
           WHERE j.state = 'QUEUED' AND j.mode = :mode AND m.deletedAt IS NULL
           ORDER BY j.type = 'SUMMARIZE', j.createdAt, j.id LIMIT 1""",
    )
    suspend fun nextJob(mode: JobMode): Job?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(job: Job): Long

    @Query("UPDATE job SET mode = :mode, state = 'QUEUED', error = NULL WHERE id = :id AND state != 'RUNNING'")
    suspend fun requeue(id: Long, mode: JobMode)

    @Query("UPDATE job SET mode = 'NOW', state = 'QUEUED', error = NULL WHERE state != 'RUNNING'")
    suspend fun runAllNow()

    @Query("UPDATE job SET state = :state, error = :error WHERE id = :id")
    suspend fun setJobState(id: Long, state: JobState, error: String? = null)

    @Query("UPDATE job SET progressMs = :progressMs WHERE id = :id")
    suspend fun setJobProgress(id: Long, progressMs: Long)

    @Insert suspend fun insert(part: JobPart)

    @Query("SELECT content FROM job_part WHERE jobId = :jobId ORDER BY id")
    suspend fun jobParts(jobId: Long): List<ByteArray>

    /** Zwraca zlecenie albo null, jeśli w międzyczasie je anulowano. */
    @Transaction
    suspend fun saveProgress(jobId: Long, progressMs: Long, content: ByteArray): Job? {
        val job = job(jobId) ?: return null
        insert(JobPart(jobId = jobId, content = content))
        setJobProgress(jobId, progressMs)
        return job
    }

    @Query("UPDATE job SET state = 'QUEUED' WHERE state = 'RUNNING'")
    suspend fun releaseRunning()

    @Query("DELETE FROM job WHERE id = :id")
    suspend fun deleteJob(id: Long)

    @Query("DELETE FROM job WHERE memoId IN (:memoIds)")
    suspend fun deleteJobsOf(memoIds: List<String>)

    // Stałe terminy
    @Query("SELECT * FROM slot ORDER BY day, startMin")
    fun slots(): Flow<List<Slot>>

    @Insert suspend fun insert(slot: Slot): Long

    @Query("DELETE FROM slot WHERE id = :id")
    suspend fun deleteSlot(id: Long)

    @Query("DELETE FROM slot WHERE boxId = :boxId")
    suspend fun deleteSlotsOf(boxId: Long)

    // Foldery innych aplikacji
    @Query("SELECT * FROM source_folder ORDER BY id")
    fun sourceFolders(): Flow<List<SourceFolder>>

    @Query("SELECT * FROM source_folder WHERE id = :id")
    suspend fun sourceFolder(id: Long): SourceFolder?

    @Insert suspend fun insert(folder: SourceFolder): Long

    @Query("UPDATE source_folder SET cassetteId = :cassetteId WHERE id = :id")
    suspend fun setSourceCassette(id: Long, cassetteId: Long?)

    @Query("UPDATE source_folder SET auto = :auto WHERE id = :id")
    suspend fun setSourceAuto(id: Long, auto: Boolean)

    @Query("DELETE FROM source_folder WHERE id = :id")
    suspend fun deleteSourceFolder(id: Long)

    @Query("SELECT * FROM source_file")
    suspend fun sourceFiles(): List<SourceFile>

    /** Folder odłączony w trakcie wczytywania nie ma już gdzie zapisać wpisu. */
    @Transaction
    suspend fun insert(file: SourceFile) {
        if (sourceFolder(file.folderId) != null) put(file)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(file: SourceFile)

    @Query("SELECT id FROM memo")
    suspend fun memoIds(): List<String>
}

@Database(
    entities = [Box::class, Cassette::class, Memo::class, Job::class, JobPart::class, Slot::class, SourceFolder::class, SourceFile::class],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class TapeDatabase : RoomDatabase() {
    abstract fun dao(): TapeDao
}
