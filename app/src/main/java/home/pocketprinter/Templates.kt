package home.pocketprinter

import android.graphics.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** A page to write on. Saved notes refer to [id], so don't change those. [middle] is where the first text or sticker goes. */
class Template(val id: String, val set: String, val height: Int, val middle: Offset, val draw: Canvas.() -> Unit)

private fun pen(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
}
private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
private fun words(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL) }
private fun path(build: Path.() -> Unit) = Path().apply(build)
private fun Path.poly(vararg p: Float) { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }
private fun Path.join(other: Path) = op(other, Path.Op.UNION)
private fun Path.circle(x: Float, y: Float, r: Float) = join(path { addCircle(x, y, r, Path.Direction.CW) })

private fun Canvas.flower(x: Float, y: Float, r: Float) {
    val petals = Path()
    for (i in 0 until 6) { val a = i * Math.PI / 3; petals.circle(x + r * cos(a).toFloat(), y + r * sin(a).toFloat(), r * .62f) }
    drawPath(petals, pen(4f))
    drawCircle(x, y, r * .4f, ink)
}

private fun starPath(x: Float, y: Float, rx: Float, ry: Float, points: Int, dent: Float) = path {
    for (i in 0 until points * 2) {
        val a = Math.PI * i / points - Math.PI / 2
        val k = if (i % 2 == 0) 1f else dent
        val px = x + rx * k * cos(a).toFloat()
        val py = y + ry * k * sin(a).toFloat()
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}
private fun Canvas.centred(text: String, y: Float, size: Float) = drawText(text, 192f, y, words(size).apply { textAlign = Paint.Align.CENTER })
private fun Canvas.rule(x: Float, y: Float, to: Float = 360f) = drawLine(x, y, to, y, pen(4f))
private fun Canvas.field(name: String, y: Float) { drawText(name, 28f, y, words(28f)); rule(28f + words(28f).measureText(name) + 12, y + 4, 346f) }
private fun Canvas.border(height: Float) { drawRoundRect(8f, 8f, 376f, height - 8, 22f, 22f, pen(7f)); drawRoundRect(20f, 20f, 364f, height - 20, 14f, 14f, pen(4f)) }
private fun Canvas.smallHeart(x: Float, y: Float, r: Float) = drawPath(path { moveTo(x, y + r); cubicTo(x - 2 * r, y - r / 4, x - r * .8f, y - 1.4f * r, x, y - r / 3); cubicTo(x + r * .8f, y - 1.4f * r, x + 2 * r, y - r / 4, x, y + r); close() }, ink)

private fun Canvas.title(text: String) {
    val p = words(46f).apply { textAlign = Paint.Align.CENTER }
    drawText(text, 192f, 52f, p)
    drawLine(192 - p.measureText(text) / 2, 68f, 192 + p.measureText(text) / 2, 68f, pen(6f))
}

private fun Canvas.checklist(rows: Int) {
    for (i in 0 until rows) {
        val y = 100f + i * 68
        drawRoundRect(12f, y, 48f, y + 36, 6f, 6f, pen(5f))
        drawLine(66f, y + 38, 372f, y + 38, pen(4f))
    }
}

val TEMPLATES = listOf(
    Template("speech", "Decorative", 330, Offset(192f, 130f)) { // speech bubble
        drawPath(path { addOval(8f, 8f, 376f, 256f, Path.Direction.CW); join(path { poly(230f, 230f, 330f, 320f, 318f, 190f) }) }, pen(9f))
    },
    Template("thought", "Decorative", 370, Offset(192f, 150f)) { // thought cloud
        val cloud = Path()
        for ((x, y, r) in listOf(
            Triple(100f, 110f, 74f), Triple(192f, 88f, 80f), Triple(286f, 112f, 74f), Triple(74f, 180f, 62f), Triple(310f, 184f, 62f),
            Triple(130f, 218f, 66f), Triple(228f, 224f, 64f), Triple(192f, 160f, 90f),
        )) cloud.circle(x, y, r)
        drawPath(cloud, pen(8f))
        drawCircle(98f, 316f, 20f, pen(7f)); drawCircle(58f, 350f, 11f, pen(6f))
    },
    Template("heart", "Decorative", 390, Offset(192f, 170f)) { // lacy heart
        val heart = path { moveTo(192f, 354f); cubicTo(-60f, 190f, 40f, -40f, 192f, 88f); cubicTo(344f, -40f, 444f, 190f, 192f, 354f); close() }
        val along = PathMeasure(heart, true)
        val lace = Path()
        val spot = FloatArray(2)
        val loops = 34
        for (i in 0 until loops) { along.getPosTan(along.length * i / loops, spot, null); lace.circle(spot[0], spot[1], 19f) }
        drawPath(path { addPath(heart); join(lace) }, pen(4f))
        drawPath(heart, pen(7f))
    },
    Template("house", "Decorative", 420, Offset(192f, 290f)) { // house
        drawPath(path { poly(268f, 24f, 312f, 24f, 312f, 104f, 268f, 70f) }, pen(6f))
        drawLines(floatArrayOf(10f, 170f, 192f, 14f, 192f, 14f, 374f, 170f), pen(14f))
        drawRect(40f, 160f, 344f, 408f, pen(7f))
        drawCircle(192f, 112f, 26f, pen(5f)); drawLine(192f, 86f, 192f, 138f, pen(4f)); drawLine(166f, 112f, 218f, 112f, pen(4f))
    },
    Template("cat", "Decorative", 420, Offset(192f, 300f)) { // cat
        val head = path { addRoundRect(20f, 84f, 364f, 408f, 60f, 60f, Path.Direction.CW) }
        head.join(path { poly(34f, 160f, 58f, 10f, 168f, 90f) }); head.join(path { poly(350f, 160f, 326f, 10f, 216f, 90f) })
        drawPath(head, pen(8f))
        drawCircle(130f, 156f, 11f, ink); drawCircle(254f, 156f, 11f, ink)
        drawPath(path { poly(182f, 178f, 202f, 178f, 192f, 190f) }, Paint(pen(4f)).apply { style = Paint.Style.FILL_AND_STROKE })
        drawArc(162f, 180f, 192f, 210f, 0f, 160f, false, pen(5f)); drawArc(192f, 180f, 222f, 210f, 20f, 160f, false, pen(5f))
        for (s in listOf(-1, 1)) for (dy in listOf(-12f, 0f, 12f)) drawLine(192f + s * 84, 190f + dy / 2, 192f + s * 142, 186f + dy, pen(4f))
    },
    Template("flowers", "Decorative", 420, Offset(192f, 210f)) { // flower frame
        drawRoundRect(30f, 30f, 354f, 390f, 24f, 24f, pen(5f))
        val clear = Paint().apply { color = Color.WHITE }
        for ((x, y) in listOf(44f to 44f, 340f to 44f, 44f to 376f, 340f to 376f)) { drawCircle(x, y, 44f, clear); flower(x, y, 22f) }
    },
    Template("todo", "Planners", 590, Offset(218f, 110f)) { title("To do"); checklist(7) },
    Template("shopping", "Planners", 590, Offset(218f, 110f)) { title("Shopping"); checklist(7) },
    Template("week", "Planners", 640, Offset(230f, 110f)) { // week
        title("My week")
        drawRoundRect(8f, 88f, 376f, 632f, 16f, 16f, pen(5f))
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, day ->
            val y = 88f + i * 77.7f
            if (i > 0) drawLine(8f, y, 376f, y, pen(4f))
            drawText(day, 20f, y + 48, words(28f))
        }
        drawLine(96f, 88f, 96f, 632f, pen(4f))
    },
    Template("shout", "Decorative", 330, Offset(192f, 165f)) { drawPath(starPath(192f, 165f, 186f, 158f, 15, .76f), pen(8f)) },
    Template("star", "Decorative", 370, Offset(192f, 205f)) { drawPath(starPath(192f, 200f, 184f, 184f, 5, .58f), pen(10f)) },
    Template("film", "Decorative", 360, Offset(192f, 180f)) {
        drawRoundRect(8f, 8f, 376f, 352f, 12f, 12f, pen(7f))
        for (x in listOf(58f, 326f)) drawLine(x, 8f, x, 352f, pen(5f))
        for (i in 0 until 8) for (x in listOf(21f, 339f)) drawRoundRect(x, 22f + i * 41, x + 24, 48f + i * 41, 5f, 5f, pen(4f))
    },
    Template("birthday", "Cards", 480, Offset(192f, 432f)) {
        drawPath(path { moveTo(0f, 14f); quadTo(192f, 60f, 384f, 14f) }, pen(4f))
        for (i in 0 until 7) { val x = 28f + i * 49; val y = 21f + 16 * (1 - ((x + 16 - 192) / 192).let { it * it }); drawPath(path { poly(x, y, x + 34, y, x + 17, y + 30) }, if (i % 2 == 0) ink else pen(4f)) }
        centred("Happy", 126f, 54f); centred("Birthday", 182f, 54f)
        drawRoundRect(92f, 318f, 292f, 386f, 10f, 10f, pen(6f)); drawRoundRect(126f, 262f, 258f, 318f, 10f, 10f, pen(6f)); drawLine(60f, 389f, 324f, 389f, pen(7f))
        for (x in listOf(158f, 192f, 226f)) { drawLine(x, 232f, x, 260f, pen(6f)); drawOval(x - 5, 208f, x + 5, 226f, ink) }
        for (i in 0 until 5) drawArc(92f + i * 40, 302f, 132f + i * 40, 342f, 0f, 180f, false, pen(4f))
        rule(28f, 462f, 356f)
    },
    Template("invitation", "Cards", 480, Offset(230f, 176f)) {
        border(480f); centred("You're", 76f, 40f); centred("invited!", 124f, 52f)
        listOf("What", "When", "Where", "From").forEachIndexed { i, name -> field(name, 200f + i * 74) }
    },
    Template("thanks", "Cards", 360, Offset(192f, 180f)) {
        border(360f); centred("Thank you!", 92f, 54f)
        smallHeart(192f, 128f, 13f); for (x in listOf(-1, 1)) smallHeart(192f + x * 46, 128f, 9f)
        for (i in 0 until 3) rule(44f, 202f + i * 52, 340f)
    },
    Template("certificate", "Cards", 480, Offset(192f, 172f)) {
        border(480f); centred("Certificate", 78f, 48f); centred("Well done", 124f, 28f); rule(48f, 196f, 336f)
        centred("for", 232f, 26f); rule(48f, 288f, 336f); rule(48f, 340f, 336f)
        drawPath(path { poly(168f, 400f, 150f, 456f, 176f, 444f, 192f, 462f, 208f, 444f, 234f, 456f, 216f, 400f) }, pen(4f))
        drawCircle(192f, 396f, 34f, Paint().apply { color = Color.WHITE }); drawPath(starPath(192f, 396f, 36f, 36f, 12, .82f), pen(5f)); drawPath(starPath(192f, 397f, 18f, 18f, 5, .45f), ink)
    },
    Template("secret", "Cards", 480, Offset(192f, 230f)) {
        save(); rotate(-5f, 192f, 70f); drawRoundRect(28f, 30f, 356f, 106f, 10f, 10f, pen(8f)); centred("TOP SECRET", 87f, 50f); restore()
        for (i in 0 until 4) rule(24f, 190f + i * 56)
        drawArc(166f, 388f, 218f, 446f, 180f, 180f, false, pen(8f)); drawRoundRect(150f, 416f, 234f, 474f, 10f, 10f, ink)
        drawCircle(192f, 440f, 8f, Paint().apply { color = Color.WHITE }); drawRect(189f, 440f, 195f, 460f, Paint().apply { color = Color.WHITE })
    },
    Template("homework", "Planners", 620, Offset(220f, 150f)) {
        title("Homework"); drawRoundRect(8f, 88f, 376f, 612f, 14f, 14f, pen(5f)); drawLine(8f, 132f, 376f, 132f, pen(5f))
        drawText("Subject", 18f, 120f, words(24f)); drawText("What to do", 146f, 120f, words(24f)); drawLine(132f, 88f, 132f, 612f, pen(4f)); drawLine(318f, 88f, 318f, 612f, pen(4f))
        drawLines(floatArrayOf(332f, 110f, 342f, 122f, 342f, 122f, 362f, 98f), pen(5f))
        for (i in 0 until 6) { if (i > 0) drawLine(8f, 132f + i * 80, 376f, 132f + i * 80, pen(4f)); drawRoundRect(333f, 158f + i * 80, 361f, 186f + i * 80, 5f, 5f, pen(4f)) }
    },
    Template("reward", "Planners", 520, Offset(220f, 480f)) {
        title("Star chart")
        for (row in 0 until 4) for (col in 0 until 5) drawPath(starPath(44f + col * 74, 124f + row * 82, 33f, 33f, 5, .48f), pen(4f))
        field("Prize", 486f)
    },
    Template("recipe", "Planners", 680, Offset(192f, 104f)) {
        title("Recipe"); rule(24f, 130f); drawText("You need", 24f, 180f, words(28f))
        for (i in 0 until 4) { drawCircle(32f, 218f + i * 46, 5f, ink); rule(48f, 226f + i * 46) }
        drawText("What to do", 24f, 418f, words(28f))
        for (i in 0 until 5) { drawText("${i + 1}", 24f, 464f + i * 48, words(24f)); rule(48f, 468f + i * 48) }
    },
    Template("diary", "Planners", 580, Offset(192f, 190f)) {
        title("My day")
        for (i in 0 until 5) { // very sad to very happy
            val x = 48f + i * 72; drawCircle(x, 118f, 27f, pen(4f)); drawCircle(x - 9, 111f, 3.5f, ink); drawCircle(x + 9, 111f, 3.5f, ink)
            val bend = (i - 2) * 6f; drawPath(path { moveTo(x - 12, 128f - bend / 3); quadTo(x, 128f + bend, x + 12, 128f - bend / 3) }, pen(4f))
        }
        for (i in 0 until 7) rule(16f, 212f + i * 56, 368f)
    },
    Template("name", "Labels", 230, Offset(192f, 144f)) {
        border(230f); centred("This belongs to", 72f, 36f); rule(44f, 176f, 340f)
        for (x in listOf(-1, 0, 1)) drawPath(starPath(192f + x * 40, 198f, 10f, 10f, 5, .45f), ink)
    },
    Template("bookmark", "Labels", 960, Offset(192f, 330f)) {
        drawRoundRect(40f, 8f, 344f, 952f, 30f, 30f, pen(8f)); drawCircle(192f, 58f, 18f, pen(6f)); drawRoundRect(58f, 100f, 326f, 934f, 18f, 18f, pen(4f))
        flower(192f, 160f, 26f); flower(130f, 172f, 17f); flower(254f, 172f, 17f)
        centred("My place", 822f, 44f); flower(192f, 880f, 22f)
    },
    Template("door", "Labels", 560, Offset(192f, 440f)) {
        drawRoundRect(20f, 8f, 364f, 552f, 34f, 34f, pen(9f)); drawCircle(192f, 122f, 84f, pen(8f))
        centred("Keep out!", 290f, 62f); centred("Knock first", 340f, 34f); rule(56f, 372f, 328f)
    },
    Template("noughts", "Games", 400, Offset(75f, 80f)) {
        for (p in listOf(135f, 249f)) { drawLine(p, 24f, p, 366f, pen(10f)); drawLine(21f, p + 3, 363f, p + 3, pen(10f)) }
    },
    Template("dots", "Games", 400, Offset(192f, 200f)) { for (y in 0 until 8) for (x in 0 until 8) drawCircle(24f + x * 48, 32f + y * 48, 6f, ink) },
    Template("hangman", "Games", 470, Offset(300f, 160f)) {
        drawLines(floatArrayOf(20f, 300f, 170f, 300f, 60f, 300f, 60f, 24f, 60f, 24f, 200f, 24f, 200f, 24f, 200f, 64f, 60f, 78f, 112f, 24f), pen(9f))
        for (i in 0 until 7) rule(20f + i * 50, 370f, 56f + i * 50)
        drawRoundRect(12f, 396f, 372f, 462f, 10f, 10f, pen(4f)); drawText("Wrong", 24f, 438f, words(24f))
    },
    Template("notepad", "Sticky note", 440, Offset(192f, 116f)) { // spiral notepad
        drawRoundRect(10f, 36f, 374f, 430f, 14f, 14f, pen(7f))
        for (i in 0 until 10) { val x = 37f + i * 34.5f; drawOval(x - 9, 8f, x + 9, 58f, pen(5f)) }
        for (i in 0 until 5) drawLine(34f, 140f + i * 62, 350f, 140f + i * 62, pen(4f))
    },
    Template("pinned", "Sticky note", 400, Offset(192f, 210f)) { // pinned note with a folded corner
        drawPath(path { poly(14f, 50f, 370f, 50f, 370f, 310f, 290f, 390f, 14f, 390f) }, pen(7f))
        drawPath(path { poly(370f, 310f, 290f, 310f, 290f, 390f) }, pen(6f))
        drawCircle(192f, 40f, 28f, Paint().apply { color = Color.WHITE }); drawCircle(192f, 40f, 28f, pen(7f)); drawCircle(184f, 32f, 9f, ink)
    },
    Template("gift", "Sticky note", 240, Offset(240f, 80f)) { // gift tag
        drawPath(path { poly(90f, 10f, 374f, 10f, 374f, 230f, 90f, 230f, 12f, 150f, 12f, 90f) }, pen(8f))
        drawCircle(58f, 120f, 15f, pen(6f))
        drawText("To", 104f, 84f, words(32f)); drawLine(160f, 90f, 350f, 90f, pen(4f))
        drawText("From", 104f, 174f, words(32f)); drawLine(200f, 180f, 350f, 180f, pen(4f))
    },
    Template("ticket", "Sticky note", 240, Offset(160f, 120f)) { // ticket
        val ticket = path { addRoundRect(8f, 10f, 376f, 230f, 18f, 18f, Path.Direction.CW) }
        for (x in listOf(8f, 376f)) ticket.op(path { addCircle(x, 120f, 28f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
        drawPath(ticket, pen(8f))
        for (i in 0 until 9) drawLine(302f, 28f + i * 22, 302f, 37f + i * 22, pen(5f))
    },
)

val TEMPLATES_BY_ID = TEMPLATES.associateBy { it.id }

@Composable
fun TemplateScreen(note: Note, back: () -> Unit, open: () -> Unit) {
    val sets = remember { TEMPLATES.map { it.set }.distinct() }
    var set by rememberSaveable { mutableStateOf(sets[0]) }
    var asking by remember { mutableStateOf<String?>(null) }
    TopRow("Templates", back)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { sets.forEach { FilterChip(set == it, { set = it }, { Text(it) }) } }
    TEMPLATES.filter { it.set == set }.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { t ->
                Card({ if (note.items.isEmpty()) { note.use(t.id, keep = false); open() } else asking = t.id }, Modifier.weight(1f), colors = CardDefaults.cardColors(androidx.compose.ui.graphics.Color.White)) {
                    Canvas(Modifier.fillMaxWidth().padding(14.dp).aspectRatio(Protocol.WIDTH / t.height.toFloat())) {
                        scale(size.width / Protocol.WIDTH, Offset.Zero) { t.draw(drawContext.canvas.nativeCanvas) }
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    asking?.let { id ->
        AlertDialog(
            { asking = null }, { Button({ note.use(id, keep = false); open() }) { Text("New note") } },
            dismissButton = { TextButton({ note.use(id, keep = true); open() }) { Text("Add to my note") } },
            title = { Text("You already have a note") }, text = { Text("Start a new one (yours stays in My notes), or put this behind what you made?") },
        )
    }
}
