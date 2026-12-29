package home.pocketprinter

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.*

/**
 * Real taps and two-finger gestures, which adb can't do. Install both debug APKs with adb, then:
 * am instrument -w -e do "STEPS" home.pocketprinter.test/home.pocketprinter.PinchCheck. Pictures land in cache/check.
 * STEPS: "tap x y; pinch x1 y1 x2 y2 X1 Y1 X2 Y2; shot name": a pinch also saves NAME-held, with the fingers still down.
 */
class PinchCheck : Instrumentation() {
    private lateinit var steps: String

    override fun onCreate(arguments: Bundle) { super.onCreate(arguments); steps = arguments.getString("do", ""); start() }

    override fun onStart() {
        startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        SystemClock.sleep(900)
        var pinches = 0
        for (step in steps.split(';').map { it.trim().split(' ') }) {
            val n = step.drop(1).mapNotNull { it.toFloatOrNull() }
            when (step[0]) {
                "tap" -> { val t = SystemClock.uptimeMillis(); send(t, ACTION_DOWN, n); SystemClock.sleep(60); send(t, ACTION_UP, n) }
                "pinch" -> pinch(n, "pinch${++pinches}-held")
                "shot" -> shot(step[1])
            }
            SystemClock.sleep(600)
        }
        finish(Activity.RESULT_OK, Bundle())
    }

    private fun pinch(n: List<Float>, name: String) {
        val t = SystemClock.uptimeMillis()
        send(t, ACTION_DOWN, n.take(2))
        SystemClock.sleep(30)
        send(t, ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), n.take(4))
        for (k in 1..30) { SystemClock.sleep(16); send(t, ACTION_MOVE, (0 until 4).map { n[it] + (n[it + 4] - n[it]) * k / 30 }) }
        SystemClock.sleep(200)
        shot(name)
        send(t, ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), n.drop(4))
        send(t, ACTION_UP, n.subList(4, 6))
    }

    private fun send(down: Long, action: Int, at: List<Float>) {
        val count = at.size / 2
        val ids = Array(count) { i -> PointerProperties().apply { id = i; toolType = TOOL_TYPE_FINGER } }
        val spots = Array(count) { i -> PointerCoords().apply { x = at[i * 2]; y = at[i * 2 + 1]; pressure = 1f; size = 1f } }
        val e = obtain(down, SystemClock.uptimeMillis(), action, count, ids, spots, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        uiAutomation.injectInputEvent(e, true)
        e.recycle()
    }

    private fun shot(name: String) = targetContext.cacheDir.resolve("check").apply { mkdirs() }.resolve("$name.png").outputStream().use {
        uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
