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

/** A page to write on. [middle] is where the first text or sticker goes. */
class Template(val set: String, val height: Int, val middle: Offset, val draw: Canvas.() -> Unit)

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
    Template("Decorative", 330, Offset(192f, 130f)) { // speech bubble
        drawPath(path { addOval(8f, 8f, 376f, 256f, Path.Direction.CW); join(path { poly(230f, 230f, 330f, 320f, 318f, 190f) }) }, pen(9f))
    },
    Template("Decorative", 370, Offset(192f, 150f)) { // thought cloud
        val cloud = Path()
        for ((x, y, r) in listOf(
            Triple(100f, 110f, 74f), Triple(192f, 88f, 80f), Triple(286f, 112f, 74f), Triple(74f, 180f, 62f), Triple(310f, 184f, 62f),
            Triple(130f, 218f, 66f), Triple(228f, 224f, 64f), Triple(192f, 160f, 90f),
        )) cloud.circle(x, y, r)
        drawPath(cloud, pen(8f))
        drawCircle(98f, 316f, 20f, pen(7f)); drawCircle(58f, 350f, 11f, pen(6f))
    },
    Template("Decorative", 390, Offset(192f, 170f)) { // lacy heart
        val heart = path { moveTo(192f, 354f); cubicTo(-60f, 190f, 40f, -40f, 192f, 88f); cubicTo(344f, -40f, 444f, 190f, 192f, 354f); close() }
        val along = PathMeasure(heart, true)
        val lace = Path()
        val spot = FloatArray(2)
        val loops = 34
        for (i in 0 until loops) { along.getPosTan(along.length * i / loops, spot, null); lace.circle(spot[0], spot[1], 19f) }
        drawPath(path { addPath(heart); join(lace) }, pen(4f))
        drawPath(heart, pen(7f))
    },
    Template("Decorative", 420, Offset(192f, 290f)) { // house
        drawPath(path { poly(268f, 24f, 312f, 24f, 312f, 104f, 268f, 70f) }, pen(6f))
        drawLines(floatArrayOf(10f, 170f, 192f, 14f, 192f, 14f, 374f, 170f), pen(14f))
        drawRect(40f, 160f, 344f, 408f, pen(7f))
        drawCircle(192f, 112f, 26f, pen(5f)); drawLine(192f, 86f, 192f, 138f, pen(4f)); drawLine(166f, 112f, 218f, 112f, pen(4f))
    },
    Template("Decorative", 420, Offset(192f, 300f)) { // cat
        val head = path { addRoundRect(20f, 84f, 364f, 408f, 60f, 60f, Path.Direction.CW) }
        head.join(path { poly(34f, 160f, 58f, 10f, 168f, 90f) }); head.join(path { poly(350f, 160f, 326f, 10f, 216f, 90f) })
        drawPath(head, pen(8f))
        drawCircle(130f, 156f, 11f, ink); drawCircle(254f, 156f, 11f, ink)
        drawPath(path { poly(182f, 178f, 202f, 178f, 192f, 190f) }, Paint(pen(4f)).apply { style = Paint.Style.FILL_AND_STROKE })
        drawArc(162f, 180f, 192f, 210f, 0f, 160f, false, pen(5f)); drawArc(192f, 180f, 222f, 210f, 20f, 160f, false, pen(5f))
        for (s in listOf(-1, 1)) for (dy in listOf(-12f, 0f, 12f)) drawLine(192f + s * 84, 190f + dy / 2, 192f + s * 142, 186f + dy, pen(4f))
    },
    Template("Decorative", 420, Offset(192f, 210f)) { // flower frame
        drawRoundRect(30f, 30f, 354f, 390f, 24f, 24f, pen(5f))
        val clear = Paint().apply { color = Color.WHITE }
        for ((x, y) in listOf(44f to 44f, 340f to 44f, 44f to 376f, 340f to 376f)) { drawCircle(x, y, 44f, clear); flower(x, y, 22f) }
    },
    Template("To do list", 590, Offset(218f, 110f)) { title("To do"); checklist(7) },
    Template("To do list", 590, Offset(218f, 110f)) { title("Shopping"); checklist(7) },
    Template("To do list", 640, Offset(230f, 110f)) { // week
        title("My week")
        drawRoundRect(8f, 88f, 376f, 632f, 16f, 16f, pen(5f))
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, day ->
            val y = 88f + i * 77.7f
            if (i > 0) drawLine(8f, y, 376f, y, pen(4f))
            drawText(day, 20f, y + 48, words(28f))
        }
        drawLine(96f, 88f, 96f, 632f, pen(4f))
    },
    Template("Sticky note", 440, Offset(192f, 116f)) { // spiral notepad
        drawRoundRect(10f, 36f, 374f, 430f, 14f, 14f, pen(7f))
        for (i in 0 until 10) { val x = 37f + i * 34.5f; drawOval(x - 9, 8f, x + 9, 58f, pen(5f)) }
        for (i in 0 until 5) drawLine(34f, 140f + i * 62, 350f, 140f + i * 62, pen(4f))
    },
    Template("Sticky note", 400, Offset(192f, 210f)) { // pinned note with a folded corner
        drawPath(path { poly(14f, 50f, 370f, 50f, 370f, 310f, 290f, 390f, 14f, 390f) }, pen(7f))
        drawPath(path { poly(370f, 310f, 290f, 310f, 290f, 390f) }, pen(6f))
        drawCircle(192f, 40f, 28f, Paint().apply { color = Color.WHITE }); drawCircle(192f, 40f, 28f, pen(7f)); drawCircle(184f, 32f, 9f, ink)
    },
    Template("Sticky note", 240, Offset(240f, 80f)) { // gift tag
        drawPath(path { poly(90f, 10f, 374f, 10f, 374f, 230f, 90f, 230f, 12f, 150f, 12f, 90f) }, pen(8f))
        drawCircle(58f, 120f, 15f, pen(6f))
        drawText("To", 104f, 84f, words(32f)); drawLine(160f, 90f, 350f, 90f, pen(4f))
        drawText("From", 104f, 174f, words(32f)); drawLine(200f, 180f, 350f, 180f, pen(4f))
    },
    Template("Sticky note", 240, Offset(160f, 120f)) { // ticket
        val ticket = path { addRoundRect(8f, 10f, 376f, 230f, 18f, 18f, Path.Direction.CW) }
        for (x in listOf(8f, 376f)) ticket.op(path { addCircle(x, 120f, 28f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
        drawPath(ticket, pen(8f))
        for (i in 0 until 9) drawLine(302f, 28f + i * 22, 302f, 37f + i * 22, pen(5f))
    },
)

@Composable
fun TemplateScreen(note: Note, back: () -> Unit, open: () -> Unit) {
    val sets = remember { TEMPLATES.map { it.set }.distinct() }
    var set by rememberSaveable { mutableStateOf(sets[0]) }
    var asking by remember { mutableStateOf<Int?>(null) }
    TopRow("Templates", back)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { sets.forEach { FilterChip(set == it, { set = it }, { Text(it) }) } }
    TEMPLATES.indices.filter { TEMPLATES[it].set == set }.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { i ->
                val t = TEMPLATES[i]
                Card({ if (note.items.isEmpty()) { note.use(i, keep = false); open() } else asking = i }, Modifier.weight(1f), colors = CardDefaults.cardColors(androidx.compose.ui.graphics.Color.White)) {
                    Canvas(Modifier.fillMaxWidth().padding(14.dp).aspectRatio(Protocol.WIDTH / t.height.toFloat())) {
                        scale(size.width / Protocol.WIDTH, Offset.Zero) { t.draw(drawContext.canvas.nativeCanvas) }
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    asking?.let { i ->
        AlertDialog(
            { asking = null }, { Button({ note.use(i, keep = false); open() }) { Text("New page") } },
            dismissButton = { TextButton({ note.use(i, keep = true); open() }) { Text("Add to my note") } },
            title = { Text("You already have a note") }, text = { Text("Start a new page, or put this behind what you made?") },
        )
    }
}
