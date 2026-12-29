package home.pocketprinter

import android.content.Context
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.core.content.edit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Everything on a note is measured in print dots, so what you see is what prints. */
sealed interface Item

class Stroke(val points: List<Offset>, val width: Float, val eraser: Boolean) : Item {
    /** Its top and bottom. */
    val ends by lazy { points.minOf { it.y } - width / 2..points.maxOf { it.y } + width / 2 }
}

/** A page from [TEMPLATES], always the first item. */
data class Frame(val template: String) : Item

/** Text, a sticker or a picture (exactly one is set), centred on x, y. [wide] text stays on one line, for banners. */
data class Thing(
    val id: Long, val x: Float, val y: Float, val scale: Float = 1f, val angle: Float = 0f,
    val text: String? = null, val font: Int = 0, val sticker: String? = null,
    val picture: String? = null, val style: Dither = Dither.CONTRAST, val outline: Boolean = false, val wide: Boolean = false,
) : Item {
    /** Smallest and biggest scale. Text stays at 22 dots or more, the smallest that printed clearly. */
    val limits get() = when { wide -> .22f..6f; text != null -> .5f..5f; picture != null -> .3f..4f; else -> .35f..2.2f }
}

val FONTS = listOf("Plain" to "sans-serif", "Bold" to "sans-serif-black", "Handwriting" to "casual", "Fancy" to "cursive")

private val GREY = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
private const val TEXT_SIZE = 44f
private const val STICKER_SIZE = 170f
private const val PICTURE_SIZE = 240f

private var lastId = 0L
fun newId() = ++lastId

class Note(private val context: Context) : Board() {
    override val art get() = this
    private val prefs = context.getSharedPreferences("settings", 0)
    val store = NoteStore(context.filesDir.resolve("notes"))
    /** The saved file this note goes to, see [MyNotesScreen]. */
    var file = prefs.getLong("note", 0L); private set
    override val sideways = false
    override val longest = 20 * CM
    /** Pictures are shown grey while they move, as working out their dots takes a moment. */
    var rough by mutableStateOf(false)
    init { if (file != 0L) store.read(file)?.let(::show) else file = System.currentTimeMillis() }

    private fun show(page: Page) {
        forget()
        items.clear()
        items.addAll(page.items)
        cut = page.cut
        selected = null
    }

    private fun switchTo(id: Long) { file = id; prefs.edit { putLong("note", id) } }

    fun page() = Page(file, items.toList(), contents().endInclusive.toInt().coerceIn(100, 2000), cut)

    fun open(id: Long) { store.write(page()); store.read(id)?.let { switchTo(id); show(it) } }

    /** Leaves this note in My notes and starts an empty one. */
    fun startNew() { store.write(page()); switchTo(System.currentTimeMillis()); show(Page(file, emptyList(), 100)) }

    fun deleteSaved(id: Long) {
        if (id == file) { switchTo(System.currentTimeMillis()); show(Page(file, emptyList(), 100)) }
        store.delete(id)
    }

    /** Puts a template on the page, behind what's there if [keep]. */
    fun use(template: String, keep: Boolean) {
        if (!keep && items.isNotEmpty()) startNew()
        remember()
        items.removeAll { it is Frame }
        items.add(0, Frame(template))
        selected = null
    }

    override fun settle(t: Thing) = t.copy(x = t.x.coerceIn(0f, PAPER), y = t.y.coerceIn(0f, longest.toFloat()))

    override fun pageLines(r: Offset) = listOf(Target(PAPER / 2, PAPER / 2), Target(r.x + 4, 4f), Target(PAPER - r.x - 4, PAPER - 4)) to
        (listOf(Target(r.y + 4, 4f)) + cut?.let { listOf(Target(it.last - r.y - 4, it.last.toFloat())) }.orEmpty())

    override fun addText(text: String, font: Int) = add(Thing(newId(), 0f, 0f, text = text, font = font))
    override fun addSticker(sticker: String) = add(Thing(newId(), 0f, 0f, sticker = sticker))
    override fun addPicture(picture: String) = add(Thing(newId(), 0f, 0f, picture = picture))
    override fun rewrite(old: Thing, text: String, font: Int, outline: Boolean) = change(old.copy(text = text, font = font, outline = outline))

