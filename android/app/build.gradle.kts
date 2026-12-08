plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.getinfinitary.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.getinfinitary.android"
        // TLS 1.3, which the computer's connection requires, is on from Android 10.
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-experiment"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        // Robolectric reads the app's merged resources, so a test can name a catalog word by its id.
        unitTests.isIncludeAndroidResources = true
    }
    // The task rules' tests replay the fixtures the iPhone's tests replay, recorded from the desktop's own rules, where they live.
    sourceSets.getByName("test").resources.srcDir(rootDir.parentFile.resolve("ios/Infinitary/InfinitaryKit/Tests/InfinitaryKitTests/Fixtures"))
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Remote Login: the phone signs in over SSH to ask its computer for a one-use link (docs/android-app.md, "Joining by its address").
    implementation("org.connectbot:sshlib:2.2.53")
    // The phone's behavior tests run on the JVM against Android's own classes (docs/android-app.md, "Its tests").
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

/**
 * The app reads the iPhone app's own typefaces, icon and card runtime where they live, so Android never holds a second
 * copy that could drift (docs/android-app.md). Its words and colors are generated files the repository's phone generators write.
 */
val repoRoot: File = rootDir.parentFile

abstract class SharedResources : DefaultTask() {
    @get:InputDirectory abstract val fonts: DirectoryProperty
    @get:InputFile abstract val appIcon: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val fontDir = out.resolve("font").apply { mkdirs() }
        fonts.get().asFile.resolve("SpaceGrotesk.ttf").copyTo(fontDir.resolve("space_grotesk.ttf"))
        fonts.get().asFile.resolve("JetBrainsMono.ttf").copyTo(fontDir.resolve("jetbrains_mono.ttf"))
        val icon = out.resolve("mipmap-xxxhdpi").apply { mkdirs() }
        appIcon.get().asFile.copyTo(icon.resolve("ic_launcher.png"))
    }
}

abstract class CardRuntime : DefaultTask() {
    @get:InputDirectory abstract val source: DirectoryProperty
    @get:InputFile abstract val licenses: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val runtime = out.resolve("card").apply { mkdirs() }
        source.get().asFile.listFiles()!!.filter { it.name == "CardHost.generated.js" || it.extension == "woff2" }
            .forEach { it.copyTo(runtime.resolve(it.name)) }
        licenses.get().asFile.copyTo(out.resolve("Font-licenses.txt"))
    }
}

/** The computer's own Settings rules and words, as the iPhone app bundles them: read from that copy so the phone never holds a second. */
abstract class SettingsRuntime : DefaultTask() {
    @get:InputFile abstract val script: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        script.get().asFile.copyTo(out.resolve("settings").apply { mkdirs() }.resolve("SettingsWords.generated.js"))
    }
}

val sharedResources = tasks.register<SharedResources>("sharedResources") {
    fonts.set(repoRoot.resolve("ios/Infinitary/InfinitaryApp/Fonts"))
    appIcon.set(repoRoot.resolve("ios/Infinitary/InfinitaryApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png"))
    outputDir.set(layout.buildDirectory.dir("generated/shared/res"))
}
val cardRuntime = tasks.register<CardRuntime>("cardRuntime") {
    source.set(repoRoot.resolve("ios/Infinitary/InfinitaryApp/CardAssets"))
    licenses.set(repoRoot.resolve("ios/Infinitary/InfinitaryApp/Fonts/Font-licenses.txt"))
    outputDir.set(layout.buildDirectory.dir("generated/shared/assets"))
}

val settingsRuntime = tasks.register<SettingsRuntime>("settingsRuntime") {
    script.set(repoRoot.resolve("ios/Infinitary/InfinitaryApp/SettingsWords.generated.js"))
    outputDir.set(layout.buildDirectory.dir("generated/settings/assets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(settingsRuntime, SettingsRuntime::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(sharedResources, SharedResources::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(cardRuntime, CardRuntime::outputDir)
    }
}
