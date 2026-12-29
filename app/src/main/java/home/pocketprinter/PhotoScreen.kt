package home.pocketprinter

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Print heights for [Protocol.WIDTH] dots of width. WHOLE follows the picture. */
private enum class Shape(val label: String, val height: Int?) { WHOLE("Whole", null), SQUARE("Square", 384), TALL("Tall", 512), WIDE("Wide", 256) }

private val styles = listOf(Dither.CONTRAST to "Bold", Dither.SMOOTH to "Soft", Dither.GRID to "Dotty")

private const val MAX_HEIGHT = 1600 // 20 cm, so a long screenshot can't use up the roll

@Composable
fun PhotoScreen(printing: Printing, shared: Uri?, sharedDone: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var shape by remember { mutableStateOf(Shape.WHOLE) }
    var style by remember { mutableStateOf(Dither.CONTRAST) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) } // in print dots
    var preview by remember { mutableStateOf<Bitmap?>(null) }

    fun load(uri: Uri) = scope.launch {
        printing.message = ""
        try {
            photo = withContext(Dispatchers.IO) { decode(context, uri) }
            zoom = 1f; offset = Offset.Zero
        } catch (e: Exception) {
            Log.e("PocketPrinter", "can't open picture", e)
            printing.message = "Couldn't open that picture"
        }
    }
    LaunchedEffect(shared) { shared?.let { load(it); sharedDone() } }

    val camera = remember { FileProvider.getUriForFile(context, "home.pocketprinter.files", File(context.cacheDir, "photo").apply { mkdirs() }.resolve("camera.jpg")) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(::load) }
    val take = rememberLauncherForActivityResult(TakePicture()) { taken -> if (taken) load(camera) }

    TopRow("Photo", back)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button({ pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text("Choose picture") }
        OutlinedButton({ take.launch(camera) }) { Text("Take photo") }
    }
    val source = photo
    if (source == null) {
        Text(printing.message.ifEmpty { "Pick a picture and it will show up here just as it prints" })
        return
    }

    val height = shape.height ?: (Protocol.WIDTH * source.height / source.width).coerceIn(8, MAX_HEIGHT)
    val fit = max(Protocol.WIDTH / source.width.toFloat(), height / source.height.toFloat())
    fun inside(o: Offset, z: Float): Offset {
        val x = max(0f, (source.width * fit * z - Protocol.WIDTH) / 2)
        val y = max(0f, (source.height * fit * z - height) / 2)
        return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
    }
    LaunchedEffect(source, shape, style, brightness, zoom, offset) {
        preview = withContext(Dispatchers.Default) { render(source, height, fit * zoom, offset, brightness).dithered(style) }
    }
    preview?.let { p ->
        Card(colors = CardDefaults.cardColors(androidx.compose.ui.graphics.Color.White)) {
            Image(
                p.asImageBitmap(), "Preview",
                Modifier.fillMaxWidth().padding(12.dp).aspectRatio(p.width / p.height.toFloat()).pointerInput(source, shape) {
                    detectTransformGestures { _, pan, pinch, _ ->
                        val z = (zoom * pinch).coerceIn(1f, 6f)
                        offset = inside((offset * (z / zoom)) + pan * (Protocol.WIDTH / size.width.toFloat()), z)
                        zoom = z
                    }
                },
                contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low,
            )
        }
    }
    Text("Pinch to zoom, drag to move")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Shape.entries.forEach { FilterChip(shape == it, { shape = it; zoom = 1f; offset = Offset.Zero }, { Text(it.label) }) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        styles.forEach { (mode, label) -> FilterChip(style == mode, { style = mode }, { Text(label) }) }
        AssistChip({
            photo = Bitmap.createBitmap(source, 0, 0, source.width, source.height, Matrix().apply { postRotate(90f) }, true)
            zoom = 1f; offset = Offset.Zero
        }, { Text("Turn ↻") })
    }
    Text("Brightness: ${brightness.roundToInt()}")
    Slider(brightness, { brightness = it }, valueRange = -100f..100f)
    PrintControls(printing, height) { preview?.let(printing::print) }
}

private fun decode(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val shrink = max(info.size.width, info.size.height) / 1600f
        if (shrink > 1) decoder.setTargetSize((info.size.width / shrink).toInt().coerceAtLeast(1), (info.size.height / shrink).toInt().coerceAtLeast(1))
    }

/** [source] centred on white paper, moved by [offset], see-through parts left white. */
private fun render(source: Bitmap, height: Int, scale: Float, offset: Offset, brightness: Float): Bitmap {
    // Halve first: drawing straight from a big picture skips pixels and looks rough
    var small = source
    var s = scale
    while (s < .5f) { small = Bitmap.createScaledBitmap(small, max(1, small.width / 2), max(1, small.height / 2), true); s *= 2 }
    val b = brightness
    return blank(Protocol.WIDTH, height).also { out ->
        Canvas(out).drawBitmap(
            small,
            Matrix().apply {
                postTranslate(-small.width / 2f, -small.height / 2f)
                postScale(s, s)
                postTranslate(Protocol.WIDTH / 2f + offset.x, height / 2f + offset.y)
            },
            Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(floatArrayOf(1f, 0f, 0f, 0f, b, 0f, 1f, 0f, 0f, b, 0f, 0f, 1f, 0f, b, 0f, 0f, 0f, 1f, 0f))
            },
        )
    }
}
