package app.maparound.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceIdiomPad

/**
 * iOS doesn't say: points per inch by the kind of device. iPads 132 (an iPad mini 163, told by
 * its 744-point side), iPhones drawn at 3× about 153 (458–460 pixels an inch), at 2× 163.
 */
@OptIn(ExperimentalForeignApi::class)
actual fun dpPerInch(): Double {
    val screen = UIScreen.mainScreen
    return if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) {
        val side = screen.bounds.useContents { minOf(size.width, size.height) }
        if (side == 744.0) 163.0 else 132.0
    } else {
        if (screen.scale >= 3.0) 153.0 else 163.0
    }
}

/** How many keep the screen on: it may go off when the last one lets go. */
private var holders = 0

@Composable
actual fun KeepScreenOn() {
    DisposableEffect(Unit) {
        holders++
        UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose {
            holders--
            if (holders <= 0) {
                holders = 0
                UIApplication.sharedApplication.idleTimerDisabled = false
            }
        }
    }
}
