package pl.jack4b.dyktafon.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pl.jack4b.dyktafon.data.Memo
import pl.jack4b.dyktafon.ui.LocalUi
import pl.jack4b.dyktafon.ui.MemoKey
import pl.jack4b.dyktafon.ui.date
import pl.jack4b.dyktafon.ui.deck.Screen
import pl.jack4b.dyktafon.ui.deck.TopBar
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

@Composable
fun SearchScreen(boxId: Long?) {
    val ui = LocalUi.current
    val library = ui.graph.library
    val tapes by library.dao.cassettes().collectAsStateWithLifecycle(emptyList())
    val boxes by library.dao.boxes().collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Memo>?>(null) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            found = null
        } else {
            delay(180)
            found = library.search(query.trim(), boxId)
        }
    }

    Screen {
        TopBar(if (boxId == null) "Szukaj" else "Szukaj: ${boxes.firstOrNull { it.id == boxId }?.title.orEmpty()}", { ui.back() }, compact = true)
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).focusRequester(focus),
            placeholder = { Text("Słowo z nagrania, tytuł, streszczenie") }, singleLine = true, shape = RoundedCornerShape(if (Deck.modern) 28.dp else 4.dp),
        )
        val hits = found
        if (hits != null && hits.isEmpty()) {
            Empty("Nic nie pasuje. W treści szukam tylko tam, gdzie jest już transkrypcja.")
        } else {
            LazyColumn(Modifier.weight(1f).imePadding(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
                items(hits.orEmpty(), key = { it.id }) { m ->
                    val excerpt = excerpt(m.searchText, query.trim())
                    Column(Modifier.fillMaxWidth().clickable { ui.open(MemoKey(m.id, if (excerpt == null) "" else query.trim())) }.padding(vertical = 12.dp)) {
                        Text(highlight(m.title, query.trim()), color = Deck.Ink, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${tapes.firstOrNull { it.cassette.id == m.cassetteId }?.cassette?.title ?: "Nieposegregowane"}, ${date(m.createdAt)}",
                            color = Deck.Dim, style = Type.Small,
                        )
                        excerpt?.let { Text(highlight(it, query.trim()), Modifier.padding(top = 4.dp), color = Deck.Ink, style = Type.Small) }
                    }
                    HorizontalDivider(color = Deck.Line)
                }
            }
        }
    }
}

fun excerpt(text: String, query: String): String? {
    val at = text.indexOf(query, ignoreCase = true)
    if (at < 0) return null
    val from = if (at < 50) 0 else text.indexOf(' ', at - 50).let { if (it in 0..at) it + 1 else at }
    val to = minOf(text.length, at + query.length + 90)
    return (if (from > 0) "…" else "") + text.substring(from, to).replace('\n', ' ') + if (to < text.length) "…" else ""
}

internal fun highlight(text: String, query: String): AnnotatedString = buildAnnotatedString {
    var from = 0
    while (query.isNotEmpty()) {
        val at = text.indexOf(query, from, ignoreCase = true)
        if (at < 0) break
        append(text.substring(from, at))
        withStyle(SpanStyle(color = Deck.OnVfd, background = Deck.Vfd)) { append(text.substring(at, at + query.length)) }
        from = at + query.length
    }
    append(text.substring(from))
}
