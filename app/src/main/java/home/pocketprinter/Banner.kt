package home.pocketprinter

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.roundToInt

/** Runs sideways along the paper: x is as long as it needs to be, y goes from 0 to [PAPER]. Kept by the activity. */
class Banner(override val art: Note) : Board() {
    override val sideways = true
    override val longest = 80 * CM

    /** Nothing may stick out over the sides of the paper, so what's too tall gets smaller. */
    override fun settle(t: Thing): Thing {
        val reach = art.reach(t).y
        val most = PAPER / 2 - 2
        val s = if (reach > most) t.copy(scale = t.scale * most / reach) else t
        val r = minOf(reach, most)
        return s.copy(y = s.y.coerceIn(r, PAPER - r))
    }

    override fun pageLines(r: Offset) =
        cut?.let { listOf(Target((it.first + it.last) / 2f, (it.first + it.last) / 2f), Target(it.first + r.x + 2, it.first.toFloat()), Target(it.last - r.x - 2, it.last.toFloat())) }.orEmpty() to
            listOf(Target(PAPER / 2, PAPER / 2), Target(r.y + 2, 2f), Target(PAPER - r.y - 2, PAPER - 2))

    /** Adds [t] after everything else, [tall] dots high. */
    private fun add(t: Thing, tall: Float) {
        remember()
        val sized = settle(t.copy(y = PAPER / 2, scale = (t.scale * tall / art.size(t).y.coerceAtLeast(1f)).coerceIn(t.limits)))
        val x = if (things.isEmpty()) 12 + art.reach(sized).x else contents().endInclusive - 12 + GAP + art.reach(sized).x
        items.add(sized.copy(x = x))
        selected = t.id
    }

    /** 220 dots high, but words like "sun" with no tall letters don't get blown up to that. */
    override fun addText(text: String, font: Int) {
        val t = Thing(newId(), 0f, 0f, text = text, font = font, wide = true)
        add(t, minOf(220f, art.size(t).y * 220 / 75))
    }
    override fun addSticker(sticker: String) = add(Thing(newId(), 0f, 0f, sticker = sticker), 176f)
    override fun addPicture(picture: String) = add(Thing(newId(), 0f, 0f, picture = picture), 340f)

    /** Keeps the start of the text where it is, and moves what comes after it along. */
    override fun rewrite(old: Thing, text: String, font: Int, outline: Boolean) {
        remember()
        val new = settle(old.copy(text = text, font = font, outline = outline))
        val before = art.reach(old).x
        val longer = 2 * (art.reach(new).x - before)
        things.filter { it.id != old.id && it.x > old.x + before }.forEach { replace(it.copy(x = it.x + longer)) }
        replace(new.copy(x = old.x + longer / 2))
    }

    fun toJson(): String = JSONObject().put("items", JSONArray().also { all -> things.forEach { all.put(it.toJson()) } }).putCut(cut).toString()

    fun load(json: String) {
        val o = JSONObject(json)
        items.clear()
        if (o.has("items")) o.getJSONArray("items").let { all -> for (i in 0 until all.length()) items.add(thingFrom(all.getJSONObject(i))) }
        else loadVersion2(o)
        cut = o.cut()
    }

    /** Up to version 2.2 there was one fixed text, with stickers placed from its start or end. */
    private fun loadVersion2(o: JSONObject) {
        var width = 0f
        if (o.getString("text").isNotBlank()) {
            addText(o.getString("text").trim(), o.getInt("font").coerceIn(FONTS.indices))
            replace(things[0].copy(outline = o.getBoolean("outline")))
            things[0].let { if (o.getBoolean("big")) fillPaper(it) }
            width = art.size(things[0]).x
            replace(things[0].copy(x = width / 2))
        }
        val all = o.getJSONArray("stickers")
        for (i in 0 until all.length()) all.getJSONObject(i).let { s -> thingFrom(s).let { items.add(if (s.getBoolean("atEnd")) it.copy(x = it.x + width) else it) } }
        selected = null
        forget()
    }

    override fun picture(): Bitmap? {
        if (things.isEmpty()) return null
        val ends = ends()
        val start = floor(ends.start) // whole dots, so pictures stay sharp
        val page = blank((ends.endInclusive - start).roundToInt().coerceAtLeast(1), Protocol.WIDTH)
        art.draw(Canvas(page).apply { translate(-start, 0f) }, items.toList())
        return page
    }
}

/** The way a banner goes through the printer. */
fun Bitmap.turned(): Bitmap = Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(90f) }, false)

/** Upright, or sideways on the full screen. */
@Composable
fun BannerScreen(printing: Printing, banner: Banner, back: () -> Unit) {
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
    Editor(
        printing, banner, "Tap Text, Sticker or Picture to start your banner", listOf("Clear the banner" to banner::clear), back,
        full, { full = it; settings.edit { putBoolean("bannerFull", it) } },
    )
}
