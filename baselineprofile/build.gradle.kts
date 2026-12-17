// Makes the phone app's baseline profile (docs/PERFORMANCE_PLAN.md, 6): a Macrobenchmark test that
// drives the app's "profiling" build through a start and the main screens and records what ran.
// The result goes in app/src/main/baseline-prof.txt; Play compiles that code ahead of time on
// install, so the first starts don't run it interpreted. How to run it: baselineprofile/README.md.
plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.maparound.baselineprofile"
    compileSdk = 36

    defaultConfig {
        // Recording a profile needs Android 9 (rooted) or 13.
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"
    // The test drives another app (app.maparound.bench) from its own process.
    experimentalProperties["android.experimental.self-instrumenting"] = true

    buildTypes {
        create("profiling") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test:runner:1.6.2")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.3.3")
}
