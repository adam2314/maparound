# Performance: what's left (plan)

Status (2026-12-17):
- The review of 2026-12-13 fixed the contained items: start with many tracks, one read per tile,
  long recordings, the walking glide, the compass in landscape, online tile requests, background
  loops and the style made off the main thread (see CHANGELOG.md, "Not released yet").
- The items below were found then and are all done now (2026-12-17). Each one says what was
  changed and how it measured. Still open: item 4 needs a check on a real radio.

## How to measure

- **Benchmark build:** `:app:assembleBenchmark` builds a shrunk, release-like app signed with
  the debug key. It installs as `app.maparound.bench` next to the debug app and is profileable
  from adb (app/src/benchmark/AndroidManifest.xml).
- **Start time:** `adb shell am start -W -a android.intent.action.MAIN -c
  android.intent.category.LAUNCHER -n app.maparound.bench/app.maparound.MainActivity`
  (TotalTime). Before each run, use `am force-stop` and `cmd package compile -f -m speed-profile`.
- **Main-thread freezes:** count logcat's `Choreographer: Skipped N frames` after a start or
  while moving.
- **CPU per thread:** `/proc/<pid>/task/*/stat` (utime + stime), read before and after a fixed
  time.
- **On the PC:** the tests in shared/src/androidUnitTest/.../shared/TileCostTest.kt run only when
  asked:
  - `PERF=1`: recording line, GPX reading and style building costs
  - `MAP_FILE=<path to a .map>`: tile sizes and times per zoom
- **Emulator on this PC:**
  - The disk is nearly full. Start the emulator with
    `-no-snapshot -feature -QuickbootFileBacked`.
  - Stop the Gradle daemon before starting the emulator. The two together run out of memory.
- **Run each comparison as A/B:** alternate the old and new APKs, 5 runs each. Single runs vary
  by ±30%.

## Worth doing first

### 1. MapScreen is redrawn as a whole at every GPS fix

- **Where:** shared/src/commonMain/kotlin/app/maparound/ui/MapScreen.kt:588 reads `location` in
  MapScreen's own scope.
- **Why it's slow:** every fix (once a second, more in a car) recomposes the whole screen. Most of
  the screen's parts are written inside it and aren't skippable, so they all run again.
- **Fix:**
  - Read the location only where it's used: the location dot, the follow camera, the info bar and
    the distance labels.
  - Pass those places `{ location }` or a `State`, not the value.
  - Pull the parts that use it into their own composables. That also helps keep MapScreen under
    10,000 dex code units: past that, Android doesn't compile it (it ran interpreted, with a
    VerifyError, at 19,701). Check with dexdump's "insns size".
- **Measure:** skipped frames and main-thread CPU while a GPX is played back as fixes; Layout
  Inspector's recomposition counts.
- **Done:**
  - Local composable functions have no recomposition scope of their own, so a read in Cards,
    MapTop or MapPanels counted as MapScreen's. The screen now reads only slow-changing derived
    states (navigating, recording, in a party, a replay open). Effects collect the location and
    the recording with `snapshotFlow`. What shows them reads them in an `OwnScope { }` of its
    own: the speed, the banner, the recording bar, the navigation panel, the tools and the 3D
    view.
  - Root.kt redrew everything at each fix while navigating (it read the whole navigation state).
    It now reads a derived "navigating".
  - Measured on the emulator with a temporary counter, 1 fix a second: 40 fixes took MapScreen's
    recompositions from 61 to 0. Recording (20 fixes): 0. Navigating (20 fixes): 24 before, 0
    after.
  - MapScreen is 8,640 dex code units (8,767 before).

### 2. Party replay redraws the whole screen 25 times a second

- **Where:** MapScreen.kt:524–532, with the frame length REPLAY_FRAME_MS = 40 at MapScreen.kt:2022.
- **Why it's slow:** each frame changes `PartyReplay.state`, which MapScreen collects. So the
  whole screen recomposes, and the effect at MapScreen.kt:518–523 rebuilds every party's markers,
  trails and marks.
- **Fix:**
  - Collect the replay in one effect, outside composition.
  - Send only the replayed member's marker and trail per frame. The marks don't move.
- **Done:** the parties go to the map outside composition (`partiesOnMap`): the marks only when
  the parties change, the trails with a half-minute clock and the replayed member, the markers at
  each frame. The replay's own effects are in `ReplayOnMap`, which reads only what changes seldom.

### 3. The watch is sent the state about once a second with no watch paired

- **Where:** app/src/main/java/app/maparound/watch/PhoneWatchLink.kt:44–51.
- **Why it's slow:** while recording or navigating on the move, the distances the watch shows
  change every few seconds. Each change (up to one a second) is put in a data item, even if no
  watch has ever been paired.
- **Fix:**
  - Publish only while a node with the watch app is connected (CapabilityClient).
  - Send the latest state when one connects.
  - The doc comment at the top says the item "just waits for one". Keep that behaviour: the
    watch should get the current state as soon as it connects.
