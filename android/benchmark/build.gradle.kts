plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

// The app's Macrobenchmark journeys and the generator of its Baseline Profile (docs/android-build.md, "Frame timing").
// They run on a device or emulator joined to a disposable test home, whose join link and control address arrive as
// instrumentation arguments; without them each journey is skipped.
android {
    namespace = "com.getinfinitary.benchmark"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The journeys run on emulators, which Macrobenchmark refuses by default; their timings compare two runs on the
        // same emulator, never a phone's frame budget (docs/android-build.md, "Frame timing").
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    targetProjectPath = ":app"

    // The test home's controls, shared with the app's card journeys.
    sourceSets.getByName("main").kotlin.srcDir("../test-home")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.uiautomator)
    implementation(libs.benchmark.macro.junit4)
}

// The frame journeys' budgets, `frame-budgets.json`: each names a journey and its `frameOverrunMs` percentiles, how far
// past its deadline a frame may run. A run over any budget fails, naming the journey, the percentile and both numbers.
// The budgets hold on the emulator they were measured on and catch regressions there, never a phone's own frame budget
// (docs/android-build.md, "Frame timing").
val checkFrameBudgets = tasks.register("checkFrameBudgets") {
    description = "Fails when a frame journey's recorded percentiles pass its budget in frame-budgets.json."
    val results = layout.buildDirectory.dir("outputs/connected_android_test_additional_output")
    val budgetFile = layout.projectDirectory.file("frame-budgets.json")
    inputs.file(budgetFile)
    doLast {
        val json = groovy.json.JsonSlurper()
        @Suppress("UNCHECKED_CAST")
        val budgets = json.parse(budgetFile.asFile) as Map<String, Map<String, Number>>
        val files = results.get().asFileTree.matching { include("**/*-benchmarkData.json") }.files
        check(files.isNotEmpty()) { "No benchmark results under ${results.get().asFile}" }
        val over = mutableListOf<String>()
        for (file in files) {
            @Suppress("UNCHECKED_CAST")
            val journeys = (json.parse(file) as Map<String, Any?>)["benchmarks"] as List<Map<String, Any?>>
            for (journey in journeys) {
                val name = journey["name"] as String
                val budget = budgets[name] ?: continue
                @Suppress("UNCHECKED_CAST")
                val sampled = journey["sampledMetrics"] as Map<String, Map<String, Number>>
                for ((key, limit) in budget) {
                    val (metric, percentile) = key.split('.')
                    val value = sampled[metric]?.get(percentile)?.toDouble() ?: error("$name recorded no $key")
                    if (value > limit.toDouble()) over += "$name: $key is $value ms, over its budget of $limit ms"
                }
            }
        }
        check(over.isEmpty()) { over.joinToString("\n") }
    }
}
tasks.matching { it.name == "connectedBenchmarkReleaseAndroidTest" }.configureEach { finalizedBy(checkFrameBudgets) }
