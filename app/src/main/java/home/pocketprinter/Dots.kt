package home.pocketprinter

import android.graphics.Bitmap
import android.graphics.Color

internal fun light(p: Int) = (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100

private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/** Black and white rows for the printer. The bitmap must be exactly [Protocol.WIDTH] wide. */
fun Bitmap.toRows(): ByteArray {
    require(width == Protocol.WIDTH)
    val rows = ByteArray(Protocol.ROW_BYTES * height)
    pixels().forEachIndexed { i, p ->
        if (light(p) < 128) rows[i / 8] = (rows[i / 8].toInt() or (0x80 shr (i % 8))).toByte()
    }
    return rows
}

/** Ways to fake grey with black dots: Floyd-Steinberg, Atkinson (more contrast), and a regular grid. */
enum class Dither { SMOOTH, CONTRAST, GRID }

private val GRID = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

/** [gray] is 0 (black) to 255 (white), row by row. The result is true where a dot is black. */
fun dither(gray: IntArray, width: Int, mode: Dither): BooleanArray {
    val g = gray.copyOf()
    val height = g.size / width
    fun spread(x: Int, y: Int, error: Int) {
        if (x in 0 until width && y < height) g[y * width + x] += error
    }
    return BooleanArray(g.size) { i ->
        val x = i % width
        val y = i / width
        if (mode == Dither.GRID) return@BooleanArray g[i] < GRID[y % 4 * 4 + x % 4] * 16 + 8
        val black = g[i] < 128
        val e = g[i] - if (black) 0 else 255
        if (mode == Dither.SMOOTH) {
            spread(x + 1, y, e * 7 / 16); spread(x - 1, y + 1, e * 3 / 16)
            spread(x, y + 1, e * 5 / 16); spread(x + 1, y + 1, e / 16)
        } else {
            spread(x + 1, y, e / 8); spread(x + 2, y, e / 8); spread(x - 1, y + 1, e / 8)
            spread(x, y + 1, e / 8); spread(x + 1, y + 1, e / 8); spread(x, y + 2, e / 8)
        }
        black
    }
}

fun Bitmap.dithered(mode: Dither): Bitmap {
    val dots = dither(pixels().map(::light).toIntArray(), width, mode)
    val colors = IntArray(dots.size) { if (dots[it]) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
}
