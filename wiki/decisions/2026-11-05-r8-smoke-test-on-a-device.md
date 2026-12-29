# R8 on release, checked by an on-device smoke test of a debug-signed copy

**Status:** Active · **Date:** 2026-11-05 · **Commits:** cffe39e, eea7cf8

The release build runs R8 (`isMinifyEnabled`, `isShrinkResources`). It is checked in three ways:
- CI builds it on every run that runs the gate (not a wiki-only PR or an already-tested `master` push,
  [[2026-11-23-ci-run-trims]]).
- A JVM test pins the one keep rule the app needs.
- `MinifiedAppSmokeTest`, a UiAutomator test, drives the minified app on a real device. It runs by hand before a
  release, not on CI (#73). (Update 2026-12-29, #352: an emulator counts too. The test needs nothing only a phone has,
  and it passed on an Android 16 emulator.)

## Context

Until #73, release had `isMinifyEnabled = false`, so the app had never run after R8. Every library it uses ships its
own consumer rules: Room, Hilt, kotlinx.serialization, Coil, CameraX, Glance, and zxing-cpp (`-keep class zxingcpp.**`,
[[zxing-cpp]]). What those rules can't cover only shows up when the minified app runs.

## Options considered

- **Where the smoke test runs.**
  - A CI emulator job: fully automatic, but several times the current Actions minutes on a private repo ([[ci]]). (The repo is public since 2026-11-23, so
    minutes are no longer capped; the device choice stands.)
  - A documented manual tap-through: cheapest, but nothing is automated.
  - A local instrumented test, run on a device: **chosen** (decided with the user, 2026-11-05).
- **What the test drives.**
  - Compose's test APIs in `androidTest`: the test APK takes the libraries it shares with the app from the app.
    R8 has stripped the Compose internals those APIs call.
  - UiAutomator, by visible text and content descriptions: **chosen**. It touches none of the app's classes.
  - A separate self-instrumenting `com.android.test` module (the Macrobenchmark pattern): runs in its own process,
    so it needs no smoke-only keep rules. But it adds a second Gradle module to a single-module app.
- **What the test runs against.**
  - `release` itself: it was unsigned until #74, so it couldn't be installed. Since #74 it is signed with the upload
    key, which is for Play and only on the owner's machine and CI ([[2026-11-17-release-signing-on-ci]]).
  - A `smoke` build type (`initWith(release)`, debug-signed, `applicationIdSuffix ".smoke"`): **chosen**.

## Decision

- **`smoke` build type** (`app/build.gradle.kts`): release's R8 config, signed with the debug key, installed as
  `app.bdaniel.loyscan.smoke` beside a real install, so a phone's own cards are never touched. It is
  `testBuildType`, and it is never shipped.
