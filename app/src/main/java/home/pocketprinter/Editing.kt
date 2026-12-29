package home.pocketprinter

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

const val GAP = 16f // left between things that snap side by side

/** A line to snap to: where the middle of the thing has to go, and where to show the line. */
class Target(val middle: Float, val line: Float)

/** Something with things on it that can be selected, moved, resized and turned: a note or a banner. */
abstract class Board {
    abstract val art: Note
    val items = mutableStateListOf<Item>()
    val things get() = items.filterIsInstance<Thing>()
    var selected by mutableStateOf<Long?>(null)
    var guideX by mutableStateOf<Float?>(null)
    var guideY by mutableStateOf<Float?>(null)
    private val history = mutableStateListOf<Pair<List<Item>, Int>>() // items and page height
    open var height by mutableIntStateOf(0)
    val canUndo get() = history.isNotEmpty()

    /** [t] put back within the limits of the page. */
    abstract fun settle(t: Thing): Thing
    /** The page's own snapping lines, across and down, for a thing that reaches [r] from its middle. */
    abstract fun pageLines(r: Offset): Pair<List<Target>, List<Target>>

    /** Call before every change. */
    fun remember() {
        history.add(items.toList() to height)
        if (history.size > 50) history.removeAt(0)
    }

    fun undo() {
        val (last, page) = history.removeLastOrNull() ?: return
        items.clear()
        items.addAll(last)
        height = page
        selected = null
    }

    protected fun forget() = history.clear()

    fun find(id: Long?) = things.firstOrNull { it.id == id }

    fun replace(thing: Thing) {
        val i = items.indexOfFirst { it is Thing && it.id == thing.id }
        if (i >= 0) items[i] = thing
    }

    fun change(thing: Thing) { remember(); replace(settle(thing)) }
    fun delete(id: Long) { remember(); items.removeAll { it is Thing && it.id == id }; selected = null }
    fun toFront(thing: Thing) { remember(); items.remove(thing); items.add(thing) }

    /** Moves [raw] onto nearby lines of the page and the other things. True if it caught a new one. */
    fun putSnapped(raw: Thing, within: Float): Boolean {
        val others = things.filter { it.id != raw.id }
        val angle = snap(raw.angle, (-8..8).map { it * 90f }, 4f) ?: raw.angle
        val tall = art.size(raw).y / raw.scale
        val scale = snap(raw.scale, others.map { art.size(it).y / tall }, raw.scale * .04f) ?: raw.scale // as tall as another
        val t = settle(raw.copy(angle = angle, scale = scale))
        val r = art.reach(t)
        val (pageX, pageY) = pageLines(r)
        val xs = pageX + others.flatMap { o ->
            val left = o.x - art.reach(o).x
            val right = o.x + art.reach(o).x
            listOf(Target(o.x, o.x), Target(left - GAP - r.x, left), Target(right + GAP + r.x, right), Target(left + r.x, left), Target(right - r.x, right))
        }
        val ys = pageY + others.flatMap { o ->
            val top = o.y - art.reach(o).y
            val bottom = o.y + art.reach(o).y
            listOfNotNull(
                Target(o.y, o.y), Target(top + r.y, top), Target(bottom - r.y, bottom), Target(top - GAP - r.y, top), Target(bottom + GAP + r.y, bottom),
                art.baseline(o)?.let { Target(it - r.y, it) },
            )
        }
        val x = xs.minByOrNull { abs(it.middle - t.x) }?.takeIf { abs(it.middle - t.x) <= within }
        val y = ys.minByOrNull { abs(it.middle - t.y) }?.takeIf { abs(it.middle - t.y) <= within }
        val caught = (x != null && x.line != guideX) || (y != null && y.line != guideY)
        guideX = x?.line
        guideY = y?.line
        replace(settle(t.copy(x = x?.middle ?: t.x, y = y?.middle ?: t.y)))
        return caught
    }
}

/** The nearest of [targets] to [value], if it's [within] reach. */
fun snap(value: Float, targets: List<Float>, within: Float): Float? =
    targets.minByOrNull { abs(it - value) }?.takeIf { abs(it - value) <= within }

