package home.pocketprinter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.roundToInt

private const val MAX_BANNER = 6400 // 80 cm
private const val PAPER = Protocol.WIDTH.toFloat()
private const val ROOM = 400f // space shown at both ends, enough for the biggest sticker

/** Runs sideways along the paper: x is as long as it needs to be, y goes from 0 to [PAPER]. Kept by the activity. */
class Banner(override val art: Note) : Board() {
    /** Where the paper starts and ends. */
    fun span(): ClosedFloatingPointRange<Float> {
        val all = things
        if (all.isEmpty()) return 0f..0f
        return all.minOf { it.x - art.reach(it).x } - 12..all.maxOf { it.x + art.reach(it).x } + 12
    }

    /** Nothing may stick out over the sides of the paper, so what's too tall gets smaller. */
    override fun settle(t: Thing): Thing {
        val reach = art.reach(t).y
        val most = PAPER / 2 - 2
        val s = if (reach > most) t.copy(scale = t.scale * most / reach) else t
        val r = minOf(reach, most)
        return s.copy(y = s.y.coerceIn(r, PAPER - r))
    }

    override fun pageLines(r: Offset) =
        emptyList<Target>() to listOf(Target(PAPER / 2, PAPER / 2), Target(r.y + 2, 2f), Target(PAPER - r.y - 2, PAPER - 2))

    /** Adds [t] after everything else, [tall] dots high. */
    private fun add(t: Thing, tall: Float) {
        remember()
        val sized = settle(t.copy(y = PAPER / 2, scale = (t.scale * tall / art.size(t).y.coerceAtLeast(1f)).coerceIn(t.limits)))
        val x = if (things.isEmpty()) 0f else span().endInclusive - 12 + GAP + art.reach(sized).x
        items.add(sized.copy(x = x))
        selected = t.id
    }

    /** 220 dots high, but words like "sun" with no tall letters don't get blown up to that. */
    fun addText(text: String, font: Int, outline: Boolean) {
        val t = Thing(newId(), 0f, 0f, text = text, font = font, outline = outline, wide = true)
        add(t, minOf(220f, art.size(t).y * 220 / 75))
    }
    fun addSticker(sticker: String) = add(Thing(newId(), 0f, 0f, sticker = sticker), 176f)
    fun addPicture(picture: String) = add(Thing(newId(), 0f, 0f, picture = picture), 340f)

    /** Keeps the start of the text where it is, and moves what comes after it along. */
    fun changeText(old: Thing, text: String, font: Int, outline: Boolean) {
        remember()
        val new = settle(old.copy(text = text, font = font, outline = outline))
        val before = art.reach(old).x
        val longer = 2 * (art.reach(new).x - before)
        things.filter { it.id != old.id && it.x > old.x + before }.forEach { replace(it.copy(x = it.x + longer)) }
        replace(new.copy(x = old.x + longer / 2))
    }

    fun fillPaper(t: Thing) = change(t.copy(y = PAPER / 2, scale = t.scale * 344 / (2 * art.reach(t).y)))
    fun clear() { remember(); items.clear(); selected = null }

    fun toJson(): String = JSONObject().put("items", JSONArray().also { all -> things.forEach { all.put(it.toJson()) } }).toString()

    fun load(json: String) {
        val o = JSONObject(json)
        items.clear()
        if (o.has("items")) o.getJSONArray("items").let { all -> for (i in 0 until all.length()) items.add(thingFrom(all.getJSONObject(i))) }
        else loadVersion2(o)
    }

    /** Up to version 2.2 there was one fixed text, with stickers placed from its start or end. */
    private fun loadVersion2(o: JSONObject) {
        var width = 0f
        if (o.getString("text").isNotBlank()) {
            addText(o.getString("text").trim(), o.getInt("font").coerceIn(FONTS.indices), o.getBoolean("outline"))
            things[0].let { if (o.getBoolean("big")) fillPaper(it) }
            width = art.size(things[0]).x
            replace(things[0].copy(x = width / 2))
        }
        val all = o.getJSONArray("stickers")
        for (i in 0 until all.length()) all.getJSONObject(i).let { s -> thingFrom(s).let { items.add(if (s.getBoolean("atEnd")) it.copy(x = it.x + width) else it) } }
        selected = null
        forget()
    }