- **Done:** the watch app declares the capability `maparound_watch` (wear/src/main/res/values/
  wear.xml). The phone publishes only while a watch with it is reachable, and the latest state as
  soon as one is. A watch with an older watch app gets nothing until its app updates.

### 4. Meshtastic keeps trying to connect, every 5–60 s, forever

- **Where:** app/src/main/java/app/maparound/party/MeshtasticTransport.kt:86–96 (`connect`) and
  108–113 (`retryLater`).
- **Why it's costly:**
  - `connectGatt(..., autoConnect = false)` is a direct connect: Android scans hard for up to
    about 30 s each time.
  - With the radio off or out of range, that comes back every minute for as long as the party
    is on.
  - With Bluetooth off, it polls the adapter instead of waiting.
- **Fix:**
  - After a few tries, switch to `autoConnect = true`, Android's low-power background connect,
    and stop the timer.
  - With Bluetooth off, wait for `BluetoothAdapter.ACTION_STATE_CHANGED`.
- **Check on a real radio** that the reconnect after going out of range stays as fast.
- **Done (not yet checked on a radio):** 3 direct tries, 5 s apart and growing, then
  `autoConnect = true` at once, with no timer. An auto connect that fails within 5 s (the radio
  forgot the bond, say) waits a minute before the next. With Bluetooth off it waits for
  `ACTION_STATE_CHANGED`, then starts again with direct tries.

### 5. Map symbol images are made again after every style load

- **Where:** app/src/main/java/app/maparound/map/gl/AndroidNativeMap.kt:91–95 (the
  missing-image listener) and app/src/main/java/app/maparound/map/gl/MarkerBitmaps.kt:24 and
  65–68.
- **Why it's slow:** every time a style loads (changing style, layers, language or theme
  options), each symbol is parsed from its SVG again and drawn into a bitmap, on the main thread.
- **Fix:** an `LruCache<String, Bitmap>` in MarkerBitmaps, keyed by the image id. The density is
  fixed per map view. Party markers change with their member, so key them by everything they
  show, or leave them out of the cache.
- **Done:** an 8 MB `LruCache` in AndroidNativeMap, keyed by the image id. Party marker ids
  already name everything they show. A style's symbols are also keyed by the style and the style
  list (`symbolsOf`): two styles draw the same id differently. Checked on the emulator: Topo v2 →
  Osmarender → Topo v2 each showed its own icons.

### 6. No baseline profile

- **Why:** after an install or update, the app runs interpreted or JIT-compiled until Play's
  cloud profiles arrive. Google reports about 30% faster code from the first start with a baseline
  profile shipped in the AAB.
- **Fix:**
  - Add a `:baselineprofile` module (Macrobenchmark) with a start-up journey (open, map shown,
    open Layers).
  - Ship its `baseline-prof.txt`.
  - Measure with the benchmark build.
- **Done:**
  - baselineprofile/ drives the app's new `profiling` build (the benchmark build, not shrunk):
    a cold start, the map dragged about, Search, Layers and its tabs, then the bottom tabs.
  - Its profile is in app/src/main/baseline-prof.txt: 29,594 rules, 5,651 of them MapAround's.
    R8 maps 16,886 of them onto the shrunk app. androidx.profileinstaller puts it in place
    where the app didn't come from Play.
  - How to make it again and measure it: baselineprofile/README.md. It runs through adb, not
    Gradle, so Gradle and the emulator stay apart.
  - Measured on the emulator, benchmark build, 10 cold starts each, compiled as a fresh install:
    1,363 ms to the first frame without the profile, 1,219 ms with it (median, −11%).

## Smaller

All done (2026-12-17):

- **Party asks for network location at the party's rate.** NETWORK_PROVIDER is now asked at no
  more than every 10 s (PartyService), as LocationSource does.
- **3D map textures are converted on the main thread.** MapLibre's callback only hands the
  snapshot over. The waiting worker converts it to RGB_565 (TileTextures).
- **A finished map download is handled on the main thread.** The receiver uses `goAsync()` and a
  thread, for MapDownloader's and RoutingDataRepository's `onDownloadComplete` both.
- **Each tile worker keeps its own sea mask.** `SeaCells` with a key (the maps' paths and dates)
  shares its cells across the workers: at most 24, made outside the lock (SeaMask.kt).
- **The vector tile encoder allocates per feature.** A layer writes its features straight into
  one buffer, reusing its geometry, tags and feature buffers. The cut lines and rings grow in a
  `LongArray` (no boxing). Measured with `MAP_FILE` (Israel, Tel Aviv box): the tiles' bytes are
  the same (CRC32 at z12–16). Allocation per tile went down by about a third (z12: 39 → 25.6 MB,
  z14: 8.9 → 5.8 MB, z16: 1.7 → 1.2 MB).
- **A recording copies its whole point list at every fix.** `PointList` keeps the points in
  chunks of 256: a fix copies only the last chunk. Each fix still gives a new list, so
  LiveMapFeed's identity check holds (PointListTest).
- **Search results have no keys.** Each row is keyed by its source, id, name and place; repeats
  get `#n` (SearchKeysTest).
