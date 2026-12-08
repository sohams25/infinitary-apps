# Working in this fork

This copy of `infinitary-apps` is a fork of [infinitary-labs/infinitary-apps](https://github.com/infinitary-labs/infinitary-apps).
It builds two things to offer upstream, and everything else in it is upstream's own, as `AGENTS.md` and `docs/` describe.
Read this page first when your work touches `android/`, a fork branch, or the combined pull request.

## What it holds

1. **An Android app** under `android/`: Kotlin and Jetpack Compose, joining a computer the way the iPhone app does and carrying the iPhone app's features with Android's own pieces (`ios/`, `docs/ios.md`).
   It starts from the community port in upstream pull request #421, which its author closed unmerged, so that code is third-party material and keeps its credit.
   Upstream issue #201, "Android", is the accepted discussion it answers.
2. **Fixes to Infinitary** found while working, such as the Linux in-app update and Linux screenshots.

## Where each part lives

Each part is its own branch named `inf/...`, sometimes ending in a short code; `git branch -a --list '*inf/*'` lists them.

| Part | Branch | Files |
| --- | --- | --- |
| Android: joining, cards and talk | `inf/android-app-core` | `android/`, `docs/android-app.md`, `scripts/generate-phone-contract.ts`, `scripts/generate-phone-theme.ts` |
| Android: tasks, Activity, several computers and alerts | `inf/android-app-tasks-activity-computers-and-alerts`, built on the one above | `android/`, `docs/android-app.md` |
| Linux update after a self-restart | `inf/fix-linux-relaunch-pkexec` | `src/main/relaunch.ts`, `src/core/update/linuxInstall.ts` |
| Linux screenshots without Chrome's window | `inf/fix-linux-capture-flash` | `src/main/host/chrome/chromePage.ts`, `docs/task-browser.md` |

`docs/android-app.md`, on the Android branches, says how the app works, what it leaves out and which tests hold each rule.

## Fork and upstream

- `origin` is this fork. Local `main` is upstream's `main` plus the fork's merged parts, this page among them.
- To bring in upstream's newer work, add it once with `git remote add upstream https://github.com/infinitary-labs/infinitary-apps.git`, then `git fetch upstream` and rebase each part onto `upstream/main`.
- Before folding a fix in, check that upstream's `main` has not fixed the same thing already.
- No part opens a pull request of its own upstream: the contribution rules cap open pull requests per account and ask for an issue discussion before a large change (`CONTRIBUTING.md`).
- When every part is done, one combined pull request to infinitary-labs/infinitary-apps carries them all, in the maintainer's shape: rebased on upstream's `main`, raised at Careful rigor with its review record, the contributor agreement sentence, release notes under `release-notes/changes/`, and the community port named as third-party material.
- That pull request leaves out this page, its pointer line in `AGENTS.md` and `release-notes/changes/fork-crew-guide.json`, which exist only for the fork.

## Building and testing the Android app

Install the toolchain inside your task's temporary folder, never the home folder: point `ANDROID_HOME`, `ANDROID_USER_HOME`, `ANDROID_AVD_HOME` and `GRADLE_USER_HOME` there, and name the SDK in `android/local.properties` as `sdk.dir`.
It needs JDK 17 and, through `sdkmanager`, `platform-tools`, `emulator`, `platforms;android-36` and `build-tools;36.0.0`.

From `android/`:

- `./gradlew testDebugUnitTest` runs the JVM unit tests on Robolectric, with no emulator.
- `./gradlew assembleDebug` builds the debug APK at `app/build/outputs/apk/debug/app-debug.apk`.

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
- Join a disposable home, never the person's own running Infinitary without their consent: `docs/android-app.md`, "Building and trying it", says how with `tests/helpers/phoneSecondHomeProcess.ts` and `adb reverse`.
- Keep screenshots and APKs in your task's evidence folder (`$EVIDENCE` above), never in the working copy.
