package home.pocketprinter

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.core.content.edit
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val MAX_BANNER = 6400 // 80 cm
private const val PAPER = Protocol.WIDTH.toFloat()
private const val CM = 80 // dots
private const val NEW_LENGTH = 10 * CM
private const val ROOM = 400f // space shown at both ends, enough for the biggest sticker

/** The next whole centimetre up or down from [dots]. */
fun stepLength(dots: Int, up: Boolean): Int = ((if (up) dots / CM + 1 else (dots + CM - 1) / CM - 1) * CM).coerceIn(2 * CM, MAX_BANNER)

/** Runs sideways along the paper: x is as long as it needs to be, y goes from 0 to [PAPER]. Kept by the activity. */
class Banner(override val art: Note) : Board() {
    // [height] is the length of the page, which starts at 0. A height of 0 means the page fits its contents.
    init { height = NEW_LENGTH }
    val fits get() = height == 0
    /** Goes up when the page is laid out afresh, so the view can go back to its start. */
    var laidOut by mutableIntStateOf(0); private set

    /** Where the paper starts and ends. */
    fun page() = if (fits) span() else 0f..height.toFloat()
    /** Part of something is off the page, so it won't be printed. */
    fun sticksOut() = !fits && things.isNotEmpty() && span().let { it.start + 12 < -1 || it.endInclusive - 12 > height + 1 }

    fun changeLength(up: Boolean) { remember(); height = stepLength(height, up) }
    fun trim() { remember(); toStart(); height = ceil(span().endInclusive).toInt() }
    fun fitContents(on: Boolean) { remember(); if (on) { height = 0; laidOut++ } else setLength() }

    private fun toStart() {
        val by = span().start
        things.forEach { replace(it.copy(x = it.x - by)) }
        laidOut++
    }

    /** A set length: the usual one, or more if the contents need it. */
    private fun setLength() { toStart(); height = maxOf(NEW_LENGTH, ceil(span().endInclusive / CM).toInt() * CM) }

    /** From the first thing to the last, with a little space around them. */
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
        (if (fits) emptyList() else listOf(Target(height / 2f, height / 2f), Target(r.x + 2, 0f), Target(height - r.x - 2, height.toFloat()))) to
            listOf(Target(PAPER / 2, PAPER / 2), Target(r.y + 2, 2f), Target(PAPER - r.y - 2, PAPER - 2))

