# Android build

The Android app lives in `android/`, a Gradle project of two modules.
`android/kit` is a plain Kotlin module that builds and tests on any JVM without Android: the phone's wire contract, its words and the facts it reads.
`android/app` is the Jetpack Compose app, package `com.getinfinitary.app`: whatever needs Android, such as resources, colors, Compose and the web views' assets.

## Versions

The versions live in `android/gradle/libs.versions.toml`, and the Gradle wrapper pins its own release and checksum in `android/gradle/wrapper/gradle-wrapper.properties`.
The build needs JDK 17 or later and an Android SDK named by `ANDROID_HOME`.

- The app runs on Android 10 (API 29) and later, the first release whose System WebView Play updates apart from Android itself.
- It targets API 36, the level Play requires of app updates.
- It compiles against API 37.2, because the Compose release in its bill of materials and `androidx.core` refuse an older one.
- Kotlin, the Android Gradle plugin and Compose's bill of materials (which picks Material 3) are pinned together; a newer Compose release can raise the compile level again.

From `android/`, `./gradlew :kit:build :app:assembleDebug` builds both modules and `./gradlew :app:testDebugUnitTest` runs the app's tests in Robolectric on the JVM, with no device or emulator.
The same run draws each screen's pictures into `android/app/build/outputs/roborazzi/`, since `android/gradle.properties` turns Roborazzi's recording on; no picture is compared with a kept one.
`./gradlew :app:connectedDebugAndroidTest` runs the emulator journeys on a running emulator or a connected phone.
`./gradlew :app:fetchJourneyInputs` builds and downloads every file those journeys read with no device, which the Android check's fill on `main` runs after a passing build so its Gradle cache holds them (`docs/testing.md`, "The Android check on request").

## Journeys that join a test home

`HomesJourney`, `AddressJourney`, `PushJourney`, `GoogleJourney`, `SettingsPagesJourney` and `CardsSwipeJourney` join a disposable test home, so they need a computer: `node scripts/phone-test-home.ts <output-json-outside-the-project>` starts one, and its control address goes to the journeys as the instrumentation argument `control`; a journey without it skips itself.
`SettingsPagesJourney` needs a home started with `--settings` after the file, which gives it the accounts, projects, usage and automations the Settings pages read.
The emulator reaches the computer's own loopback at 10.0.2.2, so the journeys reach the control address, a second home started mid-journey and the home's SSH server there, with no `adb reverse` (`JourneyHome`).
The card journeys (`CardsPlaceJourney`, `CardsNotesJourney`, `CardsDraftsJourney`, `CardsCarriedJourney`) and the frame-timing journeys reach their home through `adb reverse` instead ("Test homes", "Frame timing"): they also run on a phone, where 10.0.2.2 reaches nothing, and open no port mid-run, while the journeys above run only on an emulator and reach ports the home opens as they go.
`AddressJourney` signs in to the home's own `sshd` (`tests/helpers/sshServer.ts`), which needs the system's OpenSSH server, `/usr/sbin/sshd`, on the computer that runs the home.
The Android check's emulator jobs start no test home yet, so there these journeys skip themselves, and the parity ledger marks them run locally, not covered in CI; they run by hand:

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.getinfinitary.app.journeys.HomesJourney,com.getinfinitary.app.journeys.AddressJourney,com.getinfinitary.app.journeys.PushJourney \
  -Pandroid.testInstrumentationRunnerArguments.control=http://127.0.0.1:<port>
