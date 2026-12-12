# Working in this fork

This copy of `infinitary-apps` is a fork of [infinitary-labs/infinitary-apps](https://github.com/infinitary-labs/infinitary-apps).
Its `main` is upstream's latest stable release plus this page, its pointer line in `AGENTS.md` and `release-notes/changes/fork-crew-guide.json`; everything else is upstream's own, as `AGENTS.md` and `docs/` describe.
Read this page first when your work touches `android/`, a fork branch, or a pull request meant for upstream.

## What it holds

1. **Upstream's Android app** under `android/`, package `com.getinfinitary.app`, as the release ships it.
   `docs/android.md` says what it does and where it stands against the iPhone app; `docs/android-build.md` says how it builds, tests and measures its frames.
   The fork's own work improves this app toward the iPhone app's cards and feel, one branch and pull request at a time.
2. **Fixes to Infinitary** found while working, each on its own branch, offered upstream once it is ready.

## The fork's earlier Android app

Before upstream shipped its app, the fork built its own, package `com.getinfinitary.android`, starting from the community port in upstream pull request #421.
It no longer lives on `main`. The branch `inf/android-app` and the tag `fork-android-app-0.1.0` both keep it whole, with its `docs/android-app.md`.
Port a piece from it only into upstream's app, and credit the community port when you do.
A phone that still has the earlier app installed keeps it beside upstream's app, since the two packages differ.

## Fork and upstream

- `origin` is this fork. Add upstream once with `git remote add upstream https://github.com/infinitary-labs/infinitary-apps.git`.
- A new upstream release comes in by merging its tag into `main` (`git fetch upstream --tags`, then merge `vX.Y.Z` on a branch and open a pull request on the fork). Never rebase `main`.
- The fork merges pull requests with merge commits only: a squash would drop upstream's history from `main`.
- Before folding a fix in, check that upstream's `main` has not fixed the same thing already.
- Fix branches still open upstream: `inf/open-upstream-pr-linux-update-password-prompt-4a49` (upstream pull request #824) and `inf/upstream-got-it-after-typed-line` (upstream pull request #827).
- The contribution rules cap open pull requests per account and ask for an issue discussion before a large change (`CONTRIBUTING.md`), so Android work goes upstream as one combined pull request when it is ready, in the maintainer's shape: rebased on upstream's `main`, raised at Careful rigor with its review record, the contributor agreement sentence and release notes under `release-notes/changes/`.
- That pull request leaves out this page, its pointer line in `AGENTS.md` and `release-notes/changes/fork-crew-guide.json`, which exist only for the fork.

## Building and testing the Android app

Install the toolchain inside your task's temporary folder, never the home folder: point `ANDROID_HOME`, `ANDROID_USER_HOME`, `ANDROID_AVD_HOME` and `GRADLE_USER_HOME` there, and name the SDK in `android/local.properties` as `sdk.dir`.
It needs JDK 17 or later (CI uses 21) and, through `sdkmanager`, `cmdline-tools;latest` (an older `avdmanager` has no `pixel_10_pro` profile), `platform-tools`, `emulator`, `platforms;android-37.2` and `build-tools;36.0.0`; `docs/android-build.md`, "Versions", says why the compile level is 37.2.

From `android/`, `./gradlew :kit:build :app:testDebugUnitTest :app:assembleDebug` builds both modules, runs the JVM tests on Robolectric with no emulator, and builds the debug APK at `app/build/outputs/apk/debug/app-debug.apk`.

The app works on Android and is tested on Pixel emulators.
Prove each feature on both of these, x86_64 on KVM, from the same state on each:

| Emulator | Device profile | System image |
| --- | --- | --- |
| A large Pixel | `pixel_10_pro` (1280 x 2856, 480 dpi) | `system-images;android-37.2;google_apis_playstore_ps16k;x86_64` |
| A smaller Pixel | `pixel_7` (1080 x 2400, 420 dpi) | `system-images;android-35;google_apis_playstore;x86_64` |

```sh
avdmanager create avd -n pixel-large -d pixel_10_pro -k "system-images;android-37.2;google_apis_playstore_ps16k;x86_64"
avdmanager create avd -n pixel-small -d pixel_7 -k "system-images;android-35;google_apis_playstore;x86_64"
emulator -avd pixel-large -no-window -no-audio -no-snapshot
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb exec-out screencap -p > "$EVIDENCE/pixel-large-home.png"
```

- The emulator suggests 16 GB of the computer's memory for the large Pixel's image, so run one emulator at a time, reserve it through `infinitary-load-axi run`, and register its stop (`adb emu kill`) with `infinitary-stops-axi` in the same command that starts it.
- Join a disposable home, never the person's own running Infinitary without their consent: `node scripts/phone-test-home.ts <output-json-outside-the-project>` starts one, its control address answers `link` with an `infinitary://join` link, and `adb reverse` gives the emulator the link's port and the control port at 127.0.0.1 (`docs/android-build.md`, "Frame timing").
  A link joins once, and an app still joined to an earlier test home opens that home without asking, so uninstall `com.getinfinitary.app` before each fresh join.
- Keep screenshots and APKs in your task's evidence folder (`$EVIDENCE` above), never in the working copy.