    /** Adds [t] after everything else, [tall] dots high. */
    private fun add(t: Thing, tall: Float) {
        remember()
        val sized = settle(t.copy(y = PAPER / 2, scale = (t.scale * tall / art.size(t).y.coerceAtLeast(1f)).coerceIn(t.limits)))
        val x = if (things.isEmpty()) 12 + art.reach(sized).x else span().endInclusive - 12 + GAP + art.reach(sized).x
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

    fun toJson(): String = JSONObject().put("length", height).put("items", JSONArray().also { all -> things.forEach { all.put(it.toJson()) } }).toString()

    fun load(json: String) {
        val o = JSONObject(json)
        items.clear()
        if (o.has("items")) o.getJSONArray("items").let { all -> for (i in 0 until all.length()) items.add(thingFrom(all.getJSONObject(i))) }
        else loadVersion2(o)
        if (o.has("length")) height = o.getInt("length").coerceIn(0, MAX_BANNER) else setLength() // up to version 3.2 it always fitted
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
        val span = page()
        val start = floor(span.start) // whole dots, so pictures stay sharp
        val page = blank((span.endInclusive - start).roundToInt(), Protocol.WIDTH)
        art.draw(Canvas(page).apply { translate(-start, 0f) }, items.toList())
        return Bitmap.createBitmap(page, 0, 0, page.width, page.height, Matrix().apply { postRotate(90f) }, false)
    }
}

/** Upright, or sideways on the full screen. The workspace never changes size while editing, only with that button. */
@Composable
fun BannerScreen(printing: Printing, note: Note, banner: Banner, back: () -> Unit) {
    val activity = LocalActivity.current
    val settings = LocalContext.current.getSharedPreferences("settings", 0)
    var full by remember { mutableStateOf(settings.getBoolean("bannerFull", false)) }
    DisposableEffect(activity, full) {
        val bars = activity?.window?.insetsController
        if (full) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            bars?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsets.Type.systemBars())
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            bars?.show(WindowInsets.Type.systemBars())
        }
    }
    var picking by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) } // the print window is open
    var writing by remember { mutableStateOf<Thing?>(null) } // id 0 is a new text
    val choosePicture = rememberPicturePicker(banner::addPicture)
    val selected = banner.find(banner.selected)

    val fullButton = @Composable {
        IconButton({ full = !full; settings.edit { putBoolean("bannerFull", full) } }) {
            Icon(painterResource(if (full) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen), if (full) "Upright" else "Full screen", Modifier.size(32.dp))
        }
    }
    val addButtons = @Composable {
        Button({ writing = Thing(0, 0f, 0f, text = "", font = 1, wide = true) }) { Text("Text") }
        Button({ picking = true }) { Text("Stickers") }
        Button(choosePicture) { Text("Picture") }
        OutlinedButton(banner::undo, enabled = banner.canUndo) { Text("Undo") }
        if (banner.items.isNotEmpty()) {
            OutlinedButton({ all = !all }) { Text(if (all) "Closer" else "See it all") }
            TextButton(banner::clear) { Text("Clear") }
        }
    }
    val thingButtons = @Composable { t: Thing ->
        ThingButtons(banner, t) { writing = it }
        OutlinedButton({ banner.fillPaper(t) }) { Text("Fill paper") }
    }
    val lengthButtons = @Composable {
        if (!banner.fits) {
            OutlinedButton({ banner.changeLength(false) }, Modifier.semantics { contentDescription = "Shorter page" }) { Text("−") }
            Text(DecimalFormat("0.#").format(banner.height / CM.toFloat()) + " cm")
            OutlinedButton({ banner.changeLength(true) }, Modifier.semantics { contentDescription = "Longer page" }) { Text("+") }
            OutlinedButton(banner::trim) { Text("Trim") }
        }
        FilterChip(banner.fits, { banner.fitContents(!banner.fits) }, { Text("Fit to contents") })
    }
    val printControls = @Composable {
        val length = banner.page().let { (it.endInclusive - it.start).roundToInt() }
        if (length > MAX_BANNER) Text("That's longer than 80 cm. Try fewer words, or make things smaller")
        if (banner.sticksOut()) Text("Something sticks out past the end, and that part won't be printed. Trim makes the page fit")
        if (length <= MAX_BANNER) PrintControls(printing, length) { printing.print(banner.picture()) }
    }
    val hint = "Add text, stickers or pictures, and they print sideways along the paper"

    // Only the camera hole: the keyboard and the bars that come with windows go over it, or the workspace would change size
    if (full) Column(Modifier.fillMaxSize().displayCutoutPadding().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(Modifier.height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            // Two separate rows: swapping the buttons inside one crashed Compose
            if (selected != null) ButtonRow(Modifier.weight(1f)) {
                Button({ banner.selected = null }) { Text("Done") }
                OutlinedButton(banner::undo, enabled = banner.canUndo) { Text("Undo") }
                thingButtons(selected)
            } else ButtonRow(Modifier.weight(1f)) {
                TextButton(back, Modifier.semantics { contentDescription = "Back" }) { Text("←", fontSize = 26.sp) }
                addButtons()
                if (banner.items.isNotEmpty()) lengthButtons()
            }
            if (selected == null && banner.items.isNotEmpty()) Button({ ready = true }) { Text("Print") }
            fullButton()
        }
        if (banner.items.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text(hint) }
        else BannerEditor(banner, all, Modifier.fillMaxSize())
    } else Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { TopRow("Banner", back); fullButton() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { addButtons() }
        if (banner.items.isEmpty()) Text(hint)
        else {
            BannerEditor(banner, all, Modifier.fillMaxWidth().height(310.dp))
            if (selected != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { thingButtons(selected) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { lengthButtons() }
            printControls()
        }
    }
    if (picking) StickerSheet(note, { picking = false }) { banner.addSticker(it); picking = false }
    if (ready) AlertDialog({ ready = false }, { TextButton({ ready = false }) { Text("Close") } }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { lengthButtons() }
            printControls()
        }
    })
    writing?.let { old ->
        TextDialog(old, { writing = null }) { text, font, outline ->
            if (old.id == 0L) banner.addText(text, font, outline) else banner.changeText(old, text, font, outline)
            writing = null
        }
    }
}

