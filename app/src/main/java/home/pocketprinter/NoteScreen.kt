package home.pocketprinter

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
import androidx.compose.ui.input.pointer.pointerInput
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
    val live = remember { mutableStateListOf<Offset>() } // the line being drawn
    val selected = note.find(note.selected)
    val accent = MaterialTheme.colorScheme.primary

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        TopRow("Note", back)
        TextButton(openSaved) { Text("My notes") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ writing = Thing(0, 0f, 0f, text = "") }) { Text("Text") }
        Button({ picking = true }) { Text("Stickers") }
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
                    val movable = object : Movable {
                        override fun grab(at: Offset): Boolean { note.selected = note.hit(at * dots)?.id ?: return false; return true }
                        override fun hasSelection() = note.find(note.selected) != null
                        override fun deselect() { note.selected = null }
                        override fun begin() = note.remember()
                        override fun change(pan: Offset, zoom: Float, turn: Float) {
                            val t = note.find(note.selected) ?: return
                            note.replace(
                                t.copy(
                                    x = (t.x + pan.x * dots).coerceIn(0f, Protocol.WIDTH.toFloat()), y = (t.y + pan.y * dots).coerceIn(0f, note.height.toFloat()),
                                    scale = (t.scale * zoom).coerceIn(t.limits), angle = t.angle + turn,
                                )
                            )
                        }
                        override fun end() {}
                    }
                    awaitEachGesture { moveThings(movable) }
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
                if (selected != null) rotate(selected.angle, Offset(selected.x, selected.y)) {
                    val s = note.size(selected) + Offset(16f, 16f)
                    drawRect(
                        accent, Offset(selected.x - s.x / 2, selected.y - s.y / 2), Size(s.x, s.y),
                        style = Outline(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
                    )
                }
            }
        }
    }

    if (selected != null) {
        ThingButtons(selected, { note.remember(); note.replace(it) }, { note.delete(selected.id) }) {
            if (selected.text != null) OutlinedButton({ writing = selected }) { Text("Change text") }
        }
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

    if (picking) StickerSheet(note, { picking = false }) { note.add(sticker = it); tool = Tool.MOVE; picking = false }
    writing?.let { old ->
        TextDialog(old, { writing = null }) { text, font ->
            if (old.id == 0L) note.add(text = text, font = font)
            else { note.remember(); note.replace(old.copy(text = text, font = font)) }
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
    ModalBottomSheet(close, containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                (listOf("Recent").filter { note.recent.isNotEmpty() } + note.stickers.keys).forEach { FilterChip(set == it, { set = it }, { Text(it.substringAfter(' ')) }) }
            }
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.heightIn(max = 420.dp),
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
private fun TextDialog(old: Thing, close: () -> Unit, done: (String, Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf(old.text.orEmpty()) }
    var font by rememberSaveable { mutableIntStateOf(old.font) }
    AlertDialog(
        close, { Button({ done(text.trim(), font) }, enabled = text.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text("Text") },
        text = {
            Column {
                OutlinedTextField(text, { if (it.length <= 500) text = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 6)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FONTS.forEachIndexed { i, (label, _) -> FilterChip(font == i, { font = i }, { Text(label) }) }
                }
            }
        },
    )
}
