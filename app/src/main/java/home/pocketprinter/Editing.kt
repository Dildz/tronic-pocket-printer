package home.pocketprinter

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val PICTURE_STYLES = listOf(Dither.CONTRAST to "Bold", Dither.SMOOTH to "Soft", Dither.GRID to "Dotty")

/**
 * The screen for notes and banners: the paper in the middle, one bar above and one below. The bottom bar changes with
 * what's selected but keeps its height, so the paper never moves. New options belong in those bars, not around the paper.
 */
@Composable
fun Editor(
    printing: Printing, board: Board, hint: String, menu: List<Pair<String, () -> Unit>>, back: () -> Unit,
    full: Boolean = false, setFull: ((Boolean) -> Unit)? = null, startWithStickers: Boolean = false,
) {
    val w = rememberWorkspace(board)
    val selected = board.find(board.selected)
    var picking by remember { mutableStateOf(startWithStickers) }
    var writing by remember { mutableStateOf<Thing?>(null) } // id 0 is a new text
    var printed by remember { mutableStateOf(false) } // the print window is open
    var more by remember { mutableStateOf(false) }
    val choosePicture = rememberPicturePicker(board::addPicture)

    // Not the keyboard: it goes over the paper, or the paper would change size
    val insets = if (full) Modifier.displayCutoutPadding() else Modifier.systemBarsPadding().displayCutoutPadding()
    Column(Modifier.fillMaxSize().then(insets)) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(back, Modifier.semantics { contentDescription = "Back" }) { Text("←", fontSize = 26.sp) }
            IconButton(board::undo, enabled = board.canUndo) { Icon(painterResource(R.drawable.ic_undo), "Undo") }
            Spacer(Modifier.weight(1f))
            if (setFull != null) IconButton({ setFull(!full) }) {
                Icon(painterResource(if (full) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen), if (full) "Upright" else "Full screen", Modifier.size(30.dp))
            }
            Box {
                IconButton({ more = true }) { Icon(painterResource(R.drawable.ic_more), "More") }
                DropdownMenu(more, { more = false }) { menu.forEach { (label, action) -> DropdownMenuItem({ Text(label) }, { more = false; action() }) } }
            }
            Button({ board.selected = null; printed = true }, enabled = board.items.isNotEmpty()) { Text("Print") }
        }
        WorkspaceView(w, hint, Modifier.fillMaxWidth().weight(1f))
        // Separate bars: swapping the buttons inside one crashed Compose
        val pen = w.pen
        if (pen != null) Bar {
            Pen.entries.forEach { p -> BarButton(if (p == Pen.ERASER) "🧽" else "●", p.label, size = when (p) { Pen.THIN -> 9; Pen.MEDIUM -> 15; else -> 22 }, on = p == pen) { w.pen = p } }
            BarButton("✓", "Done") { w.pen = null }
        } else if (selected?.text != null) Bar {
            BarButton("✏️", "Edit") { writing = selected }
            BarMenu("Aa", "Font") { close ->
                FONTS.forEachIndexed { i, (label, _) -> Choice(label, selected.font == i) { close(); board.rewrite(selected, font = i) } }
                HorizontalDivider()
                Choice("Colour in", selected.outline) { close(); board.rewrite(selected, outline = !selected.outline) }
            }
            BarButton("↕", "Fill paper", size = 27) { board.fillPaper(selected) }
            BarButton("⬆", "To front", size = 27, enabled = board.items.last() != selected) { board.toFront(selected) }
        } else if (selected?.picture != null) Bar {
            BarMenu("◐", "Style") { close ->
                PICTURE_STYLES.forEach { (style, label) -> Choice(label, selected.style == style) { close(); board.change(selected.copy(style = style)) } }
            }
            BarButton("↕", "Fill paper", size = 27) { board.fillPaper(selected) }
            BarButton("⬆", "To front", size = 27, enabled = board.items.last() != selected) { board.toFront(selected) }
        } else if (selected != null) Bar {
            BarButton("↕", "Fill paper", size = 27) { board.fillPaper(selected) }
            BarButton("⬆", "To front", size = 27, enabled = board.items.last() != selected) { board.toFront(selected) }
        } else Bar {
            BarButton("T", "Text") { writing = Thing(0, 0f, 0f, text = "", font = if (board.sideways) 1 else 0, wide = board.sideways) }
            BarButton("⭐", "Sticker") { picking = true }
            BarButton("🖼️", "Picture", onClick = choosePicture)
            if (!board.sideways) BarButton("✏️", "Draw") { w.pen = Pen.MEDIUM }
        }
    }

    if (picking) StickerSheet(board.art, { picking = false }) { board.addSticker(it); picking = false }
    writing?.let { old ->
        TextDialog(old, { writing = null }) { text ->
            if (old.id == 0L) board.addText(text, old.font) else board.rewrite(old, text)
            writing = null
        }
    }
    if (w.askLength) LengthDialog(board) { w.askLength = false }
    if (printed) PrintDialog(printing, board) { printed = false }
}

