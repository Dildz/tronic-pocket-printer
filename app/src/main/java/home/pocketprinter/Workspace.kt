package home.pocketprinter

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import java.text.DecimalFormat
import kotlin.math.*

enum class Pen(val label: String, val width: Float) { THIN("Thin", 4f), MEDIUM("Medium", 9f), THICK("Thick", 18f), ERASER("Eraser", 34f) }

/** What a finger came down on. */
enum class Part { DELETE, TURN, CUT, THING, EMPTY, PEN }

fun cm(dots: Int): String = DecimalFormat("0.#").format(dots / CM.toFloat()) + " cm"

/**
 * The view on a [board], and what fingers do there. The view only changes when the person moves it: if it followed
 * the size of things, resizing a sticker would look like resizing the paper.
 */
class Workspace(val board: Board, private val dp: Float, private val buzz: () -> Unit) {
    private var size = Size.Zero
    private var usual = 1f // zoom
    var zoom by mutableFloatStateOf(1f); private set // pixels per dot
    var corner by mutableStateOf(Offset.Zero); private set // the dot at the top left
    var pen by mutableStateOf<Pen?>(null)
    val line = mutableStateListOf<Offset>() // being drawn
    var askLength by mutableStateOf(false)

    fun toScreen(dot: Offset) = (dot - corner) * zoom
    private fun toPage(p: Offset) = corner + p / zoom

    fun resize(new: Size) {
        if (new == size || new.isEmpty()) return
        val middle = if (size.isEmpty()) null else toPage(size.center)
        size = new
        // Some space beside the paper, to have a place to drag the view
        usual = if (board.sideways) minOf(new.height * .86f, 300 * dp) / PAPER else minOf(new.width * .94f, 460 * dp) / PAPER
        zoom = usual
        corner = middle?.let { it - size.center / zoom } ?: start()
        keepNear()
    }

    private fun shown() = board.along(Offset(size.width, size.height)) / zoom

    private fun start(): Offset {
        val c = board.contents()
        val spare = shown() - (c.endInclusive - c.start)
        return if (board.sideways) Offset(c.start - if (spare > 80) spare / 2 else 40f, 0f) else Offset(0f, -12f)
    }

    /** The paper can't get lost out of view. */
    private fun keepNear() {
        val c = board.contents()
        val from = if (board.sideways) c.start - shown() * .7f else -12f
        val to = maxOf(from, c.endInclusive - shown() * .3f)
        fun across(at: Float, room: Float) = if (room >= PAPER) (PAPER - room) / 2 else at.coerceIn(0f, PAPER - room)
        corner = if (board.sideways) Offset(corner.x.coerceIn(from, to), across(corner.y, size.height / zoom))
        else Offset(across(corner.x, size.width / zoom), corner.y.coerceIn(from, to))
    }

    fun scroll(pan: Offset, by: Float, around: Offset) {
        val held = toPage(around - pan)
        zoom = (zoom * by).coerceIn(usual * .3f, usual * 4)
        corner = held - around / zoom
        keepNear()
    }

    fun show(t: Thing) {
        val at = board.along(Offset(t.x, t.y))
        val r = board.along(board.art.reach(t))
        val from = board.along(corner)
        val to = when { at - r < from -> at - r - 40; at + r > from + shown() -> at + r + 40 - shown(); else -> return }
        corner = if (board.sideways) Offset(to, corner.y) else Offset(corner.x, to)
    }

    /** Where the handle at a corner of [t] is: 1, 1 for bottom right. Kept in view, and never so close that it covers the thing. */
    fun handle(t: Thing, sx: Int, sy: Int): Offset {
        val half = board.art.size(t) / 2f * zoom
        val x = sx * maxOf(half.x + 8 * dp, 27 * dp)
        val y = sy * maxOf(half.y + 8 * dp, 27 * dp)
        val a = Math.toRadians(t.angle.toDouble())
        val p = toScreen(Offset(t.x, t.y)) + Offset((x * cos(a) - y * sin(a)).toFloat(), (x * sin(a) + y * cos(a)).toFloat())
        val edge = 17 * dp
        return Offset(p.x.coerceIn(edge, size.width - edge), p.y.coerceIn(edge, size.height - edge))
    }

    /** The label just past the cut line, clear of the handles of what ends there. */
    fun tag(): Rect {
        val end = toScreen(board.ends().endInclusive.let { if (board.sideways) Offset(it, PAPER) else Offset(PAPER, it) })
        val at = if (!board.sideways) Offset(minOf(end.x, size.width) - 46 * dp, end.y + 35 * dp)
        else Offset(if (end.x < size.width) minOf(end.x + 62 * dp, size.width - 44 * dp) else end.x + 62 * dp, minOf(end.y, size.height - 17 * dp))
        return Rect(at - Offset(42 * dp, 15 * dp), Size(84 * dp, 30 * dp))
    }