/** Scrolls sideways if the buttons don't fit. */
@Composable
private fun ButtonRow(modifier: Modifier, buttons: @Composable () -> Unit) =
    Row(modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { buttons() }

/** What part of the banner is on screen: [zoom] pixels per dot, from [left] on. */
private class Camera(val zoom: Float, left: Float) { var left by mutableFloatStateOf(left) }

/** Only the person moves the view. It must never follow the size or place of a thing, or resizing one looks like resizing the whole banner. */
@Composable
private fun BannerEditor(banner: Banner, all: Boolean, modifier: Modifier) = BoxWithConstraints(modifier) {
    val haptics = LocalHapticFeedback.current
    val accent = MaterialTheme.colorScheme.primary
    val slider = 36.dp
    val wide = constraints.maxWidth.toFloat()
    val high = constraints.maxHeight - with(LocalDensity.current) { slider.toPx() }
    val page = banner.page()
    val span = banner.span().let { minOf(it.start, page.start)..maxOf(it.endInclusive, page.endInclusive) } // things can stick out
    val content = banner.things.map { it.id to it.text }.toSet()
    val camera = remember(all, wide, high, banner.laidOut, if (all) content to banner.height else null) {
        val length = span.endInclusive - span.start
        val zoom = minOf(high / PAPER, if (all) wide / (length + 200) else Float.MAX_VALUE)
        val spare = wide / zoom - length
        Camera(zoom, span.start - if (spare > 60) spare / 2 else 30f)
    }
    val now by rememberUpdatedState(camera)
    val shown = wide / camera.zoom
    val first = span.start - ROOM
    val last = maxOf(span.endInclusive + ROOM - shown, first + 1)
    val limits by rememberUpdatedState(first..last)
    LaunchedEffect(content) { // show what was just added
        val t = banner.find(banner.selected) ?: return@LaunchedEffect
        val r = banner.art.reach(t).x
        if (t.x + r > now.left + shown) now.left = t.x + r + 60 - shown
        if (t.x - r < now.left) now.left = t.x - r - 60
    }

    Column {
        Canvas(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.outlineVariant).pointerInput(banner) {
            fun top() = (size.height - PAPER * now.zoom) / 2
            val mover = Mover(
                banner, { Offset(it.x / now.zoom + now.left, (it.y - top()) / now.zoom) }, { 1 / now.zoom }, 7.dp.toPx(),
                { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                { now.left = (now.left - it.x / now.zoom).coerceIn(limits) },
            )
            awaitEachGesture { moveThings(mover) }
        }) {
            val zoom = camera.zoom
            withTransform({ translate(0f, (size.height - PAPER * zoom) / 2); scale(zoom, zoom, Offset.Zero); translate(-camera.left, 0f) }) {
                drawRect(Color.White, Offset(page.start, 0f), Size(page.endInclusive - page.start, PAPER))
                banner.art.draw(drawContext.canvas.nativeCanvas, banner.items)
                drawSelection(banner, accent, 1.dp.toPx() / zoom, Offset(camera.left, 0f), Offset(camera.left + shown, PAPER))
            }
        }
        Slider(
            camera.left.coerceIn(first, last), { camera.left = it }, Modifier.height(slider).semantics { contentDescription = "Move along the banner" },
            valueRange = first..last,
        )
    }
    // On top, so the workspace keeps its size
    if (banner.sticksOut()) Text(
        "Sticks out past the end", Modifier.align(Alignment.TopCenter).padding(6.dp)
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.onPrimary,
    )
}