```

Each journey forgets every computer, the saved fingerprints and both Keystore keys when it ends, so the next journey in the same run, such as the sample's, starts as a fresh install does.
A link joins once, so each Gradle run takes a fresh test home.

## Generated files

The same generators that write the iPhone app's files write the Android app's beside them, from the same sources, so the two phones never keep a second copy of the contract, the words or the theme.
Each generator's `--check`, which `pnpm check` runs, refuses an Android file out of step with its source, and a merge batch regenerates them as it does the iPhone's (`scripts/batch-regenerate.ts`); `.gitattributes` marks each one generated.
`scripts/phone-android.ts` names where each lands and how the generators write Kotlin.

- `scripts/generate-phone-contract.ts` writes `PhoneContract.generated.kt` in the kit, the Kotlin twin of the Swift contract: its constants, request and change names, limits, addresses, SSH commands and the words its facts are told in.
  It also writes the app's `PhoneCardWords.generated.kt`.
- `scripts/generate-messages.ts` writes each catalog language's `strings.xml`, `res/xml/locales_config.xml`, the kit's `PhoneMessages.generated.kt` and its fills table ("Words").
- `scripts/generate-phone-theme.ts` writes the app's `PhoneTheme.generated.kt` and `PhoneGlanceColors.generated.kt`, the kit's `PhoneColorThemes.generated.kt`, and `launch_background` in `res/values/colors.xml` and `res/values-night/colors.xml`, which Android draws before any Kotlin runs.
- `scripts/generate-phone-cards.ts` writes the card and panel hosts into `android/app/src/main/assets/cards/` with the card fonts.
- `scripts/generate-phone-settings.ts` writes the Settings words bundle, `assets/SettingsWords.generated.js`.
- `scripts/generate-phone-scene.ts` and `scripts/generate-phone-conversation.ts` write the scene's data into the app's assets and the shared fixtures into the kit's and the app's test resources.

The web bundles are built for Chromium 120 (`ANDROID_WEBVIEW_TARGET`), the System WebView a phone has after missing two years of updates.
Where that build matches the iPhone's Safari 18 one byte for byte, git keeps it once.

## Words

Every message reaches Android as a string resource, compiled and checked by Android's own resource compiler, in every language the catalog has; Android picks the language from the phone's own setting or the per-app language setting that `locales_config.xml` offers, and lays Arabic out right to left.

- A resource keeps English's kind in every language: a message English words by count is a `<plurals>` everywhere, so a language that words it one way, as Korean does, gives it one `other` form.
- Each blank is `%N$s`, where `N` is the blank's place in English's sorted blanks, so a translation that reorders its words keeps its fills.
- The count is a blank too: the app writes its digits with ICU, as the desktop's `Intl` does, where Java's `%d` would write Arabic in Arabic-Indic digits the desktop never shows.
- Each message is a function on `PhoneMessages`, such as `` PhoneMessages.`fileCancel`(`name` = name) ``, backquoted because some blanks are Kotlin keywords.
  A word is a getter, never a stored value, because Android changes the app's language without a new process.

The kit cannot see the app's resources, so it reads words through `PhoneWords.source`, which the app sets to `ResourceWords`; `PhoneMessageFills.generated.tsv` gives each message's fills and count in the order the format numbers them, kept out of Kotlin because a table of every message passes the JVM's limit on one method's size.
`android/app/src/test/kotlin/com/getinfinitary/app/PhoneMessagesTest.kt` words every message in every language from the compiled resources and holds it to the catalog, and words every saved fact of the desktop's fixture as the desktop does.

## Test homes

A journey that needs a computer joins a disposable test home: `node scripts/phone-test-home.ts <output-json-outside-the-project>` starts one (`docs/ios.md`, "Disposable verification"), its control address answers `link` with an `infinitary://join` link, and `adb reverse` gives the emulator that link's port and the control address's port at 127.0.0.1.
The journey reads both as instrumentation arguments, `joinLink` and `control`, and skips itself without them.
`KeyboardPinnedJourney`, `KeyboardScrollingJourney`, `KeyboardWaysOutJourney` and `BodyFieldJourney` run this way; the Android check's emulator jobs start no test home yet, so there they skip themselves, and the parity ledger marks them run locally, not covered in CI.
`android/test-home` holds the one copy of the controls (`TestHome`), which both the app's card journeys (`CardJourney` and its parts, under `android/app/src/androidTest`) and the Macrobenchmark journeys compile in.
A link joins once, so each Gradle run takes a fresh test home and a fresh link, and starts with the app uninstalled (`adb uninstall com.getinfinitary.app`): an app still joined to an earlier test home opens that home out of reach without asking to join.
A card journey runs alone by its class:

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.getinfinitary.app.journeys.CardsPlaceJourney \
  -Pandroid.testInstrumentationRunnerArguments.joinLink='infinitary://join?...' \
  -Pandroid.testInstrumentationRunnerArguments.control=http://127.0.0.1:<port>
```

## Frame timing

`android/benchmark` holds the app's Macrobenchmark journeys and the generator of its Baseline Profile.
Each journey joins a disposable test home ("Test homes" above); `revised-scroll-card` raises its cards once, which is one more reason each run takes a fresh one:

```sh
./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.joinLink='infinitary://join?...' \
  -Pandroid.testInstrumentationRunnerArguments.control=http://127.0.0.1:<port>
```

- `idleCrewScene` seeds 24 crewmates through the test home's `scene-drift-card` control, answers the card and measures the scene at rest.
  The scene draws on its own render thread, outside Compose's frames, which `FrameTimingMetric` never sees, so the renderer marks each frame with a `CrewScene#frame` trace section and the journey reads their average, longest and count with `TraceSectionMetric`.
  It starts the app cold each pass: an app process already running when the trace starts records those sections only some of the time.
- `cardSwipe` raises three cards through `revised-scroll-card` and flings the card row, tagged `card-row`, with `FrameTimingMetric`.
- `tasksScroll` seeds 24 crewmates through `scene-drift-card`, answers its card, opens Tasks and flings its list, tagged `tasks-list`, with `FrameTimingMetric`.
- `cardTyping` raises the same three cards through `revised-scroll-card`, types a reply in the shown short card's field, tagged `card-reply`, one key event a character, and fails unless the field then holds the typed words.
- `settingsOpen` opens Settings from the bar and closes it with Back; the sheet is a window of its own, so the journey finds it by its heading.
- `tabSwitch` raises three cards through `revised-scroll-card` and switches between Home and Tasks twice.

Macrobenchmark refuses emulators unless told otherwise, so the module passes `androidx.benchmark.suppressErrors=EMULATOR`.

`android/benchmark/frame-budgets.json` gives each frame journey a budget for how late its frames may run, `frameOverrunMs` at the 90th and 95th percentile.
A journey records a few dozen frames, so its 99th percentile is its slowest frame or two, which a single pause of the emulator moves several times over between runs of the same build; the budgets stop at the 95th.
`:benchmark:checkFrameBudgets` runs after `connectedBenchmarkReleaseAndroidTest` and fails the run when a journey's recorded percentile passes its budget, naming the journey, the percentile and both numbers.
The budgets were measured on an emulator of the `pixel_7` device profile on Android 15, each from the slowest of several runs with about half again as much room, so they catch a regression on that emulator and say nothing of a phone's own frame budget; a change that moves a journey on purpose measures it again and edits its budget in the same change.

`./gradlew :app:generateBaselineProfile` with the same two arguments runs `BaselineProfileGenerator` on the connected emulator and writes `android/app/src/main/generated/baselineProfiles/baseline-prof.txt`, which the release build compiles in through `profileinstaller`.
The app merges the profile into `src/main`, since the repository ignores every `release/` folder.
Commit the regenerated file after a change to the paths it walks: the app's start, joining, Home's cards, the crew scene and scrolling Tasks.
An emulator's timings catch regressions between two runs on the same emulator, never a real phone's frame budget (`docs/android.md`, "Quality without a phone of our own").