    private var before: Long? = null // selected when the first finger came down
    private var under = emptyList<Thing>() // the first finger, topmost first
    private var raw: Thing? = null // where the fingers put it, before snapping
    private var changed = false
    private var from = Offset.Zero
    private var end = 0f // the cut line when the first finger came down

    fun down(at: Offset): Part {
        from = at
        end = board.ends().endInclusive
        changed = false
        before = board.selected
        under = emptyList()
        if (pen != null) { line.add(limit(toPage(at))); return Part.PEN }
        board.find(before)?.let { t ->
            if ((handle(t, 1, 1) - at).getDistance() < 24 * dp) return Part.TURN
            if ((handle(t, -1, -1) - at).getDistance() < 24 * dp) return Part.DELETE
        }
        if (board.items.isNotEmpty() && tag().inflate(6 * dp).contains(at)) return Part.CUT
        under = board.art.hits(toPage(at), board.things)
        // What's already selected wins, so a covered thing can be dragged
        if (under.none { it.id == before }) under.firstOrNull()?.let { board.selected = it.id }
        return if (under.isEmpty()) Part.EMPTY else Part.THING
    }

    /** A second finger. Small things sit between the fingers rather than under them. */
    fun pinch(middle: Offset, first: Part): Part {
        if (first == Part.PEN) { line.clear(); return Part.EMPTY }
        if (first == Part.TURN || first == Part.DELETE) return Part.THING
        val between = board.art.hits(toPage(middle), board.things)
        if (board.find(before) != null && between.any { it.id == before }) board.selected = before
        else if (under.isEmpty()) board.selected = between.firstOrNull()?.id ?: return Part.EMPTY
        return Part.THING
    }

    fun tap(part: Part) {
        when (part) {
            Part.DELETE -> board.selected?.let(board::delete)
            Part.CUT -> askLength = true
            // Tapping the selected thing again picks the one below it
            Part.THING -> if (before != null) under.indexOfFirst { it.id == before }.let { if (it >= 0) board.selected = under[(it + 1) % under.size].id }
            Part.EMPTY -> board.selected = null
            else -> {}
        }
    }

    private fun begin() {
        if (changed) return
        changed = true
        board.remember()
        raw = board.find(board.selected)
        board.art.rough = true
    }

    fun move(pan: Offset, by: Float, turn: Float) {
        begin()
        val r = raw ?: return
        val next = r.copy(x = r.x + pan.x / zoom, y = r.y + pan.y / zoom, scale = (r.scale * by).coerceIn(r.limits), angle = r.angle + turn)
        raw = next
        if (board.putSnapped(next, 7 * dp / zoom)) buzz()
    }

    /** The corner handle, pulled to [at]: resizes and turns around the middle. */
    fun turn(at: Offset) {
        begin()
        val r = raw ?: return
        val middle = toScreen(Offset(r.x, r.y))
        val a = from - middle
        val b = at - middle
        val by = b.getDistance() / a.getDistance().coerceAtLeast(24 * dp)
        val angle = Math.toDegrees((atan2(b.y, b.x) - atan2(a.y, a.x)).toDouble()).toFloat()
        board.putSnapped(r.copy(scale = (r.scale * by).coerceIn(r.limits), angle = (r.angle + angle + 540).mod(360f) - 180), 0f, move = false)
    }

    /** The cut line, in whole centimetres. Back where the contents end, it follows them again. */
    fun pullCut(at: Offset) {
        begin()
        val to = end + board.along(at - from) / zoom
        val c = board.contents()
        if (abs(to - c.endInclusive) < 12 * dp / zoom) { if (board.cut != null) buzz(); board.cut = null }
        else board.setLength(((to - board.ends().start) / CM).roundToInt() * CM)
    }

    private fun limit(p: Offset) = if (board.sideways) p else Offset(p.x, p.y.coerceIn(0f, board.longest.toFloat()))
    fun draw(points: List<Offset>) { points.forEach { line.add(limit(toPage(it))) } }

    fun up() {
        val p = pen
        if (line.isNotEmpty() && p != null) {
            board.remember()
            board.items.add(Stroke(line.toList(), p.width, p == Pen.ERASER))
        }
        line.clear()
        raw = null
        board.guideX = null
        board.guideY = null
        board.art.rough = false
    }
}

private suspend fun AwaitPointerEventScope.follow(w: Workspace) {
    val down = awaitFirstDown()
    down.consume()
    var part = w.down(down.position)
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
                part = w.pinch((fingers[0].position + fingers[1].position) / 2f, part)
            }
            val first = fingers[0]
            if ((first.position - down.position).getDistance() > viewConfiguration.touchSlop) tapped = false
            if (part == Part.PEN) w.draw(first.historical.map { it.position } + first.position)
            else if (!tapped) when (part) {
                Part.THING -> w.move(event.calculatePan(), event.calculateZoom(), event.calculateRotation())
                Part.TURN -> w.turn(first.position)
                Part.CUT -> w.pullCut(first.position)
                Part.EMPTY -> w.scroll(event.calculatePan(), event.calculateZoom(), event.calculateCentroid())
                else -> {}
            }
            event.changes.forEach { it.consume() }
        }
    } finally {
        w.up()
    }
    if (tapped) w.tap(part)
}

