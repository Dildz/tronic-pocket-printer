package home.pocketprinter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MyNotesScreen(note: Note, back: () -> Unit, open: () -> Unit) {
    var changes by remember { mutableIntStateOf(0) }
    var pages by remember { mutableStateOf<List<Page>?>(null) }
    var deleting by remember { mutableStateOf<Page?>(null) }
    LaunchedEffect(changes) {
        val now = note.page()
        pages = withContext(Dispatchers.IO) { note.store.write(now); note.store.all() }
    }

    TopRow("My notes", back)
    Button({ note.startNew(); open() }) { Text("New note") }
    if (pages?.isEmpty() == true) Text("Notes you make are saved here by themselves")
    pages.orEmpty().chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { page ->
                Column(Modifier.weight(1f)) {
                    Card({ if (page.file != note.file) note.open(page.file); open() }, colors = CardDefaults.cardColors(Color.White)) {
                        Canvas(Modifier.fillMaxWidth().padding(10.dp).aspectRatio(.8f).clipToBounds()) {
                            val fit = minOf(size.width / Protocol.WIDTH, size.height / page.height)
                            scale(fit, Offset.Zero) { note.draw(drawContext.canvas.nativeCanvas, page.items) }
                        }
                    }
                    Row {
                        TextButton({ note.store.write(Page(System.currentTimeMillis(), page.items, page.height, page.cut)); changes++ }) { Text("Copy") }
                        TextButton({ deleting = page }) { Text("Delete") }
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    deleting?.let { page ->
        AlertDialog(
            { deleting = null }, { TextButton({ note.deleteSaved(page.file); deleting = null; changes++ }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Keep it") } }, title = { Text("Delete this note?") }, text = { Text("You can't get it back") },
        )
    }
}
