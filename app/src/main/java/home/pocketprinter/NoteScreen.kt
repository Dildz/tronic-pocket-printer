package home.pocketprinter

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun NoteScreen(printing: Printing, note: Note, startWithStickers: Boolean, back: () -> Unit, openSaved: () -> Unit) = Editor(
    printing, note, "Tap Text, Sticker, Picture or Draw to start your note",
    listOf("New note" to note::startNew, "My notes" to openSaved, "Clear the page" to note::clear), back, startWithStickers = startWithStickers,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerSheet(note: Note, close: () -> Unit, choose: (String) -> Unit) {
    var set by rememberSaveable { mutableStateOf(if (note.recent.isEmpty()) note.stickers.keys.first() else "Recent") }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                (listOf("Recent").filter { note.recent.isNotEmpty() } + note.stickers.keys).forEach { FilterChip(set == it, { set = it }, { Text(it.substringAfter(' ')) }) }
            }
            LazyVerticalGrid(
                GridCells.Adaptive(100.dp), Modifier.heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(note.stickers[set] ?: note.recent.toList()) { s ->
                    Card(Modifier.aspectRatio(1f).clickable { note.used(s); choose(s) }, colors = CardDefaults.cardColors(Color.White)) {
                        Image(remember(s) { note.bitmap(s).asImageBitmap() }, "Sticker", Modifier.fillMaxSize().padding(14.dp))
                    }
                }
            }
            Text("Stickers by OpenMoji, CC BY-SA 4.0", Modifier.padding(vertical = 10.dp), fontSize = 12.sp)
        }
    }
}

@Composable
fun TextDialog(old: Thing, close: () -> Unit, done: (String) -> Unit) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(old.text.orEmpty(), TextRange(old.text.orEmpty().length))) }
    val text = field.text.trim()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        close, { Button({ done(text) }, enabled = text.isNotEmpty()) { Text("OK") } }, dismissButton = { TextButton(close) { Text("Cancel") } },
        text = {
            // One line for banners. Enter is the same as OK, which the keyboard covers when sideways
            OutlinedTextField(
                field, { if (it.text.length <= 500) field = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Your text") },
                singleLine = old.wide, minLines = if (old.wide) 1 else 3, maxLines = if (old.wide) 1 else 6,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (old.wide) ImeAction.Done else ImeAction.Default),
                keyboardActions = KeyboardActions { if (text.isNotEmpty()) done(text) },
            )
        },
    )
}
