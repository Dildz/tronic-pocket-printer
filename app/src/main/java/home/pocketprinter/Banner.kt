package home.pocketprinter

import android.graphics.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as Ink
import androidx.compose.ui.graphics.drawscope.Stroke as Outline

private const val MAX_BANNER = 6400 // 80 cm
private const val PAPER = Protocol.WIDTH.toFloat()
private const val GAP = 16f

/** A sticker whose x counts from the start or the end of the text, so it stays put when the text changes. */
data class Pinned(val thing: Thing, val atEnd: Boolean)

/** The words, starting at x = 0 and centred across the paper. */
class Words(val text: String, font: Int, outline: Boolean, big: Boolean) {
    private val tall = if (big) 344f else 220f
    private val box = Rect()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(FONTS[font].second, Typeface.NORMAL)
        textSize = 100f
        strokeJoin = Paint.Join.ROUND
        getTextBounds(text, 0, text.length, box)
        // Fill the height, but don't blow up a word like "sun" that has no tall letters
        textSize = 100 * minOf(tall / box.height().coerceAtLeast(1), tall / 75)
        if (outline) { style = Paint.Style.STROKE; strokeWidth = 6f }
        else if (font >= 2) { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 5f } // thin fonts
        getTextBounds(text, 0, text.length, box)
    }
    val baseline = PAPER / 2 - box.exactCenterY()
    val width = box.width().toFloat()
    val top = if (text.isEmpty()) (PAPER - tall) / 2 else baseline + box.top
    val bottom = if (text.isEmpty()) (PAPER + tall) / 2 else baseline + box.bottom
    fun draw(c: Canvas) = c.drawText(text, -box.left.toFloat(), baseline, paint)
}

/** Kept by the activity, so going Home and back keeps it. Everything is in print dots. */
class Banner(private val art: Note) {
    var text by mutableStateOf("")
    var font by mutableIntStateOf(1)
    var outline by mutableStateOf(false)
    var big by mutableStateOf(false) // small uses about a third less paper
    val stickers = mutableStateListOf<Pinned>()
    var selected by mutableStateOf<Long?>(null)
    var guideX by mutableStateOf<Float?>(null); private set
    var guideY by mutableStateOf<Float?>(null); private set

    fun toJson(): String = JSONObject().put("text", text).put("font", font).put("outline", outline).put("big", big)
        .put("stickers", JSONArray().also { all -> stickers.forEach { all.put(it.thing.toJson().put("atEnd", it.atEnd)) } }).toString()

    fun load(json: String) {
        val o = JSONObject(json)
        text = o.getString("text"); font = o.getInt("font").coerceIn(FONTS.indices); outline = o.getBoolean("outline"); big = o.getBoolean("big")
        val all = o.getJSONArray("stickers")
        stickers.clear()
        for (i in 0 until all.length()) all.getJSONObject(i).let { stickers.add(Pinned(thingFrom(it), it.getBoolean("atEnd"))) }
    }

    fun clear() { text = ""; stickers.clear(); selected = null }

    val words by derivedStateOf { Words(text.trim(), font, outline, big) }
    val empty get() = words.text.isEmpty() && stickers.isEmpty()

    fun placed(): List<Thing> = stickers.map { if (it.atEnd) it.thing.copy(x = it.thing.x + words.width) else it.thing }
    fun selectedThing() = placed().firstOrNull { it.id == selected }

    /** Where the paper starts and ends. */
    fun span(): ClosedFloatingPointRange<Float> {
        val all = placed()
        val from = all.minOfOrNull { it.x - art.reach(it).x } ?: 0f
        val to = all.maxOfOrNull { it.x + art.reach(it).x } ?: 0f
        return if (words.text.isEmpty() && all.isNotEmpty()) from - 12..to + 12 else minOf(from, 0f) - 12..maxOf(to, words.width) + 12
    }

    fun add(sticker: String) {
        val new = Thing(newId(), 0f, PAPER / 2, sticker = sticker)
        val sized = new.copy(scale = ((words.bottom - words.top) * .8f / (2 * art.reach(new).y)).coerceIn(new.limits))
        val end = if (empty) 0f else span().endInclusive - 12 + GAP
        stickers.add(Pinned(sized, true))
        put(sized.copy(x = end + art.reach(sized).x))
        selected = new.id
    }