/** Turns finger positions into changes on a [board]. [toPage] turns pixels into print dots. */
class Mover(
    private val board: Board, private val toPage: (Offset) -> Offset, private val dots: () -> Float, private val within: Float,
    private val held: (Boolean) -> Unit, private val buzz: () -> Unit,
) {
    private var before: Long? = null // selected when the first finger came down
    private var under = emptyList<Thing>() // the first finger, topmost first
    private var raw: Thing? = null // where the fingers put it, before snapping

    /** True if there's something to hold. What's already selected wins, so a covered thing can be dragged. */
    fun down(at: Offset): Boolean {
        before = board.selected
        under = board.art.hits(toPage(at), board.things)
        if (under.none { it.id == before }) under.firstOrNull()?.let { board.selected = it.id }
        return under.isNotEmpty()
    }

    /** A second finger. Small things sit between the fingers rather than under them. */
    fun pinch(middle: Offset): Boolean {
        val between = board.art.hits(toPage(middle), board.things)
        if (board.find(before) != null && (under.isEmpty() || between.any { it.id == before })) board.selected = before
        else if (under.isEmpty()) board.selected = between.firstOrNull()?.id
        return board.find(board.selected) != null
    }

    /** Tapping the selected thing again picks the one below it. */
    fun tap() {
        if (under.isEmpty()) board.selected = null
        else if (before != null) under.indexOfFirst { it.id == before }.let { if (it >= 0) board.selected = under[(it + 1) % under.size].id }
    }

    fun begin() { raw = board.find(board.selected); board.remember(); board.art.rough = true; held(true) }

    fun change(pan: Offset, zoom: Float, turn: Float) {
        val r = raw ?: return
        val next = r.copy(x = r.x + pan.x * dots(), y = r.y + pan.y * dots(), scale = (r.scale * zoom).coerceIn(r.limits), angle = r.angle + turn)
        raw = next
        if (board.putSnapped(next, within * dots())) buzz()
    }

    fun end() { raw = null; board.guideX = null; board.guideY = null; board.art.rough = false; held(false) }
}

/** One finger moves the thing under it. A second finger, anywhere, resizes and turns it. */
suspend fun AwaitPointerEventScope.moveThings(on: Mover) {
    val down = awaitFirstDown()
    var holding = on.down(down.position)
    if (holding) down.consume()
    var changed = false
    var pinched = false
    var tapped = true
    try {
        while (true) {
            val event = awaitPointerEvent()
            val fingers = event.changes.filter { it.pressed }
            if (fingers.isEmpty()) break
            if (fingers.size > 1 && !pinched) {
                pinched = true
                tapped = false
                if (!changed) holding = on.pinch((fingers[0].position + fingers[1].position) / 2f)
            }
            if ((event.changes[0].position - down.position).getDistance() > viewConfiguration.touchSlop) tapped = false
            if (!holding || tapped) continue // not on anything: let the page scroll
            if (!changed) { on.begin(); changed = true }
            on.change(event.calculatePan(), event.calculateZoom(), event.calculateRotation())
            event.changes.forEach { it.consume() }
        }
    } finally {
        if (changed) on.end()
    }
    if (tapped) on.tap()
}

/** The snapping lines, and a dashed box around what's selected. Call it scaled to print dots, with [px] dots per dp. */
fun DrawScope.drawSelection(board: Board, colour: Color, px: Float, from: Offset, to: Offset) {
    board.guideX?.let { drawLine(colour, Offset(it, from.y), Offset(it, to.y), 1.5f * px) }
    board.guideY?.let { drawLine(colour, Offset(from.x, it), Offset(to.x, it), 1.5f * px) }
    val t = board.find(board.selected) ?: return
    rotate(t.angle, Offset(t.x, t.y)) {
        val s = board.art.size(t) + Offset(12f, 12f)
        drawRect(
            colour, Offset(t.x - s.x / 2, t.y - s.y / 2), Size(s.x, s.y),
            style = Outline(1.5f * px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * px, 4 * px))),
        )
    }
}

val PICTURE_STYLES = listOf(Dither.CONTRAST to "Bold", Dither.SMOOTH to "Soft", Dither.GRID to "Dotty")

/** Buttons for the selected thing, for when two fingers don't fit. */
@Composable
fun ThingButtons(board: Board, thing: Thing, changeText: (Thing) -> Unit, extra: @Composable () -> Unit = {}) {
    Text("Drag to move, use two fingers to resize and turn. Tap again to pick what's underneath.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ board.change(thing.copy(scale = (thing.scale / 1.15f).coerceIn(thing.limits))) }) { Text("Smaller") }
        OutlinedButton({ board.change(thing.copy(scale = (thing.scale * 1.15f).coerceIn(thing.limits))) }) { Text("Bigger") }
        OutlinedButton({ board.change(thing.copy(angle = (thing.angle + 15) % 360)) }) { Text("Turn") }
        if (thing.text != null) OutlinedButton({ changeText(thing) }) { Text("Change text") }
        extra()
        if (board.items.lastOrNull() != thing) OutlinedButton({ board.toFront(thing) }) { Text("To front") }
        OutlinedButton({ board.delete(thing.id) }) { Text("Delete") }
    }
    if (thing.picture != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PICTURE_STYLES.forEach { (style, label) -> FilterChip(thing.style == style, { board.change(thing.copy(style = style)) }, { Text(label) }) }
    }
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
