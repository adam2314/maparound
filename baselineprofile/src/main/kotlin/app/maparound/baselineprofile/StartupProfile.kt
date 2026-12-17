package app.maparound.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * The phone app's baseline profile: what runs from a cold start to the map drawn, moving the map
 * about, and opening the main screens (search, layers, the bottom tabs). Labels are matched in
 * English and Hebrew; a screen that isn't found is skipped. Run on Android 13+ (an emulator will
 * do) with the location permission granted first, so its question doesn't stop the journey.
 */
@RunWith(AndroidJUnit4::class)
class StartupProfile {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = targetPackage(), maxIterations = 6, stableIterations = 2) {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(LAYERS), WAIT_MS)
        moveTheMap()
        // Search opens with the keyboard: the first Back may only close that.
        if (tap(label("Search places", "חיפוש מקומות"))) {
            repeat(2) { if (!device.hasObject(LAYERS)) device.pressBack() }
            device.wait(Until.hasObject(LAYERS), WAIT_MS)
        }
        tap(LAYERS)
        for (tab in listOf(text("Overlays", "שכבות־על"), text("Data", "נתונים"), text("Terrain", "תבליט"))) tap(tab)
        device.pressBack()
        device.waitForIdle()
        for (tab in listOf(text("Library", "ספרייה"), text("Party", "קבוצה"), text("Offline", "אופליין"), text("Sensors", "חיישנים"))) tap(tab)
        tap(text("Map", "מפה"))
        moveTheMap()
    }

    /** Drags the map a few ways: tiles made, drawn and labelled. */
    private fun MacrobenchmarkScope.moveTheMap() {
        val w = device.displayWidth
        val h = device.displayHeight
        repeat(2) {
            device.swipe(w / 2, h / 2, w / 4, h / 3, 25)
            device.waitForIdle()
            device.swipe(w / 4, h / 3, w * 3 / 4, h / 2, 25)
            device.waitForIdle()
        }
    }

    private fun MacrobenchmarkScope.tap(what: BySelector): Boolean {
        val found = device.wait(Until.findObject(what), WAIT_MS) ?: return false
        found.click()
        device.waitForIdle()
        return true
    }

    private fun targetPackage(): String =
        InstrumentationRegistry.getArguments().getString("targetAppId") ?: "app.maparound.bench"

    private companion object {
        const val WAIT_MS = 5_000L

        fun label(vararg names: String): BySelector = By.desc(either(names))
        fun text(vararg names: String): BySelector = By.text(either(names))
        private fun either(names: Array<out String>) = Pattern.compile(names.joinToString("|") { Pattern.quote(it) })

        /** The map's Layers button: the map screen is showing. */
        val LAYERS = label("Map layers", "שכבות מפה")
    }
}
