package app.maparound.ui

import android.content.res.Resources
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap

/** dp are 1/160 inch by name; the screen's measured dpi says how big they really are. */
actual fun dpPerInch(): Double {
    val m = Resources.getSystem().displayMetrics
    val measured = (m.xdpi + m.ydpi) / 2.0 / m.density
    // Some phones report a made-up dpi: then the nominal size.
    return if (measured.isFinite() && measured in NOMINAL_DP_PER_INCH / 1.5..NOMINAL_DP_PER_INCH * 1.5) measured else NOMINAL_DP_PER_INCH
}

private const val NOMINAL_DP_PER_INCH = 160.0

/** How many keep each view's screen on: it goes off when the last one lets go. */
private val holders = WeakHashMap<View, Int>()

@Composable
actual fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        holders[view] = (holders[view] ?: 0) + 1
        view.keepScreenOn = true
        onDispose {
            val left = (holders[view] ?: 1) - 1
            if (left <= 0) {
                holders.remove(view)
                view.keepScreenOn = false
            } else {
                holders[view] = left
            }
        }
    }
}