    /** Goes under everything else. In a template, it starts in the template's own space and stays inside while there's room. */
    private fun add(new: Thing) {
        remember()
        val half = reach(new).y
        val template = (items.firstOrNull() as? Frame)?.let { TEMPLATES_BY_ID[it.template] }
        val bottom = items.maxOfOrNull { item ->
            when (item) {
                is Thing -> item.y + reach(item).y
                is Frame -> 0f
                is Stroke -> if (item.eraser) 0f else item.ends.endInclusive
            }
        } ?: 0f
        val under = bottom + 10 + half
        items.add(
            if (template != null && bottom == 0f) new.copy(x = template.middle.x, y = template.middle.y)
            else if (under + half <= (template?.height ?: longest)) new.copy(x = PAPER / 2, y = under)
            else new.copy(x = PAPER / 2, y = (template?.height ?: longest) / 2f)
        )
        selected = new.id
    }

    fun size(t: Thing): Offset = when {
        t.wide -> Line(t).box.let { Offset(it.width().toFloat(), it.height().toFloat()) }
        t.text != null -> layout(t).let { l -> Offset((0 until l.lineCount).maxOf { l.getLineWidth(it) } * t.scale, l.height * t.scale) }
        else -> image(t).let { b -> imageScale(t, b).let { Offset(b.width * it, b.height * it) } }
    }

    /** The line that one-line text stands on, so things can be lined up with it. */
    fun baseline(t: Thing): Float? = if (t.wide && t.angle == 0f) t.y - Line(t).box.exactCenterY() else null

    /** Half the width and height of [t] as it stands, turned. */
    fun reach(t: Thing): Offset {
        val a = Math.toRadians(t.angle.toDouble())
        val c = abs(cos(a)).toFloat()
        val s = abs(sin(a)).toFloat()
        val half = size(t) / 2f
        return Offset(half.x * c + half.y * s, half.x * s + half.y * c)
    }

    /** The things at [p], topmost first, with some room for fingers. */
    fun hits(p: Offset, things: List<Thing>): List<Thing> = things.asReversed().filter { t ->
        val a = Math.toRadians(-t.angle.toDouble())
        val dx = p.x - t.x
        val dy = p.y - t.y
        val half = size(t) / 2f
        abs(dx * cos(a) - dy * sin(a)) < half.x + 14 && abs(dx * sin(a) + dy * cos(a)) < half.y + 14
    }

    fun draw(c: Canvas, items: List<Item> = this.items) = items.forEach { item ->
        when (item) {
            is Frame -> TEMPLATES_BY_ID[item.template]?.draw?.invoke(c)
            is Stroke -> drawStroke(c, item.points, item.width, item.eraser)
            is Thing -> {
                c.save()
                c.translate(item.x, item.y)
                if (item.picture == null) c.rotate(item.angle)
                if (item.wide) Line(item).draw(c)
                else if (item.text != null) {
                    val l = layout(item)
                    c.scale(item.scale, item.scale)
                    c.translate(-l.width / 2f, -l.height / 2f)
                    l.draw(c)
                } else {
                    val key = "${item.picture} ${item.scale} ${item.angle} ${item.style}"
                    if (item.picture != null && (!rough || dots.containsKey(key))) {
                        if (dots.size > 20) dots.clear()
                        val b = dots.getOrPut(key) { pictureDots(item) }
                        c.translate((item.x - b.width / 2f).roundToInt() - item.x, (item.y - b.height / 2f).roundToInt() - item.y) // on whole dots
                        c.drawBitmap(b, 0f, 0f, null)
                    } else {
                        if (item.picture != null) c.rotate(item.angle)
                        val b = image(item)
                        val s = imageScale(item, b)
                        c.scale(s, s)
                        c.drawBitmap(b, -b.width / 2f, -b.height / 2f, if (item.picture != null) GREY else Paint(Paint.FILTER_BITMAP_FLAG))
                    }
                }
                c.restore()
            }
        }
    }