- **Smoke test.** `app/src/androidTest/java/app/bdaniel/loyscan/MinifiedAppSmokeTest.kt` walks through the flow:
  - add a card by typing (a new custom store, then the scanner's camera runs for 3 s, then "Enter manually");
  - the card opens;
  - edit its label;
  - delete it.

  *(Update 2026-12-29: since #188 "Other card" scans first, so the scanner now comes before the new store.)*

  *(Update 2026-11-05, #105: a second test shares a picture of an EAN-13 to the app and checks the card form shows
  its number. The camera's empty frames never make zxing-cpp build a result, so its result classes went unchecked
  under R8. The picture is drawn with the platform's graphics and shared through the app's own FileProvider:
  [[zxing-cpp]] → Quirks, [[tdd]].)*

  *(Update 2026-12-18, #325: the share names `ShareActivity`, since the "Set as store logo" alias made a package-only
  share open Android's resolver: [[2026-12-18-smoke-share-hit-the-resolver]]. #323 added a third test, the smoke app's
  own ID.)*

  *(Update 2026-12-18, #331: a fourth test makes WorkManager's default input merger by name. R8 had removed their
  constructor, so no worker ran and a release widget never loaded: [[2026-12-18-release-widget-input-merger]].)*

  Run it with `./gradlew connectedSmokeAndroidTest` ([[build-and-run]]). The run uninstalls the smoke app
  afterwards.
- **App rules** (`app/proguard-rules.pro`): one, `-keepnames enum app.bdaniel.loyscan.domain.BarcodeFormat`.
  - Navigation finds an enum route argument by its serial name (`Class.forName`).
  - Without the rule, opening the store picker crashed: *"Cannot find class with name
    "app.bdaniel.loyscan.domain.BarcodeFormat?""*. The smoke test's first run found this.
  - `RouteKeepRulesTest` reads every `@Serializable` route in `Navigation.kt` and fails on the JVM if an enum
    argument has no `-keep`/`-keepnames enum` rule.
- **Smoke-only rules.**
  - `app/proguard-smoke-rules.pro` keeps `androidx.tracing.**` and `kotlin.**` in the smoke app. The test runner
    loads them from the app, and R8 had removed them (`NoClassDefFoundError: androidx/tracing/Trace`, then
    `kotlin/LazyKt`). These rules only keep more, so release is unaffected.
  - `app/proguard-smoke-test-rules.pro` has `-dontwarn` for three optional classes AndroidX Test refers to.
- **CI** (`.github/workflows/tests.yml`) runs `assembleRelease compileSmokeAndroidTestKotlin` in its job `release-build` (step "Minified release build", followed by the release checks of #74; beside the tests since #267, [[ci]]):
  R8 must succeed, and the smoke test must compile.
- The unused template `androidTest` dependencies (Espresso, Compose `ui-test-junit4`) were removed.

## Why

- R8 breakage is a runtime failure, so only running the minified app catches it. On its first run, the smoke test
  found a crash no JVM test could see.
- The user chose a device over CI to keep Actions minutes down. (Until #352 this also gave the usual dev setup, a
  physical phone, as a reason.)
- UiAutomator over Compose test APIs: in-process tests of a minified app fail on whatever R8 stripped. Black-box
  driving reduces that to the test runner's own libraries.

## Consequences

- **The smoke test runs by hand, on a device, before a release.** CI only proves that the minified build and the
  test compile. A crash at runtime is caught only when someone runs `connectedSmokeAndroidTest`.
- **The smoke app keeps `kotlin.**` and `androidx.tracing.**`, which release doesn't.** A bug that only appears when
  R8 removes or renames stdlib classes would pass the smoke test.
- **A new enum route argument needs a `-keepnames enum` rule.** `RouteKeepRulesTest` flags it on the JVM.
- **R8's Kotlin-metadata warning.** AGP 8.13.1's R8 warns *"An error occurred when parsing kotlin metadata"* for
  Kotlin 2.3 classes. Only Kotlin reflection reads that metadata, and nothing on the release classpath depends on
  `kotlin-reflect` (checked 2026-11-05). So the warning is harmless today (inferred). Recheck it after an AGP bump,
  or if kotlin-reflect is added. *Rechecked 2026-11-10 (#115):* AGP 9.5.1's R8 doesn't print it for Kotlin 2.4.21
  (release and smoke minification rerun).
- **UiAutomator 2.3.0 missed top-bar nodes after a delete; LoyScan's tree was right (#106).** After a card was deleted,
  UiAutomator sometimes didn't find the title ("Choose store", "Edit store"), Back or Delete on the next store picker and
  Edit store screens, though they were drawn; R8 made no difference. It was reading a stale copy: each time, clearing the
  accessibility cache (`UiAutomation.clearCache`) brought the nodes back. Checked on 2026-12-29 on an Android 16 emulator,
  with a throwaway test that deleted a card and looked for those nodes on both screens (`cffe39e` as a debug build,
  `d8c1820` as the smoke build):

  | App | UiAutomator | Deletes followed by missing nodes |
  |---|---|---|
  | `cffe39e` (2026-11-05) | 2.3.0 | 3 of 6 |
  | `cffe39e` | 2.4.1 | 0 of 6 |
  | `d8c1820` (2026-12-29) | 2.3.0 | 5 of 9 |
  | `d8c1820` | 2.4.1 | 0 of 22 |

  UiAutomator 2.4.0-alpha01 "reduced flakiness from accessibility node staleness on certain UIs by periodically
  invalidating the accessibility cache" ([release notes](https://developer.android.com/jetpack/androidx/releases/test-uiautomator));
  the project moved to 2.4 on 2026-11-10 (`bec6a36`). Why the delete leaves the cache stale wasn't looked into.
- **TalkBack reaches those nodes after a delete (#106).** Checked on 2026-12-29 on an Android 16 emulator with TalkBack
  16.0, debug build of `d8c1820`: in three of three walks, swiping reached Back and "Choose store" on the picker, and
  Back, "Edit store" and Delete on a custom store's Edit store. How: [[build-and-run]] → Device checks.
