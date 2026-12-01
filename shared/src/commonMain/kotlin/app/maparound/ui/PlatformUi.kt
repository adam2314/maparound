package app.maparound.ui

import androidx.compose.runtime.Composable

/** Keeps the screen on while this is in the composition (speedometer, [ScreenKeeper]); several may at once. */
@Composable
expect fun KeepScreenOn()

/**
 * How many dp (points on iOS, CSS pixels on the web) an inch of the screen holds, as near as the
 * platform knows: for the map's scale as 1:n ([scaleRatio]).
 */
expect fun dpPerInch(): Double
