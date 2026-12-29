package home.pocketprinter

import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** What the finger gestures below act on. Positions are in pixels. */
interface Movable {
    /** Selects what's under [at]. False if there's nothing there. */
    fun grab(at: Offset): Boolean
    fun hasSelection(): Boolean
    fun deselect()
    fun begin()
    fun change(pan: Offset, zoom: Float, turn: Float)
    fun end()
}

/** One finger moves the thing under it. A second finger, anywhere, resizes and turns it. */
suspend fun AwaitPointerEventScope.moveThings(on: Movable) {
    val down = awaitFirstDown()
    var holding = on.grab(down.position)
    if (holding) down.consume()
    var changed = false
    var tapped = true
    try {
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.none { it.pressed }) break
            if (!holding && event.changes.count { it.pressed } > 1) holding = on.hasSelection()
            if ((event.changes[0].position - down.position).getDistance() > viewConfiguration.touchSlop) tapped = false
            if (!holding || (tapped && event.changes.size == 1)) continue // not on anything: let the page scroll
            if (!changed) { on.begin(); changed = true }
            on.change(event.calculatePan(), event.calculateZoom(), event.calculateRotation())
            event.changes.forEach { it.consume() }
        }
    } finally {
        if (changed) on.end()
    }
    if (!holding && tapped) on.deselect()
}

/** The nearest of [targets] to [value], if it's [within] reach. */
fun snap(value: Float, targets: List<Float>, within: Float): Float? =
    targets.minByOrNull { abs(it - value) }?.takeIf { abs(it - value) <= within }

/** Buttons for the selected thing, for when two fingers don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThingButtons(thing: Thing, change: (Thing) -> Unit, delete: () -> Unit, extra: @Composable () -> Unit = {}) {
    Text("Drag to move, use two fingers to resize and turn")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ change(thing.copy(scale = (thing.scale / 1.15f).coerceIn(thing.limits))) }) { Text("Smaller") }
        OutlinedButton({ change(thing.copy(scale = (thing.scale * 1.15f).coerceIn(thing.limits))) }) { Text("Bigger") }
        OutlinedButton({ change(thing.copy(angle = (thing.angle + 15) % 360)) }) { Text("Turn") }
        extra()
        OutlinedButton(delete) { Text("Delete") }
    }
}