    /** Saves [t], given with its x from the start of the text, and keeps it on the paper. */
    fun put(t: Thing) {
        val i = stickers.indexOfFirst { it.thing.id == t.id }
        if (i < 0) return
        val reach = art.reach(t).y
        val y = if (2 * reach >= PAPER) PAPER / 2 else t.y.coerceIn(reach, PAPER - reach)
        val atEnd = t.x > words.width / 2
        stickers[i] = Pinned(t.copy(x = if (atEnd) t.x - words.width else t.x, y = y), atEnd)
    }

    fun delete(id: Long) { stickers.removeAll { it.thing.id == id }; selected = null }

    /** Moves [raw] onto nearby lines of the text, the paper and the other stickers. True if a new line was caught. */
    fun putSnapped(raw: Thing, within: Float): Boolean {
        val w = words
        val angle = snap(raw.angle, (-8..8).map { it * 90f }, 5f) ?: raw.angle
        val same = (w.bottom - w.top) / (art.size(raw).y / raw.scale) // as tall as the text
        val t = raw.copy(angle = angle, scale = snap(raw.scale, listOf(same), same * .05f)?.coerceIn(raw.limits) ?: raw.scale)
        val r = art.reach(t)
        // Each target is where the middle has to go, with the line to show for it
        val xs = buildList {
            if (w.text.isNotEmpty()) { add(-GAP - r.x to 0f); add(w.width + GAP + r.x to w.width); add(w.width / 2 to w.width / 2) }
            for (o in placed()) if (o.id != t.id) {
                val or = art.reach(o).x
                add(o.x - or - GAP - r.x to o.x - or); add(o.x + or + GAP + r.x to o.x + or); add(o.x to o.x)
            }
        }
        val ys = listOf(
            PAPER / 2 to PAPER / 2, w.top + r.y to w.top, w.bottom - r.y to w.bottom, w.baseline - r.y to w.baseline,
            r.y + 2 to 2f, PAPER - r.y - 2 to PAPER - 2,
        )
        val x = snap(t.x, xs.map { it.first }, within)
        val y = snap(t.y, ys.map { it.first }, within)
        val lineX = xs.firstOrNull { it.first == x }?.second
        val lineY = ys.firstOrNull { it.first == y }?.second
        val caught = (lineX != null && lineX != guideX) || (lineY != null && lineY != guideY)
        guideX = lineX
        guideY = lineY
        put(t.copy(x = x ?: t.x, y = y ?: t.y))
        return caught
    }

    fun clearGuides() { guideX = null; guideY = null }

    fun draw(c: Canvas) { words.draw(c); art.draw(c, placed()) }

    /** Turned sideways, ready to print. */
    fun picture(): Bitmap {
        val span = span()
        val page = blank((span.endInclusive - span.start).roundToInt(), Protocol.WIDTH)
        draw(Canvas(page).apply { translate(-span.start, 0f) })
        return Bitmap.createBitmap(page, 0, 0, page.width, page.height, Matrix().apply { postRotate(90f) }, false)
    }
}

@Composable
fun BannerScreen(printing: Printing, note: Note, banner: Banner, back: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var closer by remember { mutableStateOf(false) }
    TopRow("Banner", back)
    OutlinedTextField(banner.text, { if (it.length <= 60) banner.text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("What should it say?") })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FONTS.forEachIndexed { i, (label, _) -> FilterChip(banner.font == i, { banner.font = i }, { Text(label) }) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!banner.big, { banner.big = false }, { Text("Small") })
        FilterChip(banner.big, { banner.big = true }, { Text("Big") })
        FilterChip(banner.outline, { banner.outline = !banner.outline }, { Text("Colour in") })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ picking = true }) { Text("Add sticker") }
        if (!banner.empty) {
            OutlinedButton({ closer = !closer }) { Text(if (closer) "See it all" else "Closer") }
            TextButton(banner::clear) { Text("Clear") }
        }
    }
    if (banner.empty) Text("Type something and it will print sideways along the paper")
    else {
        val span = banner.span()
        val length = (span.endInclusive - span.start).roundToInt()
        BannerEditor(banner, note, closer)
        banner.selectedThing()?.let { t -> ThingButtons(t, banner::put, { banner.delete(t.id) }) }
        if (length > MAX_BANNER) Text("That's longer than 80 cm. Try fewer words, or Small")
        else PrintControls(printing, length) { banner.selected = null; printing.print(banner.picture()) }
    }
    if (picking) StickerSheet(note, { picking = false }) { banner.add(it); picking = false }
}

