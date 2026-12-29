package home.pocketprinter

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.content.edit

/** All dark enough for white writing on the buttons. */
val COLOURS = listOf(
    "Coral" to Color(0xFFD4503F), "Pink" to Color(0xFFC93A7E), "Purple" to Color(0xFF7B52D3),
    "Blue" to Color(0xFF2F6FDE), "Teal" to Color(0xFF1E7F86), "Green" to Color(0xFF2E8555),
)
val MODES = listOf("Same as phone", "Light", "Dark")

class Look(context: Context) {
    private val prefs = context.getSharedPreferences("settings", 0)
    private val colourState = mutableIntStateOf(prefs.getInt("colour", 0).coerceIn(COLOURS.indices))
    private val modeState = mutableIntStateOf(prefs.getInt("mode", 0).coerceIn(MODES.indices))
    var colour
        get() = colourState.intValue
        set(value) { colourState.intValue = value; prefs.edit { putInt("colour", value) } }
    var mode
        get() = modeState.intValue
        set(value) { modeState.intValue = value; prefs.edit { putInt("mode", value) } }
}

@Composable
fun AppTheme(look: Look, bars: (dark: Boolean) -> Unit, content: @Composable () -> Unit) {
    val dark = if (look.mode == 0) isSystemInDarkTheme() else look.mode == 2
    val seed = COLOURS[look.colour].second
    fun pale(amount: Float) = lerp(seed, Color.White, amount)
    val scheme = if (dark) darkColorScheme(
        primary = pale(.35f), onPrimary = Color(0xFF1A1A1A), background = Color(0xFF141519), surface = Color(0xFF23252B),
        secondaryContainer = lerp(seed, Color.Black, .45f), onSecondaryContainer = Color.White,
        surfaceContainerLow = Color(0xFF1E2025), surfaceContainerHigh = Color(0xFF2A2C33), surfaceContainerHighest = Color(0xFF34363E),
    ) else lightColorScheme(
        primary = seed, onPrimary = Color.White, background = pale(.94f), surface = Color.White,
        secondaryContainer = pale(.76f), onSecondaryContainer = Color(0xFF1C1B1F),
        surfaceContainerLow = pale(.95f), surfaceContainerHigh = pale(.93f), surfaceContainerHighest = pale(.84f),
    )
    LaunchedEffect(dark) { bars(dark) }
    MaterialTheme(scheme, content = content)
}
