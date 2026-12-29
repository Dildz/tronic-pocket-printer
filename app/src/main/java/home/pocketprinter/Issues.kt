package home.pocketprinter

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Problems and ideas typed in the app. tools/issues.py reads this file over USB, and fills in [status] and [reply],
 * so always start from the file and never from an older copy.
 */
data class Issue(
    val id: Long, val kind: String, val text: String, val date: String, val version: String,
    val error: String = "", val status: String = "open", val reply: String = "",
)

class Issues(private val file: File) {
    @Synchronized
    fun all(): List<Issue> {
        if (!file.exists()) return emptyList()
        val list = JSONArray(file.readText())
        return (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            Issue(
                o.getLong("id"), o.getString("kind"), o.getString("text"), o.optString("date"), o.optString("version"),
                o.optString("error"), o.optString("status", "open"), o.optString("reply"),
            )
        }
    }

    @Synchronized fun add(issue: Issue) = write(all() + issue)

    @Synchronized fun delete(id: Long) = write(all().filter { it.id != id })

    private fun write(list: List<Issue>) = file.writeSafely(
        JSONArray().also { out ->
            list.forEach {
                out.put(
                    JSONObject().put("id", it.id).put("kind", it.kind).put("text", it.text).put("date", it.date).put("version", it.version)
                        .put("error", it.error).put("status", it.status).put("reply", it.reply)
                )
            }
        }.toString(1)
    )
}