@Composable
private fun BannerEditor(banner: Banner, note: Note, closer: Boolean) {
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    val span = banner.span()
    /** What has to be in view: the paper, and [spare] times the room to put the widest sticker at either end. */
    fun around(spare: Float): ClosedFloatingPointRange<Float> {
        val room = (banner.placed().maxOfOrNull { 2 * note.reach(it).x + 2 * GAP } ?: 50f) * spare
        val from = minOf(span.start - 50 * (spare - 1), -room)
        val to = maxOf(span.endInclusive + 50 * (spare - 1), banner.words.width + room)
        val extra = maxOf(0f, 700 * spare - (to - from)) / 2 // don't zoom right in on one small sticker
        return if (spare > 1) from - extra..to + extra else from..to
    }
    // Stays put while stickers are moved and resized, or the whole banner would seem to change size with them
    var view by remember(banner.words, banner.stickers.size) { mutableStateOf(around(1.3f)) }
    val needed = around(1f)
    LaunchedEffect(needed, held) {
        if (!held && (needed.start < view.start || needed.endInclusive > view.endInclusive)) view = around(1.3f)
    }
    val length = view.endInclusive - view.start
    val now by rememberUpdatedState(view)
    val accent = MaterialTheme.colorScheme.primary
    val shape = Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.outlineVariant)
    val size = if (closer) Modifier.height(190.dp).width((length * 190 / PAPER).dp) else Modifier.fillMaxWidth().aspectRatio(length / PAPER)

    Row(if (closer) shape.horizontalScroll(rememberScrollState()) else shape) {
        Canvas(size.pointerInput(banner) {
            var raw: Thing? = null
            fun dots() = (now.endInclusive - now.start) / this.size.width
            val movable = object : Movable {
                override fun grab(at: Offset): Boolean {
                    val hit = note.hit(Offset(at.x * dots() + now.start, at.y * dots()), banner.placed()) ?: return false
                    banner.selected = hit.id
                    return true
                }
                override fun hasSelection() = banner.selectedThing() != null
                override fun deselect() { banner.selected = null }
                override fun begin() { held = true; raw = banner.selectedThing() }
                override fun change(pan: Offset, zoom: Float, turn: Float) {
                    val r = raw ?: return
                    val next = r.copy(
                        x = (r.x + pan.x * dots()).coerceIn(now), y = (r.y + pan.y * dots()).coerceIn(0f, PAPER),
                        scale = (r.scale * zoom).coerceIn(r.limits), angle = r.angle + turn,
                    )
                    raw = next
                    if (banner.putSnapped(next, maxOf(8f, 7.dp.toPx() * dots()))) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                override fun end() { held = false; raw = null; banner.clearGuides() }
            }
            awaitEachGesture { moveThings(movable) }
        }) {
            val zoom = this.size.width / length
            withTransform({ scale(zoom, zoom, Offset.Zero); translate(-view.start, 0f) }) {
                drawRect(Ink.White, Offset(span.start, 0f), Size(span.endInclusive - span.start, PAPER))
                banner.draw(drawContext.canvas.nativeCanvas)
                val line = 1.5.dp.toPx() / zoom
                banner.guideX?.let { drawLine(accent, Offset(it, 0f), Offset(it, PAPER), line) }
                banner.guideY?.let { drawLine(accent, Offset(view.start, it), Offset(view.endInclusive, it), line) }
                banner.selectedThing()?.let { t ->
                    rotate(t.angle, Offset(t.x, t.y)) {
                        val s = note.size(t) + Offset(12f, 12f)
                        val dash = 5.dp.toPx() / zoom
                        drawRect(accent, Offset(t.x - s.x / 2, t.y - s.y / 2), Size(s.x, s.y), style = Outline(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))))
                    }
                }
            }
        }
    }
}
