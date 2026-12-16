# Performance: what's left (plan)

Status (2026-12-14):
- The review of 2026-12-13 fixed the contained items: start with many tracks, one read per tile,
  long recordings, the walking glide, the compass in landscape, online tile requests, background
  loops and the style made off the main thread (see CHANGELOG.md, "Not released yet").
- The items below were found and checked in the code, but not changed. Each one needs a bigger
  change or a decision. None is started.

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

### 2. Party replay redraws the whole screen 25 times a second

- **Where:** MapScreen.kt:524–532, with the frame length REPLAY_FRAME_MS = 40 at MapScreen.kt:2022.
- **Why it's slow:** each frame changes `PartyReplay.state`, which MapScreen collects. So the
  whole screen recomposes, and the effect at MapScreen.kt:518–523 rebuilds every party's markers,
  trails and marks.
- **Fix:**
  - Collect the replay in one effect, outside composition.
  - Send only the replayed member's marker and trail per frame. The marks don't move.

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

### 5. Map symbol images are made again after every style load

- **Where:** app/src/main/java/app/maparound/map/gl/AndroidNativeMap.kt:91–95 (the
  missing-image listener) and app/src/main/java/app/maparound/map/gl/MarkerBitmaps.kt:24 and
  65–68.
- **Why it's slow:** every time a style loads (changing style, layers, language or theme
  options), each symbol is parsed from its SVG again and drawn into a bitmap, on the main thread.
- **Fix:** an `LruCache<String, Bitmap>` in MarkerBitmaps, keyed by the image id. The density is
  fixed per map view. Party markers change with their member, so key them by everything they
  show, or leave them out of the cache.

### 6. No baseline profile

- **Why:** after an install or update, the app runs interpreted or JIT-compiled until Play's
  cloud profiles arrive. Google reports about 30% faster code from the first start with a baseline
  profile shipped in the AAB.
- **Fix:**
  - Add a `:baselineprofile` module (Macrobenchmark) with a start-up journey (open, map shown,
    open Layers).
  - Ship its `baseline-prof.txt`.
  - Measure with the benchmark build.

## Smaller

- **Party asks for network location at the party's rate.**
  - Where: app/src/main/java/app/maparound/party/PartyService.kt:119–120.
  - Fix: as done in LocationSource, ask NETWORK_PROVIDER at no more than every 10 s. It only
    counts while GPS is silent.
- **3D map textures are converted on the main thread.**
  - Where: app/src/main/java/app/maparound/three/TileTextures.kt:75 turns each snapshot into
    RGB_565 inside MapLibre's callback, on the main thread.
  - Fix: hand the snapshot to the waiting worker and convert it there.
- **A finished map download is handled on the main thread.**
  - Where: app/src/main/java/app/maparound/data/MapDownloader.kt:109–131, called from the
    receiver at :147.
  - What it does there: checks the map's header, renames the file and lists the maps folder
    again.
  - Fix: `goAsync()` and do the work on IO. RoutingDataRepository.onDownloadComplete does the
    same and needs the same fix.
- **Each tile worker keeps its own sea mask.**
  - Where: shared/src/commonMain/kotlin/app/maparound/shared/MapTiles.kt:50. GlTiles.kt:59–64
    makes 2–4 TileServices, each with its own MapTiles.
  - Cost: the sea cells are worked out and held in memory up to 4 times.
  - Fix: share one per set of maps.
- **The vector tile encoder allocates per feature.**
  - Where: shared/src/commonMain/kotlin/app/maparound/shared/mvt/Mvt.kt:74–86 makes a message and
    a ByteArray per feature. :140, :209 and :233 cut lines into `ArrayList<Long>`, which boxes
    every coordinate.
  - Fix: use growable `LongArray`s, and write features straight into the layer's buffer.
  - Measure with `MAP_FILE` in TileCostTest.
- **A recording copies its whole point list at every fix.**
  - Where: shared/src/commonMain/kotlin/app/maparound/tracks/TrackRecorder.kt:37 (`s.points + p`).
  - Cost: small, but it grows to about 36,000 points after 10 hours.
  - Caution: LiveMapFeed tells changes apart by the list's identity (`a === b`). A fix must still
    give a new list, or a version number, for each change.
- **Search results have no keys.**
  - Where: shared/src/commonMain/kotlin/app/maparound/ui/SearchUi.kt:167–168.
  - Fix: `items(results, key = …)`, so rows are kept, not redrawn, when results are re-ranked
    while typing.
