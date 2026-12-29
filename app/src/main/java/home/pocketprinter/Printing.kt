package home.pocketprinter

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.graphics.Bitmap
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

/** What every screen needs for printing. Tied to the activity, so changing screens doesn't stop a print. */
class Printing(private val activity: ComponentActivity) {
    val printer by lazy { Printer(activity.applicationContext) }
    private val settings by lazy { activity.getSharedPreferences("settings", 0) }

    var busy by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    var message by mutableStateOf("")
    private val level by lazy { mutableIntStateOf(settings.getInt("darkness", 5)) } // 5: chosen from the test sheet
    var darkness
        get() = level.intValue
        set(value) { level.intValue = value; settings.edit { putInt("darkness", value) } }

    /** The latest error in the last day, to go with a problem report. */
    fun lastError(): String {
        val recent = System.currentTimeMillis() - settings.getLong("errorTime", 0) < 24 * 3600_000
        return if (recent) settings.getString("error", "").orEmpty() else ""
    }

    fun catchCrashes() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            // commit, as the app is about to die
            settings.edit(commit = true) { putString("error", "Crash: " + Log.getStackTraceString(e).take(1500)).putLong("errorTime", System.currentTimeMillis()) }
            before?.uncaughtException(thread, e)
        }
    }

    private var pending: (suspend () -> Unit)? = null
    private val permissions = activity.registerForActivityResult(RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) pending?.let(::start)
        else message = "Please allow Nearby devices, so the app can reach the printer"
    }

    fun connect() = run { message = "Looking for the printer..."; printer.connect(); message = "" }

    fun print(picture: Bitmap) = run { send(picture, darkness); message = "Done!" }

    fun printTestSheet() = run {
        send(testSheet(), MAIN_DARKNESS)
        for (other in listOf(1, 6)) { delay(1500); send(darknessStrip(other), other) }
        message = "Done!"
    }

    private suspend fun send(picture: Bitmap, darkness: Int) {
        message = if (printer.connected.value) "Printing..." else "Looking for the printer..."
        printer.print(picture.toRows(), darkness) { message = "Printing..."; progress = it }
    }

    // Android skips the popup when the permission is already there
    private fun run(job: suspend () -> Unit) {
        if (busy) return
        pending = job
        permissions.launch(arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT))
    }

    private fun start(job: suspend () -> Unit) {
        if (busy) return
        busy = true
        progress = 0f
        activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { job() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("PocketPrinter", "failed", e)
                message = e.message ?: "Something went wrong"
                settings.edit { putString("error", e.message ?: e.toString()).putLong("errorTime", System.currentTimeMillis()) }
            } finally {
                busy = false
            }
        }
    }
}
