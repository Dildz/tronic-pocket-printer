package home.pocketprinter

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

const val PAPER = Protocol.WIDTH.toFloat()
const val CM = 80 // dots
const val GAP = 16f // left between things that snap side by side

/** A line to snap to: where the middle of the thing has to go, and where to show the line. */
class Target(val middle: Float, val line: Float)

/** Things on the paper that can be selected, moved, resized and turned: a note or a banner. The paper goes on, and is cut where the contents end. */
abstract class Board {
    abstract val art: Note
    /** Banners run along the paper from left to right, notes from top to bottom. */
    abstract val sideways: Boolean
    abstract val longest: Int
    val items = mutableStateListOf<Item>()
    val things get() = items.filterIsInstance<Thing>()
    var selected by mutableStateOf<Long?>(null)
    var guideX by mutableStateOf<Float?>(null)
    var guideY by mutableStateOf<Float?>(null)
    /** Where the paper starts and ends if the person chose that, null to follow the contents. */
    var cut by mutableStateOf<IntRange?>(null)
    private val history = mutableStateListOf<Pair<List<Item>, IntRange?>>()
    val canUndo get() = history.isNotEmpty()

    abstract fun addText(text: String, font: Int)
    abstract fun addSticker(sticker: String)
    abstract fun addPicture(picture: String)
    abstract fun rewrite(old: Thing, text: String = old.text!!, font: Int = old.font, outline: Boolean = old.outline)
    /** [t] put back within the limits of the page. */
    abstract fun settle(t: Thing): Thing
    /** The page's own snapping lines, across and down, for a thing that reaches [r] from its middle. */
    abstract fun pageLines(r: Offset): Pair<List<Target>, List<Target>>
    /** What will print, the way up it's edited. Null if that's nothing. */
    abstract fun picture(): Bitmap?

    fun along(o: Offset) = if (sideways) o.x else o.y

    /** From the first thing to the last along the paper, with a little space around them. */
    fun contents(): ClosedFloatingPointRange<Float> {
        val all = items.mapNotNull { item ->
            when (item) {
                is Thing -> along(Offset(item.x, item.y)).let { at -> along(art.reach(item)).let { at - it..at + it } }
                is Stroke -> if (item.eraser) null else item.ends
                is Frame -> 0f..(TEMPLATES_BY_ID[item.template]?.height ?: 0).toFloat()
            }
        }
        if (all.isEmpty()) return 0f..0f
        val from = all.minOf { it.start } - 12
        return (if (sideways) from else maxOf(0f, from))..all.maxOf { it.endInclusive } + 12
    }

    fun ends() = cut?.let { it.first.toFloat()..it.last.toFloat() } ?: contents()
    fun length() = ends().let { ceil(it.endInclusive - it.start).toInt() }
    /** Part of something is past a chosen end, so it won't be printed. */
    fun sticksOut() = cut?.let { c -> contents().let { it.start + 12 < c.first - 1 || it.endInclusive - 12 > c.last + 1 } } ?: false
    fun setLength(dots: Int?) { cut = dots?.let { val from = floor(ends().start).toInt(); from..from + it.coerceIn(CM, longest) } }

    /** Call before every change. */
    fun remember() {
        history.add(items.toList() to cut)
        if (history.size > 50) history.removeAt(0)
    }

    fun undo() {
        val (last, ends) = history.removeLastOrNull() ?: return
        items.clear()
        items.addAll(last)
        cut = ends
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
    fun clear() { remember(); items.clear(); cut = null; selected = null }

    /** As big as fits across the paper. */
    fun fillPaper(t: Thing) {
        val r = art.reach(t)
        val bigger = t.copy(scale = (t.scale * 344 / (2 * (if (sideways) r.y else r.x))).coerceIn(t.limits))
        change(if (sideways) bigger.copy(y = PAPER / 2) else bigger.copy(x = PAPER / 2))
    }

    /** Puts [raw] down, on nearby lines of the page and the other things if it may [move]. True if it caught a new one. */
    fun putSnapped(raw: Thing, within: Float, move: Boolean = true): Boolean {
        val others = things.filter { it.id != raw.id }
        val angle = snap(raw.angle, (-8..8).map { it * 90f }, 4f) ?: raw.angle
        val tall = art.size(raw).y / raw.scale
        val scale = snap(raw.scale, others.map { art.size(it).y / tall }, raw.scale * .04f) ?: raw.scale // as tall as another
        val t = settle(raw.copy(angle = angle, scale = scale))
        if (!move) { replace(t); return false }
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

/** The next whole centimetre up or down from [dots]. */
fun stepLength(dots: Int, up: Boolean): Int = maxOf(1, if (up) dots / CM + 1 else (dots + CM - 1) / CM - 1) * CM
