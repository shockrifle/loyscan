# Build and run

A standard Gradle-wrapper project. Coverage tasks come from the Kover plugin; the one custom task, `:app:printVersion`, and the
release and CI scripts are listed in [[scripts/_index|scripts]].

**Gradle runs on JDK 17 or newer** (AGP 9's minimum). Since AGP 9 (#115) Kotlin takes its JVM target (21) from
`compileOptions`, so the JDK that runs Gradle no longer decides the bytecode: a terminal build on JDK 19 works
(checked 2026-11-10), and so does one on JDK 25 (the gate and `assembleDebug`, checked 2026-11-18). Android Studio's
bundled JDK (its `jbr` folder) is a safe choice. CI uses JDK 21. Before #115 any JDK other than 21 failed the build —
[[cli-build-jvm-target-mismatch]].

```sh
export JAVA_HOME="<JDK 17+ folder>"   # optional, e.g. Android Studio's bundled JDK
./gradlew assembleDebug        # build
./gradlew installDebug         # install on the connected device/emulator, as app.bdaniel.loyscan.debug (#322)
adb shell am start -n app.bdaniel.loyscan.debug/app.bdaniel.loyscan.MainActivity
./gradlew testDebugUnitTest                                          # every test, on the JVM
./gradlew testDebugUnitTest --tests "app.bdaniel.loyscan.CardListViewModelTest"   # one class (wildcards work)
./gradlew koverHtmlReportDebug                                       # coverage report (also koverXmlReportDebug)
./gradlew koverVerifyDebug                                           # fail if line coverage is below the minimum
./gradlew lintDebug                                                  # lint; errors fail it, as on CI (#126)
./gradlew check                                                      # tests + lint + coverage gate
./gradlew assembleRelease                                            # the minified (R8) release; signed only with the upload key set up (below)
./gradlew bundleRelease                                              # the AAB for Play, likewise
./gradlew -q :app:printVersion                                       # "<versionName> <versionCode>" as Gradle resolves them
.github/scripts/check-release-build.sh                               # the release checks CI runs (Git Bash): wiki/workflows/ci.md
./gradlew connectedSmokeAndroidTest                                  # on-device smoke test of the R8 build (below)
```

**Release signing** (#74, [[2026-11-17-release-signing-on-ci]]). `release` is signed when three values are set, each
as a Gradle property (in `~/.gradle/gradle.properties`, never in the project) or an environment variable:
`loyscan.upload.storeFile` / `LOYSCAN_UPLOAD_STORE_FILE` (a forward-slash path on Windows: `C:/Users/…`),
`loyscan.upload.storePassword` / `LOYSCAN_UPLOAD_STORE_PASSWORD` (also the key's: PKCS12), `loyscan.upload.keyAlias` /
`LOYSCAN_UPLOAD_KEY_ALIAS`. With none set it's unsigned; with some, every Gradle command fails with *"Release signing is
half set up. Missing: …"*.

On Windows, use `gradlew.bat` or Git Bash. In Git Bash, `./gradlew … 2>&1` piped into a native Windows program hangs
([[gradlew-hangs-in-git-bash]]); filter with Git Bash's own `grep` or `tail`, or don't pipe. `local.properties` (the
SDK path) is git-ignored and must exist locally.

**An agent** runs Gradle as root `CLAUDE.md` says ("Running Gradle as an agent"): an output-filtering hook in its shell
may only handle a plain `./gradlew …`, alone in its call ([[2026-11-30-gate-the-head]]).

`JAVA_HOME` is optional: without it, Gradle uses the first `java` on the `PATH`, which must be 17 or newer (a full
build and the unit tests passed this way on JDK 25, 2026-12-17). To pin the JDK on a machine, set it as `env` in
`settings.local.json` in the `.claude` folder (Claude Code's per-machine settings, git-ignored, never committed, #262),
with a forward-slash path:

```json
{ "env": { "JAVA_HOME": "<JDK 17+ folder>" } }
```

**The configuration cache is on** (`org.gradle.configuration-cache=true` in `gradle.properties`, #266): a run with the
same tasks and arguments as an earlier one reuses its configuration ("Reusing configuration cache"), about 0.5–0.8 s
less per repeated run. The build cache is off. A build-script change that reads state Gradle can't track fails the
build with a configuration-cache problem: read Gradle properties and environment variables through `providers`. Run
without it once with `--no-configuration-cache`. Why and the measurements: [[2026-12-01-gradle-caches]].

**Commit email.** The repo is public, and a commit's author email is public with it. A clone sets a GitHub noreply
address in its own config before the first commit: `git config user.email "<id>+<login>@users.noreply.github.com"`
([[2026-11-23-public-repository]]).

## Device checks

A check on a device (an issue's on-device criterion, the smoke test below) runs on an **emulator or a phone**. Only
these need real hardware:
- scanning a real card with the camera;
- showing a card to a till's scanner;
- behaviour of a particular manufacturer or launcher (its gallery's share, its widget sizes).

Record the kind of device, the Android version and the date with the result. With more than one device connected, name the
target: `adb -s <serial> …`, and for Gradle `export ANDROID_SERIAL=<serial>;` before the command, since
`connectedSmokeAndroidTest` and `installDebug` otherwise run on every connected device. `adb devices -l` lists the serials.

**With TalkBack, on an emulator** (first done for #106, 2026-12-29). An Android 16 Google APIs image has it installed.
- Turn it on with `adb shell settings put secure enabled_accessibility_services
  com.google.android.marvin.talkback/.TalkBackService` and `adb shell settings put secure accessibility_enabled 1`.
  Afterwards, `settings delete` the first and set the second to 0.
- `adb shell input tap` and `input swipe` go past TalkBack straight to the app. Touches made in the emulator's window, or
  sent through its console (`event mouse <x> <y> 0 <1 down, 0 up>`), do reach it: a quick swipe right or left moves to the
  next or previous item, a double tap opens the focused one.
- Read what is focused from a screenshot (the green frame). Don't use `uiautomator dump` or a UiAutomator test meanwhile:
  they suspend accessibility services while they run.

## IDE settings

**Android Studio's `.idea/` folder is not tracked** (#174). Opening the project imports it from Gradle, which writes
`.idea/` afresh; the Gradle build (the wrapper, `gradle/libs.versions.toml`, `app/build.gradle.kts`) is the only
project setup. The files the template had committed held machine-local state (the project JDK's name, the selected
device, import bookkeeping) and nothing shared: the inspection profile was Android Studio's default. Every Android
Studio update rewrote some of them (moving the project JDK from `jbr-21` to `jbr-25` did, 2026-11-18). A clone that
pulls #174's commit across loses the old files from its working tree (git deletes what a commit untracks); a Gradle sync
in Android Studio writes them again.

**Adding a shared IDE file later** (a code style in `.idea/codeStyles/`, a customised inspection profile in
`.idea/inspectionProfiles/`, shared run configurations in `.idea/runConfigurations/`) takes three changes in the same
commit, or the file is ignored, or `GitIgnoreTest` fails:

1. A `!` exception in `.gitignore` after `/.idea/*`, e.g. `!/.idea/codeStyles/`. Keep the rule as `/.idea/*`: git can't
   re-include a file inside a directory that is itself ignored (`/.idea/`).
2. The file's path in `GitIgnoreTest`'s `SHARED_IDE_FILES`, and out of the ignored list in
   `androidStudiosProjectFiles_areIgnored`.
3. A line here saying what the file shares.

`GitIgnoreTest` asks git itself: every `.idea/` path is ignored, and git tracks no file under `.idea/` outside
`SHARED_IDE_FILES`, so a file added with `git add -f` fails the gate too.

## Tests

How to work test-first and which test goes with which layer: [[tdd]]. The same tests and gate run in CI on every
pull request and on `master`: [[ci]].

All tests but one are in `app/src/test/` and run on the JVM, with no emulator. Only the debug variant runs unit tests:
the other build types' test tasks exist but are switched off (`app/build.gradle.kts`, `tasks.withType<Test>`), because
the Compose UI tests need `ui-test-manifest`, a debug-only dependency. Why they exist at all: AGP 9's Compose Preview
tasks ([[dependency-versions]]). HTML report:
`app/build/reports/tests/testDebugUnitTest/index.html`.

**Smoke test of the minified build** (#73, [[2026-11-05-r8-smoke-test-on-a-device]]). It's the one test class in
`app/src/androidTest/`: `MinifiedAppSmokeTest`.
- **What it does.** On a connected device it adds a card by typing (with a new custom store, keeping the scanner's camera
  running for 3 s on the way), opens it, edits it and deletes it. A second test shares a picture of an EAN-13 to
  `ShareActivity` and checks that the card form shows its number (#105); a third checks the smoke app's own ID (#323), a fourth
  that WorkManager's default input merger survives R8.
  All run on the `smoke` build: release's R8 config, signed with the debug key.
- **Needs an unlocked screen.** With the lock screen showing, the first wait fails with none of the app's texts listed
  on screen; the package in front is another app's.
  `adb shell svc power stayon usb` keeps an unlocked phone awake on USB (`svc power stayon false` undoes it).
- **When to run it.** Before a release, and after a change to R8 rules, routes, or a library that ships keep rules.
  CI only builds it.
- **Last run.** 2026-12-29 on an Android 16 emulator (API 36), set to English: all four tests passed (#352). On a
  phone: 2026-12-18, Android 15 (API 35), in English, the three tests there were then passed (#325). The Hungarian run
  wasn't repeated; it last passed on 2026-11-12 (#139). Since #72 the test finds every text it taps by resource name, so the phone's language doesn't matter.
- **How.** `./gradlew connectedSmokeAndroidTest`. The smoke app installs as `app.bdaniel.loyscan.smoke` ("LoyScan Smoke"), so a
  phone's own LoyScan and its cards aren't touched, and it's uninstalled after the run. It also checks the smoke app's
  name and that its version name has no `-debug` (#322).
- **On failure.** The message names the package in front (`android` for a system dialog such as the share resolver,
  [[2026-12-18-smoke-share-hit-the-resolver]]) and lists the app's texts that were on screen, and a screenshot is left
  on the device:
  `adb pull /data/local/tmp/smoke-failure.png`. From Git Bash, prefix the command with `MSYS_NO_PATHCONV=1`, or it
  rewrites the device path.
- **Reading a crash.** The R8 stack trace is obfuscated; retrace it with
  `app/build/outputs/mapping/smoke/mapping.txt`.

Coverage report: `app/build/reports/kover/htmlDebug/index.html`. The gate's minimum, its exclusions and the rule
for raising it: [[2026-10-09-coverage-gate-kover]].

- The first Robolectric test in a run takes a few seconds to start; the rest are quick.
- Libraries: Truth for assertions, Turbine for `Flow`s, kotlinx-coroutines-test (`runTest`, `MainDispatcherRule`).
- Whole-app tests need `@Config(application = HiltTestApplication::class)`, and the Hilt rule must run first
  (`@get:Rule(order = 0)`): `AppNavigationTest`.
- Shared helpers are in `app/src/test/java/app/bdaniel/loyscan/testing/` ([[test-doubles]]). How the code is made
  testable: [[testing-seams]].

## Dependencies

All versions live in `gradle/libs.versions.toml`. Several must move together: Kotlin with KSP and the serialization
plugin; Kotlin, Hilt, the Android Gradle plugin, Gradle and compileSdk as one set; `coroutinesTest` with the coroutines
version the app resolves. The constraints that have bitten before, and what AGP 9 changed in this build:
[[dependency-versions]].

## Logs

Debug builds only: `adb logcat`, via Timber's `DebugTree`. See [[faq]].
