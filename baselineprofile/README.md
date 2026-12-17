# Baseline profile

`app/src/main/baseline-prof.txt` lists the code a start and the main screens run. Google Play
compiles it ahead of time when the app is installed or updated, so the first starts don't run that
code interpreted. Elsewhere (an APK installed by hand), androidx.profileinstaller does it after a
start. Make it again after big changes to the start or the map screen.

This module drives the app's `profiling` build: the benchmark build, not shrunk, so the profile
names classes as the source does. The journey is in StartupProfile.kt.

## Making it

On this PC, Gradle and the emulator don't run at the same time (docs/PERFORMANCE_PLAN.md, "How to
measure"), so Gradle's own `connectedCheck` isn't used:

1. Build both APKs, then stop Gradle:
   ```
   ./gradlew :app:assembleProfiling :baselineprofile:assembleProfiling
   ./gradlew --stop
   ```
2. Start an emulator or connect a phone with Android 13 or later. On a phone you use, mind that
   `app.maparound.bench` is replaced, and its data cleared.
3. Install both, and grant the location permission so its question doesn't stop the journey:
   ```
   adb install -r app/build/outputs/apk/profiling/app-profiling.apk
   adb install -r baselineprofile/build/outputs/apk/profiling/baselineprofile-profiling.apk
   adb shell pm grant app.maparound.bench android.permission.ACCESS_FINE_LOCATION
   ```
4. Run it (a few minutes):
   ```
   adb shell am instrument -w -e androidx.benchmark.enabledRules BaselineProfile \
     app.maparound.baselineprofile/androidx.test.runner.AndroidJUnitRunner
   ```
5. Get the profile from the folder it names and put it, as it is, in
   `app/src/main/baseline-prof.txt`:
   ```
   adb pull /sdcard/Android/media/app.maparound.baselineprofile/StartupProfile_generate-baseline-prof.txt app/src/main/baseline-prof.txt
   ```
   It lists the libraries' code that ran too (Compose, MapLibre…), which is wanted: R8 renames all
   of it in the release, the profile with it.

The app should have its offline maps and be somewhere they cover, so the journey makes tiles: the
`app.maparound.bench` app keeps them in `/sdcard/Android/data/app.maparound.bench/files/maps`
(adb can copy a `.map` there), and a `geo:` link opened once puts the map there
(`adb shell am start -a android.intent.action.VIEW -d "geo:32.0790,34.7810?z=15" app.maparound.bench`).

## Measuring it

With the benchmark build installed (`:app:assembleBenchmark`), compare cold starts compiled as
a fresh install without a profile and as one with it:

```
adb shell cmd package compile --reset app.maparound.bench
adb shell cmd package compile -f -m verify app.maparound.bench          # without
# or, with:
adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE \
  -n app.maparound.bench/androidx.profileinstaller.ProfileInstallReceiver
adb shell cmd package compile -f -m speed-profile app.maparound.bench
```

then `am start -W` as docs/PERFORMANCE_PLAN.md says. On the emulator (2026-12-17, 10 starts each,
median): 1,363 ms without, 1,219 ms with (−11%).
