package pl.jack4b.dyktafon.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.jack4b.dyktafon.data.Library
import pl.jack4b.dyktafon.data.Memo

data class PlayerState(
    val queue: List<String> = emptyList(),
    val memoId: String? = null,
    val positionMs: Long = 0,
    val playing: Boolean = false,
    val speed: Float = 1f,
    val error: String? = null,
)

/** Kaseta jako jedna ciągła taśma: playlista nagrań w kolejności, bez przerw między nimi. */
class TapePlayer(
    private val context: Context,
    private val library: Library,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    private var controller: MediaController? = null
    private val connecting = Mutex()

    private suspend fun connect(): MediaController = connecting.withLock {
        controller?.takeIf { it.isConnected } ?: MediaController.Builder(
            context, SessionToken(context, ComponentName(context, PlaybackService::class.java)),
        ).buildAsync().await().also { c ->
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = sync(player)

                override fun onPlayerError(error: PlaybackException) =
                    _state.update { it.copy(error = "Nie da się odtworzyć nagrania") }
            })
        }
    }

    private var ticker: Job? = null

    private fun sync(p: Player) {
        _state.update {
            it.copy(
                memoId = p.currentMediaItem?.mediaId,
                positionMs = p.currentPosition.coerceAtLeast(0),
                playing = p.isPlaying,
                speed = p.playbackParameters.speed,
            )
        }
        applyTone()
        // Zegar pozycji tyka tylko w czasie odtwarzania.
        if (p.isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (p.isPlaying) {
                    delay(60)
                    _state.update { it.copy(positionMs = p.currentPosition.coerceAtLeast(0)) }
                }
            }
        }
    }

    /** Playlista razem z plikami, które naprawdę grają. */
    private var tape: List<Memo> = emptyList()
    private var album = ""

    /** Porównanie z oryginałem: bez odszumiania i korektora. */
    private var original = false

    private fun source(m: Memo) = if (original) library.audioFile(m) else library.playedFile(m)

    private fun applyTone() {
        LiveTone.tone = if (original) null else tape.firstOrNull { it.id == _state.value.memoId }?.sound
    }

    fun play(memos: List<Memo>, startId: String, positionMs: Long = 0, album: String = "") = scope.launch {
        if (memos.isEmpty()) return@launch
        val c = connect()
        val ids = memos.map { it.id }
        val index = ids.indexOf(startId).coerceAtLeast(0)
        val same = _state.value.queue == ids && c.mediaItemCount == ids.size && tape.map(::source) == memos.map(::source)
        tape = memos
        this@TapePlayer.album = album
        if (same) {
            c.seekTo(index, positionMs)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
        } else {
            c.setMediaItems(memos.map { it.toItem(album) }, index, positionMs)
            _state.update { it.copy(queue = ids, error = null) }
            c.prepare()
        }
        LiveTone.tone = if (original) null else memos[index].sound
        c.play()
    }

    /** Nagranie dostało nową barwę albo odszumioną kopię. Granie idzie dalej z tego samego miejsca. */
    fun refresh(memo: Memo) = scope.launch {
        val i = tape.indexOfFirst { it.id == memo.id }
        if (i < 0) return@launch
        val before = source(tape[i])
        tape = tape.toMutableList().also { it[i] = memo }
        if (source(memo) != before) reload()
        applyTone()
    }

    fun compare(withOriginal: Boolean) = scope.launch {
        if (original == withOriginal) return@launch
        val before = tape.map(::source)
        original = withOriginal
        if (tape.map(::source) != before) reload()
        applyTone()
    }

    private fun reload() = withController {
        if (it.mediaItemCount == 0) return@withController
        it.setMediaItems(tape.map { m -> m.toItem(album) }, it.currentMediaItemIndex, it.currentPosition)
        it.prepare()
    }

    private fun Memo.toItem(album: String) = MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.fromFile(source(this)))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(album).build())
        .build()

    fun toggle() = withController {
        if (it.isPlaying) it.pause() else {
            if (it.playbackState == Player.STATE_ENDED) it.seekTo(0, 0)
            it.play()
        }
    }

    fun pause() = withController { it.pause() }

    fun stop() = withController {
        it.stop()
        it.clearMediaItems()
        _state.value = PlayerState(speed = _state.value.speed)
    }

    /** Klawisze przewijania: 10 sekund, z przejściem do sąsiedniego nagrania na krańcach. */
    fun back() = withController {
        if (it.currentPosition < 1500 && it.hasPreviousMediaItem()) {
            it.seekToPreviousMediaItem()
        } else {
            it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0))
        }
    }

    fun forward() = withController {
        val left = it.duration - it.currentPosition
        if (left in 0..10_000 && it.hasNextMediaItem()) it.seekToNextMediaItem() else it.seekTo(it.currentPosition + 10_000)
    }

    fun cycleSpeed() = withController {
        val next = SPEEDS[(SPEEDS.indexOfFirst { s -> s == it.playbackParameters.speed } + 1) % SPEEDS.size]
        it.setPlaybackSpeed(next)
        _state.update { s -> s.copy(speed = next) }
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.takeIf { it.isConnected }?.let(block)
    }

    private companion object {
        val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
    }
}