@Composable
private fun Bar(buttons: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().height(66.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically, buttons,
)

@Composable
private fun BarButton(icon: String, label: String, enabled: Boolean = true, size: Int = 22, on: Boolean = false, onClick: () -> Unit) = Column(
    Modifier.height(60.dp).widthIn(min = 66.dp).clip(RoundedCornerShape(12.dp)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .clickable(enabled, onClick = onClick).alpha(if (enabled) 1f else .35f).padding(horizontal = 6.dp),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Box(Modifier.height(30.dp), Alignment.Center) { Text(icon, fontSize = size.sp, fontWeight = FontWeight.Bold) }
    Text(label, fontSize = 13.sp, maxLines = 1)
}

/** A button in the bar that opens a list. */
@Composable
private fun BarMenu(icon: String, label: String, choices: @Composable ColumnScope.(() -> Unit) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    BarButton(icon, label) { open = true }
    DropdownMenu(open, { open = false }) { choices { open = false } }
}

@Composable
private fun Choice(label: String, on: Boolean, choose: () -> Unit) = DropdownMenuItem({ Text(label) }, choose, trailingIcon = { if (on) Text("✓") })

@Composable
private fun LengthDialog(board: Board, close: () -> Unit) = AlertDialog(
    close, { TextButton(close) { Text("OK") } }, title = { Text("Paper length") },
    text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedButton({ board.remember(); board.setLength(stepLength(board.length(), false)) }, Modifier.semantics { contentDescription = "Shorter" }) { Text("−", fontSize = 20.sp) }
                Text(cm(board.length()), fontSize = 20.sp)
                OutlinedButton({ board.remember(); board.setLength(stepLength(board.length(), true)) }, Modifier.semantics { contentDescription = "Longer" }) { Text("+", fontSize = 20.sp) }
            }
            FilterChip(board.cut == null, { board.remember(); board.cut = null }, { Text("Automatic") })
            Text(if (board.cut == null) "Cut where your design ends" else "You can also drag the ✂ along the paper")
        }
    },
)

@Composable
private fun PrintDialog(printing: Printing, board: Board, close: () -> Unit) {
    val length = board.length()
    val tooLong = length > board.longest
    var making by remember { mutableStateOf(true) }
    val picture by produceState<Bitmap?>(null, board) {
        if (!tooLong) value = withContext(Dispatchers.Default) { board.picture() }
        making = false
    }
    LaunchedEffect(Unit) { if (!printing.busy) printing.message = "" }
    AlertDialog(
        close,
        { Button({ picture?.let { printing.print(if (board.sideways) it.turned() else it) } }, enabled = picture != null && !printing.busy) {
            Text("Print" + (picture?.let { " (${paperNeeded(if (board.sideways) it.width else it.height)} cm)" } ?: ""))
        } },
        dismissButton = { TextButton(close) { Text("Close") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                picture?.let { Image(remember(it) { it.asImageBitmap() }, "What will print", Modifier.fillMaxWidth().heightIn(max = if (board.sideways) 110.dp else 260.dp)) }
                if (tooLong) Text("That's longer than ${cm(board.longest)}. Try fewer words, or make things smaller")
                else if (!making && picture == null) Text("There's nothing on the paper yet")
                if (board.sticksOut()) Text("Something is past the ✂, and that part won't be printed", color = MaterialTheme.colorScheme.error)
                Darkness(printing)
                PrintProgress(printing)
            }
        },
    )
}

/** Opens the photo picker, and hands [done] the name of our own copy of the picture. */
@Composable
fun rememberPicturePicker(done: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                done(withContext(Dispatchers.IO) { keepPicture(context, uri) })
            } catch (e: Exception) {
                Log.e("PocketPrinter", "can't add picture", e)
                Toast.makeText(context, "Couldn't open that picture", Toast.LENGTH_LONG).show()
            }
        }
    }
    return { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
}

// ponytail: pictures stay when their note is deleted (undo and copied notes may still use them), about 0.2 MB each
private fun keepPicture(context: Context, uri: Uri): String {
    val full = decode(context, uri)
    val fit = minOf(1f, 1000f / maxOf(full.width, full.height))
    val page = blank(maxOf(1, (full.width * fit).toInt()), maxOf(1, (full.height * fit).toInt())) // white behind see-through parts
    android.graphics.Canvas(page).drawBitmap(Bitmap.createScaledBitmap(full, page.width, page.height, true), 0f, 0f, null)
    val name = "${System.currentTimeMillis()}.jpg"
    context.filesDir.resolve("pictures").apply { mkdirs() }.resolve(name).outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    return name
}
