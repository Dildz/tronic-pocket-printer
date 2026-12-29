package home.pocketprinter

import android.graphics.*
import kotlin.math.pow

private fun paint(size: Float = 20f, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    if (bold) typeface = Typeface.DEFAULT_BOLD
}
private fun outline(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = width }
internal fun blank(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

/** A shaded ball on a fading background, standing in for a photo. */
private fun fakePhoto(size: Int) = blank(size, size).apply {
    val c = Canvas(this)
    val s = size.toFloat()
    c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, s, 0xFFF0F0F0.toInt(), 0xFF606060.toInt(), Shader.TileMode.CLAMP) })
    c.drawCircle(s / 2, s / 2, s * .36f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(s * .38f, s * .36f, s * .55f, Color.WHITE, 0xFF101010.toInt(), Shader.TileMode.CLAMP)
    })
}

/** Everything the app needs to know about the printer on 8 cm of paper. Also long enough to fill its buffer. */
fun testSheet(): Bitmap {
    val w = Protocol.WIDTH
    val sheet = blank(w, 640)
    val c = Canvas(sheet)

    // Edges, and a mark each cm (80 dots): shows cut-off sides, stretching and lost rows
    c.drawRect(0f, 0f, 2f, 640f, paint()); c.drawRect(w - 2f, 0f, w.toFloat(), 640f, paint())
    for (cm in 1..7) { c.drawRect(0f, cm * 80f, 12f, cm * 80f + 2, paint()); c.drawText("$cm", 4f, cm * 80f - 4, paint(14f)) }

    c.drawText("L  It works!  R", 60f, 38f, paint(38f, true))

    // Smallest readable text, with Polish letters
    var y = 38f
    for (size in listOf(14f, 18f, 22f, 28f)) { y += size + 5; c.drawText("${size.toInt()} Zażółć gęślą jaźń", 24f, y, paint(size)) }

    // Lines of 1 to 6 dots, then checks of 1 to 3 dots
    for (i in 1..6) c.drawRect(10f + i * 18, 156f, 10f + i * 18 + i, 200f, paint())
    for (size in 1..3) for (py in 0 until 44) for (px in 0 until 64)
        if ((px / size + py / size) % 2 == 0) sheet.setPixel(80 + size * 72 + px, 156 + py, Color.BLACK)

    // The same picture with each kind of dots
    val photo = fakePhoto(112)
    Dither.entries.forEachIndexed { i, mode ->
        c.drawText("ABC".substring(i, i + 1), 24f + i * 118, 224f, paint(20f, true))
        c.drawBitmap(photo.dithered(mode), 24f + i * 118, 230f, null)
    }

    // White to black, plain and lightened: shows how much the dots swell on paper
    for ((row, gamma) in listOf(1.0, 0.6).withIndex()) {
        val ramp = blank(320, 26)
        for (px in 0 until 320) { val v = (255 * (1 - px / 319.0).pow(gamma)).toInt(); for (py in 0 until 26) ramp.setPixel(px, py, Color.rgb(v, v, v)) }
        c.drawText("${row + 1}", 22f, 372f + row * 32, paint(20f, true))
        c.drawBitmap(ramp.dithered(Dither.SMOOTH), 40f, 352f + row * 32, null)
    }

    // Sticker and template style outlines, thin to thick
    c.drawPath(Path().apply {
        moveTo(75f, 446f); cubicTo(50f, 415f, 20f, 440f, 35f, 468f); lineTo(75f, 512f); lineTo(115f, 468f); cubicTo(130f, 440f, 100f, 415f, 75f, 446f); close()
    }, outline(2f))
    c.drawPath(Path().apply {
        addRoundRect(135f, 428f, 255f, 490f, 28f, 28f, Path.Direction.CW)
        val tail = Path().apply { moveTo(165f, 484f); lineTo(158f, 514f); lineTo(196f, 486f); close() }
        op(tail, Path.Op.UNION)
    }, outline(4f))
    c.drawText("Hi!", 174f, 470f, paint(30f, true))
    c.drawCircle(315f, 470f, 40f, outline(6f)); c.drawCircle(301f, 460f, 5f, paint()); c.drawCircle(329f, 460f, 5f, paint())
    c.drawArc(295f, 460f, 335f, 494f, 20f, 140f, false, outline(6f))

    // Nearly full-width black is the hardest thing for the print head
    c.drawRect(24f, 530f, 372f, 580f, paint())
    c.drawText("white on black", 80f, 564f, paint(32f, true).apply { color = Color.WHITE })

    c.drawText("END  darkness $MAIN_DARKNESS", 90f, 622f, paint(28f, true))
    return sheet
}

const val MAIN_DARKNESS = 4

/** 4 mm of text, grey and black, printed at other darkness levels to compare with the sheet. */
fun darknessStrip(level: Int): Bitmap = blank(Protocol.WIDTH, 32).apply {
    val c = Canvas(this)
    c.drawText("Darkness $level", 24f, 25f, paint(24f))
    val grey = blank(80, 32).apply { eraseColor(Color.GRAY) }
    c.drawBitmap(grey.dithered(Dither.SMOOTH), 190f, 0f, null)
    c.drawRect(285f, 0f, 365f, 32f, paint())
}
