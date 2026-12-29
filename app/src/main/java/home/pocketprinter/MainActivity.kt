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
import androidx.compose.ui.graphics.Color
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
    private var shared by mutableStateOf<Uri?>(null) // a picture sent from another app

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.addFlags(FLAG_KEEP_SCREEN_ON) // a sleeping phone could cut a print short
        if (savedInstanceState == null) takeShared(intent)
        // Saves by itself, half a second after the last change
        lifecycleScope.launch { snapshotFlow { note.page() }.drop(1).collectLatest { delay(500); withContext(Dispatchers.IO) { note.store.write(it) } } }
        lifecycleScope.launch { snapshotFlow { banner.toJson() }.drop(1).collectLatest { delay(500); withContext(Dispatchers.IO) { bannerFile.writeSafely(it) } } }
        setContent {
            MaterialTheme(
                lightColorScheme(
                    primary = Color(0xFFE8685C), background = Color(0xFFF5F6FA), secondaryContainer = Color(0xFFFFDAD5),
                    surfaceContainerHighest = Color(0xFFFFE6E2),
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var screen by rememberSaveable { mutableStateOf("home") }
                    LaunchedEffect(shared) { if (shared != null) screen = "photo" }
                    LaunchedEffect(screen) { if (!printing.busy) printing.message = "" }
                    BackHandler(screen != "home") { screen = "home" }
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp)) {
                        when (screen) {
                            "photo" -> PhotoScreen(printing, shared, { shared = null }) { screen = "home" }
                            "note", "stickers" -> NoteScreen(printing, note, screen == "stickers", { screen = "home" }) { screen = "notes" }
                            "notes" -> MyNotesScreen(note, { screen = "home" }) { screen = "note" }
                            "templates" -> TemplateScreen(note, { screen = "home" }) { screen = "note" }
                            "banner" -> BannerScreen(printing, note, banner) { screen = "home" }
                            else -> HomeScreen(printing) { screen = it }
                        }
                    }
                }
            }
        }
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
        Text("Pocket Printer", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (!connected) Button(printing::connect, enabled = !printing.busy) { Text("Connect") }
        else Text(status?.let { "🔋 ${it.battery}%" } ?: "Connected")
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
    TextButton(printing::printTestSheet, enabled = !printing.busy) { Text("Print test sheet (12 cm)") }
}

@Composable
private fun Tile(icon: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick, modifier, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(Color.White)) {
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

/** Darkness, paper needed, and the Print button, the same on every screen that prints. */
@Composable
fun PrintControls(printing: Printing, height: Int, print: () -> Unit) {
    Text("Darkness: ${printing.darkness}")
    Slider(printing.darkness.toFloat(), { printing.darkness = it.roundToInt() }, valueRange = 0f..6f, steps = 5, enabled = !printing.busy)
    Button(print, Modifier.fillMaxWidth().height(56.dp), enabled = !printing.busy) {
        Text("Print (${(height / 80f + 1).roundToInt()} cm of paper)", fontSize = 18.sp)
    }
    if (printing.busy) LinearProgressIndicator({ printing.progress }, Modifier.fillMaxWidth())
    if (printing.message.isNotEmpty()) Text(printing.message)
}
