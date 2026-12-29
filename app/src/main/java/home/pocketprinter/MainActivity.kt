package home.pocketprinter

import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val printing = Printing(this)
    private val note by lazy { Note(applicationContext) } // here, so going Home and back keeps it
    private val bannerFile by lazy { filesDir.resolve("banner.json") }
    private val banner by lazy {
        Banner(note).apply {
            try { if (bannerFile.exists()) load(bannerFile.readText()) } catch (e: Exception) { Log.e("PocketPrinter", "can't read banner", e) }
        }
    }
    private val look by lazy { Look(applicationContext) }
    private val issues by lazy { Issues(filesDir.resolve("issues.json")) }
    private val version by lazy { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }
    private var shared by mutableStateOf<Uri?>(null) // a picture sent from another app

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        printing.catchCrashes()
        window.addFlags(FLAG_KEEP_SCREEN_ON) // a sleeping phone could cut a print short
        if (savedInstanceState == null) takeShared(intent)
        banner.items.isEmpty() // loads the saved banner and note now, since they can't be loaded inside the snapshotFlows below
        // Saves by itself, half a second after the last change
        lifecycleScope.launch { snapshotFlow { note.page() }.drop(1).collectLatest { delay(500); withContext(Dispatchers.IO) { note.store.write(it) } } }
        lifecycleScope.launch { snapshotFlow { banner.toJson() }.drop(1).collectLatest { delay(500); withContext(Dispatchers.IO) { bannerFile.writeSafely(it) } } }
        setContent {
            AppTheme(look, ::setBars) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var screen by rememberSaveable { mutableStateOf("home") }
                    LaunchedEffect(shared) { if (shared != null) screen = "photo" }
                    LaunchedEffect(screen) { if (!printing.busy) printing.message = "" }
                    BackHandler(screen != "home") { screen = if (screen == "issues") "settings" else "home" }
                    if (screen == "banner") BannerScreen(printing, banner) { screen = "home" }
                    else if (screen == "note" || screen == "stickers") NoteScreen(printing, note, screen == "stickers", { screen = "home" }) { screen = "notes" }
                    else Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp)) {
                        when (screen) {
                            "photo" -> PhotoScreen(printing, shared, { shared = null }) { screen = "home" }
                            "notes" -> MyNotesScreen(note, { screen = "home" }) { screen = "note" }
                            "templates" -> TemplateScreen(note, { screen = "home" }) { screen = "note" }
                            "settings" -> SettingsScreen(printing, look, version, { screen = "home" }) { screen = "issues" }
                            "issues" -> IssuesScreen(issues, version, printing::lastError) { screen = "settings" }
                            else -> HomeScreen(printing) { screen = it }
                        }
                    }
                }
            }
        }
    }

    private fun setBars(dark: Boolean) {
        val style = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { dark }
        enableEdgeToEdge(style, style)
    }

    override fun onStop() {
        note.store.write(note.page())
        bannerFile.writeSafely(banner.toJson())
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    private fun takeShared(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) shared = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    }

    override fun onDestroy() {
        printing.printer.close()
        super.onDestroy()
    }
}

@Composable
fun HomeScreen(printing: Printing, open: (String) -> Unit) {
    val connected by printing.printer.connected.collectAsState()
    val status by printing.printer.status.collectAsState()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Pocket Printer", fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!connected) Button(printing::connect, enabled = !printing.busy) { Text("Connect") }
            else Text(status?.let { "🔋 ${it.battery}%" } ?: "Connected")
            TextButton({ open("settings") }, Modifier.semantics { contentDescription = "Settings" }, contentPadding = PaddingValues(4.dp)) { Text("⚙️", fontSize = 24.sp) }
        }
    }
    val warning = when {
        status?.noPaper == true -> "Close the lid and check the paper"
        status?.hot == true -> "The printer is hot. Give it a minute"
        else -> printing.message
    }
    if (warning.isNotEmpty()) Text(warning)
    Row(Modifier.height(212.dp), Arrangement.spacedBy(12.dp)) {
        Tile("🖼️", "Photo", Modifier.weight(1f).fillMaxHeight()) { open("photo") }
        Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
            Tile("📝", "Note", Modifier.weight(1f).fillMaxWidth()) { open("note") }
            Tile("💬", "Templates", Modifier.weight(1f).fillMaxWidth()) { open("templates") }
        }
    }
    Row(Modifier.height(120.dp), Arrangement.spacedBy(12.dp)) {
        Tile("⭐", "Stickers", Modifier.weight(1f).fillMaxHeight()) { open("stickers") }
        Tile("🎉", "Banner", Modifier.weight(1f).fillMaxHeight()) { open("banner") }
    }
    Tile("📚", "My notes", Modifier.fillMaxWidth().height(110.dp)) { open("notes") }
}

@Composable
private fun Tile(icon: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick, modifier, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(icon, fontSize = 34.sp)
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Back arrow and title, the same on every screen but Home. */
@Composable
fun TopRow(title: String, back: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    TextButton(back) { Text("←", fontSize = 26.sp) }
    Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
}

/** Paper that comes out for [dots], with what's fed at the end, in whole centimetres. */
fun paperNeeded(dots: Int) = (dots / 80f + 1).roundToInt()

@Composable
fun Darkness(printing: Printing) {
    Text("Darkness: ${printing.darkness}")
    Slider(printing.darkness.toFloat(), { printing.darkness = it.roundToInt() }, valueRange = 0f..6f, steps = 5, enabled = !printing.busy)
}

@Composable
fun PrintProgress(printing: Printing) {
    if (printing.busy) LinearProgressIndicator({ printing.progress }, Modifier.fillMaxWidth())
    if (printing.message.isNotEmpty()) Text(printing.message)
}

/** Darkness and the Print button with the paper needed, for screens that aren't an [Editor]. */
@Composable
fun PrintControls(printing: Printing, height: Int, print: () -> Unit) {
    Darkness(printing)
    Button(print, Modifier.fillMaxWidth().height(56.dp), enabled = !printing.busy) { Text("Print (${paperNeeded(height)} cm of paper)", fontSize = 18.sp) }
    PrintProgress(printing)
}
