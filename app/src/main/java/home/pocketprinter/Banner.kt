package home.pocketprinter

import android.graphics.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MAX_BANNER = 6400 // 80 cm

/** Kept by the activity, so going Home and back keeps it. */
class Banner {
    var text by mutableStateOf("")
    var font by mutableIntStateOf(1)
    var outline by mutableStateOf(false)
    var big by mutableStateOf(false) // small uses about a third less paper
    var sticker by mutableStateOf<String?>(null)
}

/** The banner lying on its side, as it reads. Null if it's longer than [MAX_BANNER]. */
private fun drawBanner(text: String, font: Int, outline: Boolean, big: Boolean, sticker: Bitmap?): Bitmap? {
    val tall = if (big) 344f else 220f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(FONTS[font].second, Typeface.NORMAL)
        textSize = 100f
        strokeJoin = Paint.Join.ROUND
    }
    // Fill the paper's width, but don't blow up a word like "sun" that has no tall letters
    val box = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
    paint.textSize = 100 * minOf(tall / box.height().coerceAtLeast(1), tall / 75)
    if (outline) { paint.style = Paint.Style.STROKE; paint.strokeWidth = 6f }
    else if (font >= 2) { paint.style = Paint.Style.FILL_AND_STROKE; paint.strokeWidth = 5f } // thin fonts
    paint.getTextBounds(text, 0, text.length, box)
    val art = sticker?.let { val s = tall * .8f / maxOf(it.width, it.height); Bitmap.createScaledBitmap(it, (it.width * s).toInt(), (it.height * s).toInt(), true) }
    val side = art?.let { it.width + 30 } ?: 0
    val length = box.width() + 2 * side + 24
    if (length > MAX_BANNER) return null
    return blank(length, Protocol.WIDTH).also { page ->
        val c = Canvas(page)
        c.drawText(text, 12f + side - box.left, Protocol.WIDTH / 2f - box.exactCenterY(), paint)
        if (art != null) for (x in listOf(12f, length - 12f - art.width)) c.drawBitmap(art, x, (Protocol.WIDTH - art.height) / 2f, null)
    }
}

@Composable
fun BannerScreen(printing: Printing, note: Note, banner: Banner, back: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var tooLong by remember { mutableStateOf(false) }
    val text = banner.text.trim()
    LaunchedEffect(text, banner.font, banner.outline, banner.big, banner.sticker) {
        delay(150) // not for every letter
        val made = if (text.isEmpty()) null
        else withContext(Dispatchers.Default) { drawBanner(text, banner.font, banner.outline, banner.big, banner.sticker?.let(note::bitmap)) }
        tooLong = text.isNotEmpty() && made == null
        preview = made
    }

    TopRow("Banner", back)
    OutlinedTextField(banner.text, { if (it.length <= 60) banner.text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("What should it say?") })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FONTS.forEachIndexed { i, (label, _) -> FilterChip(banner.font == i, { banner.font = i }, { Text(label) }) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(banner.big, { banner.big = true }, { Text("Big") })
        FilterChip(!banner.big, { banner.big = false }, { Text("Small") })
        FilterChip(banner.outline, { banner.outline = !banner.outline }, { Text("Colour in") })
        if (banner.sticker == null) AssistChip({ picking = true }, { Text("Add sticker") })
        else AssistChip({ banner.sticker = null }, { Text("Remove sticker") })
    }
    val picture = preview
    when {
        tooLong -> Text("That's longer than 80 cm. Try fewer words, or Small")
        picture == null -> Text("Type something and it will print sideways along the paper")
        else -> {
            Card(colors = CardDefaults.cardColors(androidx.compose.ui.graphics.Color.White)) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Image(picture.asImageBitmap(), "Preview", Modifier.height(150.dp).aspectRatio(picture.width / picture.height.toFloat(), true), contentScale = ContentScale.FillBounds)
                }
            }
            if (picture.width > 1000) Text("Swipe the banner to see all ${(picture.width / 80f).roundToInt()} cm of it")
            PrintControls(printing, picture.width) {
                printing.print(Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, Matrix().apply { postRotate(90f) }, false))
            }
        }
    }
    if (picking) StickerSheet(note, { picking = false }) { banner.sticker = it; picking = false }
}
