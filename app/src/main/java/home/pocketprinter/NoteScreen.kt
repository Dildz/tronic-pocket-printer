package home.pocketprinter

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class Tool(val label: String, val width: Float) {
    MOVE("✋ Move", 0f), THIN("Thin", 4f), MEDIUM("Medium", 9f), THICK("Thick", 18f), ERASER("Eraser", 34f)
}

private const val MAX_NOTE = 1600 // 20 cm

@Composable
fun NoteScreen(printing: Printing, note: Note, startWithStickers: Boolean, back: () -> Unit, openSaved: () -> Unit) {
    var tool by rememberSaveable { mutableStateOf(if (note.items.isEmpty()) Tool.MEDIUM else Tool.MOVE) }
    var picking by rememberSaveable { mutableStateOf(startWithStickers) }
    var writing by remember { mutableStateOf<Thing?>(null) } // id 0 is a new text
    var clearing by remember { mutableStateOf(false) }
    val choosePicture = rememberPicturePicker { note.add(Thing(newId(), 0f, 0f, picture = it)); tool = Tool.MOVE }
    val haptics = LocalHapticFeedback.current
    val live = remember { mutableStateListOf<Offset>() } // the line being drawn
    val selected = note.find(note.selected)
    val accent = MaterialTheme.colorScheme.primary

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        TopRow("Note", back)
        TextButton(openSaved) { Text("My notes") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ writing = Thing(0, 0f, 0f, text = "") }) { Text("Text") }
        Button({ picking = true }) { Text("Stickers") }
        Button(choosePicture) { Text("Picture") }
        OutlinedButton(note::undo, enabled = note.canUndo) { Text("Undo") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tool.entries.forEach { t -> FilterChip(tool == t, { tool = t; if (t != Tool.MOVE) note.selected = null }, { Text(t.label) }) }
    }

    Card(colors = CardDefaults.cardColors(Color.White)) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(Protocol.WIDTH / note.height.toFloat()).clipToBounds().pointerInput(tool, note.height) {
                val dots = Protocol.WIDTH / size.width.toFloat()
                if (tool == Tool.MOVE) {
                    val mover = Mover(note, { it * dots }, { dots }, 7.dp.toPx(), { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) })
                    awaitEachGesture { moveThings(mover) }
                }
                else awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    live.add(down.position * dots)
                    try {
                        drag(down.id) { change ->
                            change.historical.forEach { live.add(it.position * dots) }
                            live.add(change.position * dots)
                            change.consume()
                        }
                        note.remember()
                        note.items.add(Stroke(live.toList(), tool.width, tool == Tool.ERASER))
                    } finally {
                        live.clear()
                    }
                }
            }
        ) {
            val zoom = size.width / Protocol.WIDTH
            scale(zoom, Offset.Zero) {
                val canvas = drawContext.canvas.nativeCanvas
                note.draw(canvas)
                if (live.isNotEmpty()) note.drawStroke(canvas, live, tool.width, tool == Tool.ERASER)
                drawSelection(note, accent, 1.dp.toPx() / zoom, Offset.Zero, Offset(Protocol.WIDTH.toFloat(), note.height.toFloat()))
            }
        }
    }

    if (selected != null) {
        Text("Drag to move, use two fingers to resize and turn. Tap again to pick what's underneath.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ThingButtons(note, selected) { writing = it } }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ note.startNew(); tool = Tool.MEDIUM }, enabled = note.items.isNotEmpty()) { Text("New note") }
        OutlinedButton({ note.remember(); note.height += 160 }, enabled = note.height < MAX_NOTE) { Text("Longer page") }
        OutlinedButton({ clearing = true }, enabled = note.items.isNotEmpty()) { Text("Start again") }
    }

    val items = note.items.toList()
    var used by remember { mutableIntStateOf(0) }
    LaunchedEffect(items, note.height) {
        delay(200) // not on every step of a drag
        used = withContext(Dispatchers.Default) { note.picture(items, note.height)?.height ?: 0 }
    }
    if (used == 0) Text("Draw something, or add text or a sticker")
    else PrintControls(printing, used) { note.picture(items, note.height)?.let(printing::print) }

    if (picking) StickerSheet(note, { picking = false }) { note.add(Thing(newId(), 0f, 0f, sticker = it)); tool = Tool.MOVE; picking = false }
    writing?.let { old ->
        TextDialog(old, { writing = null }) { text, font, outline ->
            if (old.id == 0L) note.add(Thing(newId(), 0f, 0f, text = text, font = font, outline = outline))
            else note.change(old.copy(text = text, font = font, outline = outline))
            tool = Tool.MOVE
            writing = null
        }
    }
    if (clearing) AlertDialog(
        { clearing = false }, { TextButton({ note.clear(); clearing = false }) { Text("Clear the page") } },
        dismissButton = { TextButton({ clearing = false }) { Text("Keep it") } }, title = { Text("Start again?") },
    )
}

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
fun TextDialog(old: Thing, close: () -> Unit, done: (String, Int, Boolean) -> Unit) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(old.text.orEmpty(), TextRange(old.text.orEmpty().length))) }
    val text = field.text
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    var font by rememberSaveable { mutableIntStateOf(old.font) }
    var outline by rememberSaveable { mutableStateOf(old.outline) }
    AlertDialog(
        close, { Button({ done(text.trim(), font, outline) }, enabled = text.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(close) { Text("Cancel") } }, title = if (old.wide) null else ({ Text("Text") }), // sideways there is little room above the keyboard
        text = {
            val keyboard = LocalSoftwareKeyboardController.current // the one of this window, so not outside AlertDialog
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    field, { if (it.text.length <= 500) field = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = old.wide,
                    keyboardOptions = KeyboardOptions(imeAction = if (old.wide) ImeAction.Done else ImeAction.Default),
                    keyboardActions = KeyboardActions { keyboard?.hide() }, // shows the fonts and OK, which it covers when sideways
                    minLines = if (old.wide) 1 else 3, maxLines = if (old.wide) 1 else 6,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FONTS.forEachIndexed { i, (label, _) -> FilterChip(font == i, { font = i }, { Text(label) }) }
                    FilterChip(outline, { outline = !outline }, { Text("Colour in") })
                }
            }
        },
    )
}
