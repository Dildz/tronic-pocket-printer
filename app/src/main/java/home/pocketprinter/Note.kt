package home.pocketprinter

import android.content.Context
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Everything on a note is measured in print dots, so what you see is what prints. */
sealed interface Item

class Stroke(val points: List<Offset>, val width: Float, val eraser: Boolean) : Item

/** A page from [TEMPLATES], always the first item. */
class Frame(val template: Int) : Item

/** Text or a sticker (exactly one is set), centred on x, y. */
data class Thing(
    val id: Long, val x: Float, val y: Float, val scale: Float = 1f, val angle: Float = 0f,
    val text: String? = null, val font: Int = 0, val sticker: String? = null,
) : Item {
    /** Smallest and biggest scale. Text stays at 22 dots or more, the smallest that printed clearly. */
    val limits get() = if (text != null) .5f..5f else .35f..2.2f
}

val FONTS = listOf("Plain" to "sans-serif", "Bold" to "sans-serif-black", "Handwriting" to "casual", "Fancy" to "cursive")

private const val TEXT_SIZE = 44f
private const val STICKER_SIZE = 170f

class Note(private val context: Context) {
    val items = mutableStateListOf<Item>()
    var height by mutableIntStateOf(480)
    var selected by mutableStateOf<Long?>(null)
    private val history = mutableStateListOf<Pair<List<Item>, Int>>() // items and page height
    val canUndo get() = history.isNotEmpty()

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

    fun clear() { remember(); items.clear(); height = 480; selected = null }

    /** Puts a template on the page, behind what's there if [keep]. */
    fun use(template: Int, keep: Boolean) {
        remember()
        if (keep) items.removeAll { it is Frame } else items.clear()
        items.add(0, Frame(template))
        height = maxOf(TEMPLATES[template].height, if (keep) height else 0)
        selected = null
    }

    fun find(id: Long?) = items.firstOrNull { it is Thing && it.id == id } as Thing?

    fun replace(thing: Thing) {
        val i = items.indexOfFirst { it is Thing && it.id == thing.id }
        if (i >= 0) items[i] = thing
    }

    fun add(text: String? = null, font: Int = 0, sticker: String? = null) {
        remember()
        val id = System.nanoTime()
        val thing = Thing(id, Protocol.WIDTH / 2f, height / 2f, text = text, font = font, sticker = sticker)
        // Under everything else if there's room, otherwise in the middle
        val half = size(thing).y / 2
        val bottom = items.maxOfOrNull { item ->
            when (item) {
                is Thing -> item.y + size(item).y / 2 // ponytail: ignores turning, she can move it
                is Frame -> 0f
                is Stroke -> if (item.eraser) 0f else item.points.maxOf { it.y } + item.width / 2
            }
        } ?: 0f
        val frame = (items.firstOrNull() as? Frame)?.let { TEMPLATES[it.template].middle }
        items.add(if (bottom == 0f && frame != null) thing.copy(x = frame.x, y = frame.y) else if (bottom + 10 + 2 * half <= height) thing.copy(y = bottom + 10 + half) else thing)
        selected = id
    }

    fun delete(id: Long) { remember(); items.removeAll { it is Thing && it.id == id }; selected = null }

    fun size(t: Thing): Offset =
        if (t.text != null) layout(t).let { l -> Offset((0 until l.lineCount).maxOf { l.getLineWidth(it) } * t.scale, l.height * t.scale) }
        else bitmap(t.sticker!!).let { b -> stickerScale(t, b).let { Offset(b.width * it, b.height * it) } }

    /** Half the width and height of [t] as it stands, turned. */
    fun reach(t: Thing): Offset {
        val a = Math.toRadians(t.angle.toDouble())
        val c = abs(cos(a)).toFloat()
        val s = abs(sin(a)).toFloat()
        val half = size(t) / 2f
        return Offset(half.x * c + half.y * s, half.x * s + half.y * c)
    }

    /** The topmost thing at [p], with some room for fingers. */
    fun hit(p: Offset, items: List<Item> = this.items): Thing? = items.filterIsInstance<Thing>().lastOrNull { t ->
        val a = Math.toRadians(-t.angle.toDouble())
        val dx = p.x - t.x
        val dy = p.y - t.y
        val half = size(t) / 2f
        abs(dx * cos(a) - dy * sin(a)) < half.x + 14 && abs(dx * sin(a) + dy * cos(a)) < half.y + 14
    }

    fun draw(c: Canvas, items: List<Item> = this.items) = items.forEach { item ->
        when (item) {
            is Frame -> TEMPLATES[item.template].draw(c)
            is Stroke -> drawStroke(c, item.points, item.width, item.eraser)
            is Thing -> {
                c.save()
                c.translate(item.x, item.y)
                c.rotate(item.angle)
                if (item.text != null) {
                    val l = layout(item)
                    c.scale(item.scale, item.scale)
                    c.translate(-l.width / 2f, -l.height / 2f)
                    l.draw(c)
                } else {
                    val b = bitmap(item.sticker!!)
                    val s = stickerScale(item, b)
                    c.scale(s, s)
                    c.drawBitmap(b, -b.width / 2f, -b.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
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

    /** The note without empty paper above and below, or null if there's nothing on it. */
    fun picture(items: List<Item>, height: Int): Bitmap? {
        val page = blank(Protocol.WIDTH, height)
        draw(Canvas(page), items)
        val used = inkedRows(page.toRows()) ?: return null
        return Bitmap.createBitmap(page, 0, used.first, page.width, used.last - used.first + 1)
    }

    private fun stickerScale(t: Thing, b: Bitmap) = STICKER_SIZE * t.scale / maxOf(b.width, b.height)

    private fun layout(t: Thing): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_SIZE
            typeface = Typeface.create(FONTS[t.font].second, Typeface.NORMAL)
            // The last two fonts are thin, and lines under about 4 dots print patchy
            if (t.font >= 2) { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 1.8f / t.scale.coerceAtLeast(1f) }
        }
        val width = ((Protocol.WIDTH - 16) / t.scale).toInt() // bigger text wraps sooner
        return StaticLayout.Builder.obtain(t.text!!, 0, t.text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
    }

    private val bitmaps = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    fun bitmap(sticker: String): Bitmap = bitmaps.getOrPut(sticker) {
        context.assets.open("stickers/$sticker").use { BitmapFactory.decodeStream(it) }
    }

    /** "1 Party" to its stickers, and so on. The number only sets the order. */
    val stickers: Map<String, List<String>> by lazy {
        context.assets.list("stickers")!!.sorted().associateWith { set -> context.assets.list("stickers/$set")!!.map { "$set/$it" } }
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