    fun drawStroke(c: Canvas, points: List<Offset>, width: Float, eraser: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            color = if (eraser) Color.WHITE else Color.BLACK
        }
        val path = Path()
        points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        if (points.size == 1) path.lineTo(points[0].x + .1f, points[0].y) // a dot
        c.drawPath(path, paint)
    }

    /** Without empty paper above and below, unless the person chose the length. */
    override fun picture(): Bitmap? {
        val chosen = cut
        val page = blank(Protocol.WIDTH, (chosen?.last ?: ceil(contents().endInclusive).toInt()).coerceAtLeast(1))
        draw(Canvas(page), items.toList())
        val used = inkedRows(page.toRows()) ?: return null
        val from = chosen?.first ?: used.first
        return Bitmap.createBitmap(page, 0, from, page.width, (chosen?.last ?: (used.last + 1)) - from)
    }

    private fun image(t: Thing) = if (t.picture != null) photo(t.picture) else bitmap(t.sticker!!)
    private fun imageScale(t: Thing, b: Bitmap) = (if (t.picture != null) PICTURE_SIZE else STICKER_SIZE) * t.scale / maxOf(b.width, b.height)

    private val dots = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    /** The picture sized and turned first and only then made into dots, so they land exactly on the printer's. */
    private fun pictureDots(t: Thing): Bitmap {
        val r = reach(t)
        val b = image(t)
        val s = imageScale(t, b)
        val out = Bitmap.createBitmap(ceil(2 * r.x).toInt().coerceAtLeast(1), ceil(2 * r.y).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        // Shrink in one good step first, as drawing it much smaller skips pixels
        val small = if (s < 1) Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true) else b
        Canvas(out).apply {
            translate(out.width / 2f, out.height / 2f)
            rotate(t.angle)
            if (s >= 1) scale(s, s)
            drawBitmap(small, -small.width / 2f, -small.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val pixels = IntArray(out.width * out.height).also { out.getPixels(it, 0, out.width, 0, 0, out.width, out.height) }
        val black = dither(IntArray(pixels.size) { if (Color.alpha(pixels[it]) < 128) 255 else light(pixels[it]) }, out.width, t.style)
        for (i in pixels.indices) pixels[i] = if (Color.alpha(pixels[i]) < 128) Color.TRANSPARENT else if (black[i]) Color.BLACK else Color.WHITE
        out.setPixels(pixels, 0, out.width, 0, 0, out.width, out.height)
        return out
    }

    /** One line of text with a tight box around the letters. */
    private class Line(private val t: Thing) {
        val box = Rect()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(FONTS[t.font].second, Typeface.NORMAL)
            textSize = 100 * t.scale
            strokeJoin = Paint.Join.ROUND
            if (t.outline) { style = Paint.Style.STROKE; strokeWidth = 6f }
            else if (t.font >= 2) { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 5f * minOf(1f, t.scale / 2) } // thin fonts
            getTextBounds(t.text!!, 0, t.text.length, box)
        }
        fun draw(c: Canvas) = c.drawText(t.text!!, -box.exactCenterX(), -box.exactCenterY(), paint)
    }

    private fun layout(t: Thing): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_SIZE
            typeface = Typeface.create(FONTS[t.font].second, Typeface.NORMAL)
            // The last two fonts are thin, and lines under about 4 dots print patchy
            if (t.outline) { style = Paint.Style.STROKE; strokeWidth = 4f / t.scale }
            else if (t.font >= 2) { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 1.8f / t.scale.coerceAtLeast(1f) }
        }
        val width = ((Protocol.WIDTH - 16) / t.scale).toInt() // bigger text wraps sooner
        return StaticLayout.Builder.obtain(t.text!!, 0, t.text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
    }

    private val photos = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private fun photo(name: String): Bitmap = photos.getOrPut(name) {
        if (photos.size > 8) photos.clear()
        BitmapFactory.decodeFile(context.filesDir.resolve("pictures/$name").path) ?: Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    }

    private val bitmaps = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    fun bitmap(sticker: String): Bitmap = bitmaps.getOrPut(sticker) {
        // A saved note could name a sticker that's gone from a later version
        try { context.assets.open("stickers/$sticker").use { BitmapFactory.decodeStream(it) } }
        catch (e: java.io.IOException) { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888) }
    }

    val recent = mutableStateListOf<String>().apply { addAll(prefs.getString("recent", "")!!.split('\n').filter { it.isNotEmpty() }) }
    fun used(sticker: String) {
        recent.remove(sticker)
        recent.add(0, sticker)
        while (recent.size > 12) recent.removeAt(recent.lastIndex)
        prefs.edit { putString("recent", recent.joinToString("\n")) }
    }

    /** "1 Party" to its stickers, and so on. The number only sets the order. */
    val stickers: Map<String, List<String>> by lazy {
        context.assets.list("stickers")!!.sortedBy { it.substringBefore(' ').toInt() }.associateWith { set -> context.assets.list("stickers/$set")!!.map { "$set/$it" } }
    }
}

/** First to last row with a black dot, plus a little white around it. Null if all white. */
fun inkedRows(rows: ByteArray, margin: Int = 8): IntRange? {
    val first = rows.indexOfFirst { it != 0.toByte() }
    if (first < 0) return null
    val last = rows.indexOfLast { it != 0.toByte() }
    val height = rows.size / Protocol.ROW_BYTES
    return maxOf(0, first / Protocol.ROW_BYTES - margin)..minOf(height - 1, last / Protocol.ROW_BYTES + margin)
}
