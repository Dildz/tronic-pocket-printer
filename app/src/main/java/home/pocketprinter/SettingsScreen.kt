package home.pocketprinter

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun Heading(text: String) = Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)

@Composable
fun SettingsScreen(printing: Printing, look: Look, version: String, back: () -> Unit, openIssues: () -> Unit) {
    TopRow("Settings", back)
    Heading("Colour")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        COLOURS.forEachIndexed { i, (name, colour) ->
            val ring = if (look.colour == i) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape) else Modifier
            Box(Modifier.size(44.dp).then(ring).padding(6.dp).clip(CircleShape).background(colour).clickable { look.colour = i }.semantics { contentDescription = name })
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MODES.forEachIndexed { i, name -> FilterChip(look.mode == i, { look.mode = i }, { Text(name) }) }
    }
    Heading("Issues and ideas")
    Text("Something broken, or something you'd like the app to do?")
    Button(openIssues) { Text("Write it down") }
    Heading("Test print")
    Text("Prints a sheet of patterns to check the printer. Uses 12 cm of paper.")
    OutlinedButton(printing::printTestSheet, enabled = !printing.busy) { Text("Print test sheet") }
    if (printing.busy) LinearProgressIndicator({ printing.progress }, Modifier.fillMaxWidth())
    if (printing.message.isNotEmpty()) Text(printing.message)
    Heading("About")
    Text("Version $version\nStickers by OpenMoji, CC BY-SA 4.0\nPrinting based on thermal-printer-ble, MIT", fontSize = 13.sp)
}

@Composable
fun IssuesScreen(issues: Issues, version: String, lastError: () -> String, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Issue>>(emptyList()) }
    var kind by rememberSaveable { mutableStateOf("Problem") }
    var text by rememberSaveable { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    fun update(change: () -> Unit, done: () -> Unit = {}) = scope.launch {
        try {
            list = withContext(Dispatchers.IO) { change(); issues.all() }
            failed = false
            done()
        } catch (e: Exception) {
            android.util.Log.e("PocketPrinter", "issues", e)
            failed = true
        }
    }
    LaunchedEffect(Unit) { update({}) }

    TopRow("Issues and ideas", back)
    Text("Your parent can read these when the phone is plugged into the computer, and so can the AI helper that builds the app.", fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Problem", "Idea").forEach { FilterChip(kind == it, { kind = it }, { Text(it) }) }
    }
    OutlinedTextField(
        text, { if (it.length <= 1000) text = it }, Modifier.fillMaxWidth(), minLines = 3,
        label = { Text(if (kind == "Problem") "What went wrong? What were you doing?" else "What would you like?") },
    )
    Button({
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val new = Issue(System.currentTimeMillis(), kind, text.trim(), date, version, if (kind == "Problem") lastError() else "")
        update({ issues.add(new) }) { text = "" }
    }, enabled = text.isNotBlank()) { Text("Save") }
    if (failed) Text("That didn't work. Please try again")
    list.sortedByDescending { it.id }.forEach { issue ->
        Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), Arrangement.spacedBy(4.dp)) {
                val status = when (issue.status) { "open" -> "Waiting"; "fixed" -> "✅ Fixed"; "added" -> "✅ Added"; else -> issue.status }
                Text("${issue.kind}  •  $status", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(issue.text)
                if (issue.reply.isNotEmpty()) Text("Reply: ${issue.reply}", fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, androidx.compose.ui.Alignment.CenterVertically) {
                    Text(issue.date, fontSize = 12.sp)
                    TextButton({ update({ issues.delete(issue.id) }) }) { Text("Delete") }
                }
            }
        }
    }
}