@Composable
fun rememberWorkspace(board: Board): Workspace {
    val haptics = LocalHapticFeedback.current
    val dp = LocalDensity.current.density
    return remember(board) { Workspace(board, dp) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
}

@Composable
fun WorkspaceView(w: Workspace, hint: String, modifier: Modifier) {
    val board = w.board
    val colours = MaterialTheme.colorScheme
    val content = board.things.map { it.id to it.text }.toSet()
    LaunchedEffect(content) { board.find(board.selected)?.let(w::show) } // just added
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().clipToBounds().onSizeChanged { w.resize(it.toSize()) }.pointerInput(w) { awaitEachGesture { follow(w) } }) {
            drawRect(colours.outlineVariant)
            val px = 1.dp.toPx()
            val seen = Rect(w.corner, size / w.zoom)
            val ends = board.ends()
            withTransform({ scale(w.zoom, w.zoom, Offset.Zero); translate(-w.corner.x, -w.corner.y) }) {
                // The paper goes on past both ends, like on the roll
                if (board.sideways) drawRect(Color.White, Offset(seen.left, 0f), Size(seen.width, PAPER))
                else drawRect(Color.White, Offset.Zero, Size(PAPER, maxOf(0f, seen.bottom)))
                board.art.draw(drawContext.canvas.nativeCanvas, board.items)
                w.pen?.let { if (w.line.isNotEmpty()) board.art.drawStroke(drawContext.canvas.nativeCanvas, w.line, it.width, it == Pen.ERASER) }
                val thin = 1.5f * px / w.zoom
                board.guideX?.let { drawLine(colours.primary, Offset(it, seen.top), Offset(it, seen.bottom), thin) }
                board.guideY?.let { drawLine(colours.primary, Offset(seen.left, it), Offset(seen.right, it), thin) }
            }
            if (board.items.isNotEmpty()) {
                val dashes = PathEffect.dashPathEffect(floatArrayOf(7 * px, 6 * px))
                for (at in listOf(ends.start, ends.endInclusive)) {
                    if (at <= 0f && !board.sideways) continue // the top of the paper
                    val a = w.toScreen(if (board.sideways) Offset(at, 0f) else Offset(0f, at))
                    val b = w.toScreen(if (board.sideways) Offset(at, PAPER) else Offset(PAPER, at))
                    drawLine(Color.Gray, a, b, 1.5f * px, pathEffect = dashes)
                }
                val tag = w.tag()
                val bad = board.sticksOut()
                drawRoundRect(if (bad) colours.error else colours.primary, tag.topLeft, tag.size, CornerRadius(15 * px))
                val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * px; textAlign = Paint.Align.CENTER; color = (if (bad) colours.onError else colours.onPrimary).toArgb(); isFakeBoldText = true }
                drawContext.canvas.nativeCanvas.drawText("✂\uFE0E " + cm(board.length()), tag.center.x, tag.center.y + 5 * px, words)
            }
            board.find(board.selected)?.let { drawSelected(w, it, colours.primary, colours.onPrimary, px) }
        }
        if (board.items.isEmpty() && w.line.isEmpty()) Text(hint, Modifier.align(Alignment.Center).padding(40.dp), Color.Gray, textAlign = TextAlign.Center)
    }
}

private fun DrawScope.drawSelected(w: Workspace, t: Thing, colour: Color, on: Color, px: Float) {
    val middle = w.toScreen(Offset(t.x, t.y))
    val box = w.board.art.size(t) * w.zoom + Offset(16 * px, 16 * px)
    val reach = w.board.art.reach(t) * w.zoom
    rotate(t.angle, middle) {
        drawRect(colour, middle - box / 2f, Size(box.x, box.y), style = Outline(1.5f * px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * px, 4 * px))))
    }
    if (!Rect(middle - reach, middle + reach).overlaps(Rect(Offset.Zero, size))) return
    val x = w.handle(t, -1, -1)
    val o = w.handle(t, 1, 1)
    for (c in listOf(x, o)) { drawCircle(on, 15 * px, c); drawCircle(colour, 13.5f * px, c) }
    val a = 4.5f * px
    drawLine(on, x - Offset(a, a), x + Offset(a, a), 2.2f * px, StrokeCap.Round)
    drawLine(on, x + Offset(a, -a), x + Offset(-a, a), 2.2f * px, StrokeCap.Round)
    // A double arrow, pointing out from the middle
    rotate(t.angle, o) {
        drawLine(on, o - Offset(a, a), o + Offset(a, a), 2.2f * px, StrokeCap.Round)
        for (s in listOf(1f, -1f)) {
            val tip = o + Offset(a, a) * s
            drawLine(on, tip, tip - Offset(5 * px * s, 0f), 2.2f * px, StrokeCap.Round)
            drawLine(on, tip, tip - Offset(0f, 5 * px * s), 2.2f * px, StrokeCap.Round)
        }
    }
}
