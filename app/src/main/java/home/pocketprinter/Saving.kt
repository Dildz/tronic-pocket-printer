package home.pocketprinter

import android.util.Log
import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.roundToInt

/** [height] is only for the little pictures in My notes. [cut] is the chosen start and end of the paper, if any. */
class Page(val file: Long, val items: List<Item>, val height: Int, val cut: IntRange? = null)

fun JSONObject.putCut(cut: IntRange?): JSONObject = if (cut == null) this else put("cut", JSONArray(listOf(cut.first, cut.last)))
fun JSONObject.cut(): IntRange? = optJSONArray("cut")?.let { maxOf(-20000, it.getInt(0)).let { from -> from..it.getInt(1).coerceIn(from + CM, from + 80 * CM) } }

private fun Float.short() = (this * 10).roundToInt() / 10.0

fun Thing.toJson(): JSONObject = JSONObject().put("kind", "thing").put("x", x.short()).put("y", y.short()).put("scale", scale.toDouble())
    .put("angle", angle.short()).put("font", font).putOpt("text", text).putOpt("sticker", sticker)
    .putOpt("picture", picture).put("style", style.name).put("outline", outline).put("wide", wide)

fun thingFrom(o: JSONObject) = Thing(
    newId(), o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.getDouble("scale").toFloat(), o.getDouble("angle").toFloat(),
    if (o.has("text")) o.getString("text") else null, o.optInt("font").coerceIn(FONTS.indices), if (o.has("sticker")) o.getString("sticker") else null,
    if (o.has("picture")) o.getString("picture") else null, Dither.entries.find { it.name == o.optString("style") } ?: Dither.CONTRAST,
    o.optBoolean("outline"), o.optBoolean("wide"),
)

fun Page.toJson(): String = JSONObject().put("height", height).put("items", JSONArray().also { all ->
    for (item in items) all.put(
        when (item) {
            is Frame -> JSONObject().put("kind", "template").put("id", item.template)
            is Thing -> item.toJson()
            is Stroke -> JSONObject().put("kind", "line").put("width", item.width.toDouble()).put("eraser", item.eraser)
                .put("points", JSONArray().also { p -> item.points.forEach { p.put(it.x.short()); p.put(it.y.short()) } })
        }
    )
}).putCut(cut).toString()

fun pageFrom(file: Long, text: String): Page {
    val o = JSONObject(text)
    val all = o.getJSONArray("items")
    val items = (0 until all.length()).mapNotNull { i ->
        val item = all.getJSONObject(i)
        when (item.getString("kind")) {
            "template" -> Frame(item.getString("id"))
            "thing" -> thingFrom(item).takeIf { listOfNotNull(it.text, it.sticker, it.picture).size == 1 }
            "line" -> item.getJSONArray("points").let { p ->
                Stroke((0 until p.length() / 2).map { Offset(p.getDouble(it * 2).toFloat(), p.getDouble(it * 2 + 1).toFloat()) }, item.getDouble("width").toFloat(), item.getBoolean("eraser"))
            }.takeIf { it.points.isNotEmpty() }
            else -> null // from a newer version
        }
    }
    return Page(file, items, o.getInt("height").coerceIn(100, 2000), o.cut())
}

/** Writes to a second file first, so a flat battery can't leave half a file. */
@Synchronized
fun File.writeSafely(text: String) {
    parentFile?.mkdirs()
    val temp = File("$path.new")
    temp.writeText(text)
    Files.move(temp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** One file per note, named after when it was started. */
class NoteStore(private val folder: File) {
    private fun file(id: Long) = folder.resolve("$id.json")

    fun write(page: Page) {
        val text = if (page.items.isEmpty()) null else page.toJson()
        val file = file(page.file)
        if (text == null) file.delete()
        else if (!file.exists() || file.readText() != text) file.writeSafely(text) // unchanged notes keep their place in the list
    }

    fun read(id: Long): Page? = try {
        file(id).takeIf { it.exists() }?.let { pageFrom(id, it.readText()) }
    } catch (e: Exception) {
        Log.e("PocketPrinter", "can't read note $id", e)
        null
    }

    fun delete(id: Long) { file(id).delete() }

    /** Newest first. */
    fun all(): List<Page> = folder.listFiles { f -> f.extension == "json" }.orEmpty().sortedByDescending { it.lastModified() }
        .mapNotNull { f -> f.nameWithoutExtension.toLongOrNull()?.let(::read) }
}