    /** Turned sideways, ready to print. */
    fun picture(): Bitmap {
        val span = span()
        val start = floor(span.start) // whole dots, so pictures stay sharp
        val page = blank((span.endInclusive - start).roundToInt(), Protocol.WIDTH)
        art.draw(Canvas(page).apply { translate(-start, 0f) }, items.toList())
        return Bitmap.createBitmap(page, 0, 0, page.width, page.height, Matrix().apply { postRotate(90f) }, false)
    }
}

@Composable
fun BannerScreen(printing: Printing, note: Note, banner: Banner, back: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var closer by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf<Thing?>(null) } // id 0 is a new text
    val choosePicture = rememberPicturePicker(banner::addPicture)
    TopRow("Banner", back)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ writing = Thing(0, 0f, 0f, text = "", font = 1) }) { Text("Text") }
        Button({ picking = true }) { Text("Stickers") }
        Button(choosePicture) { Text("Picture") }
        OutlinedButton(banner::undo, enabled = banner.canUndo) { Text("Undo") }
        if (banner.items.isNotEmpty()) {
            OutlinedButton({ closer = !closer }) { Text(if (closer) "See it all" else "Closer") }
            TextButton(banner::clear) { Text("Clear") }
        }
    }
    if (banner.items.isEmpty()) Text("Add text, stickers or pictures, and they print sideways along the paper")
    else {
        val span = banner.span()
        val length = (span.endInclusive - span.start).roundToInt()
        BannerEditor(banner, closer)
        banner.find(banner.selected)?.let { t ->
            ThingButtons(banner, t, { writing = it }) { OutlinedButton({ banner.fillPaper(t) }) { Text("Fill paper") } }
        }
        if (length > MAX_BANNER) Text("That's longer than 80 cm. Try fewer words, or make things smaller")
        else PrintControls(printing, length) { banner.selected = null; printing.print(banner.picture()) }
    }
    if (picking) StickerSheet(note, { picking = false }) { banner.addSticker(it); picking = false }
    writing?.let { old ->
        TextDialog(old, { writing = null }) { text, font, outline ->
            val line = text.replace('\n', ' ')
            if (old.id == 0L) banner.addText(line, font, outline) else banner.changeText(old, line, font, outline)
            writing = null
        }
    }
}

@Composable
private fun BannerEditor(banner: Banner, closer: Boolean) {
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    val span = banner.span()
    // The zoom must never follow the size or place of a thing, or resizing one looks like resizing the whole banner.
    // It's only worked out again when something is added, removed or rewritten. Otherwise the view can grow, and scrolls.
    val content = banner.things.map { it.id to it.text }.toSet()
    var view by remember(content) { mutableStateOf(span.start - ROOM..span.endInclusive + ROOM) }
    LaunchedEffect(span, held) {
        if (!held && (span.start < view.start || span.endInclusive > view.endInclusive))
            view = minOf(view.start, span.start - 60)..maxOf(view.endInclusive, span.endInclusive + 60)
    }
    val length = view.endInclusive - view.start
    val now by rememberUpdatedState(view)
    val accent = MaterialTheme.colorScheme.primary

    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.outlineVariant)) {
        val dot = remember(closer, maxWidth, content) { if (closer) 190.dp / PAPER else maxWidth / length }
        val start = with(LocalDensity.current) { if (closer) (dot * (span.start - view.start - 30)).roundToPx() else 0 }
        val scroll = key(closer) { rememberScrollState(start) }
        Row(Modifier.horizontalScroll(scroll)) {
            Canvas(Modifier.height(dot * PAPER).width(dot * length).pointerInput(banner) {
                fun dots() = (now.endInclusive - now.start) / size.width
                val mover = Mover(
                    banner, { Offset(it.x * dots() + now.start, it.y * dots()) }, ::dots, 7.dp.toPx(), { held = it },
                    { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                )
                awaitEachGesture { moveThings(mover) }
            }) {
                val zoom = size.width / length
                withTransform({ scale(zoom, zoom, Offset.Zero); translate(-view.start, 0f) }) {
                    drawRect(Color.White, Offset(span.start, 0f), Size(span.endInclusive - span.start, PAPER))
                    banner.art.draw(drawContext.canvas.nativeCanvas, banner.items)
                    drawSelection(banner, accent, 1.dp.toPx() / zoom, Offset(view.start, 0f), Offset(view.endInclusive, PAPER))
                }
            }
        }
    }
}
