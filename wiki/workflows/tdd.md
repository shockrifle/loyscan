# Test-driven development in LoyScan

Every change starts with a failing test. Each commit runs its own tests, and the gate (root `CLAUDE.md`; lint since
#126) runs locally once per PR, before its first push; CI gates the PR's head on every push ([[ci]],
[[2026-11-30-gate-the-head]]).
The rules and why: [[2026-10-12-tdd-and-coverage]]. This page is the how.

## The loop

1. **Pick the next acceptance criterion** of the issue. Criteria are phrased as testable statements; if one isn't,
   rephrase it first (in the issue).
2. **Red.** Write one test for it in the right place (table below) and run only that class:
   `./gradlew testDebugUnitTest --tests '*DetailViewModelTest'`. It must fail, and the failure must name the missing
   behaviour. A compile error means the API doesn't exist yet. Add the bare signature (returning a stub) so the
   test compiles and fails on its assertion.
3. **Green.** Write the least code that passes. Run the class again.
4. **Refactor** with the tests green: names, duplication, moving code to the right layer.
5. Repeat until the criteria are covered.
6. **Commit** with the wiki update, after running the commit's own test classes (`WikiReferencesTest`,
   `PublicSafeRepoTest` and `OldAppIdTest` too when it touches the wiki). Say what the red step was in the message when
   it isn't obvious.
7. **Before the PR's first push**, run the gate (root `CLAUDE.md`) and `./gradlew assembleDebug` once. If coverage
   rose, raise `minBound` in `app/build.gradle.kts` to the new whole percent ([[2026-10-09-coverage-gate-kover]]).
   After that, CI gates every push ([[2026-11-30-gate-the-head]]).

**Bug fix:** step 2 is a regression test that reproduces the bug through the public API. Run it and keep the
failure message for the commit, then fix it. Example: `12357a3` (#14). When the cause isn't known yet, the
`diagnosing-bugs` skill builds that failing test (or another loop that goes red) first ([[agent-skills]]).

**Sweep the class.** Once the cause is known, name the pattern behind it ("navigates from an effect that outlives the
screen", "asserts right after a wait for something else") and search the whole app, or all the tests for a flaky test, for
it before the PR opens. Every place that has it is fixed in the same PR, each place in the app with its own regression
test. If that is too much for one PR, one issue covers all the remaining places and lists them, if they meet the filing
bar ([[CLAUDE]], "GitHub Issues vs this wiki"). The PR's body names the pattern, the
search and what it found, "nothing" included. Why: [[2027-01-01-follow-up-filing-bar]].

Run Gradle as root `CLAUDE.md` says ("Running Gradle as an agent"): a plain `./gradlew …`, alone in its call.

## Seams: where a test looks

A test goes through a **seam**: the public interface where the behaviour is visible without reaching inside. That
means a ViewModel's `state`, a repository's interface, a DAO's queries, a screen's visible nodes and its recorded
`*Directions`, a domain function's return value. Private functions, a class's fields and a fake's internals are
not seams. The test should survive a rewrite of the code behind the seam.

Name the seam before writing the test: when planning an issue, each criterion maps to the test that proves it *and
the seam it goes through* ("a deleted card's photo files are gone → `RoomLoyaltyCardRepositoryTest`, through the
repository's `delete` and `FileCardPhotos.exists`"). If the only seam that can see the behaviour is too shallow
(the bug needs navigation, the seam is one ViewModel), use a deeper layer from the table below, not a hook into
the code.

Checking a side effect directly (the files on disk, a row in the database) is right when that effect *is* the
behaviour, like "no orphaned photo files". It is wrong when the interface could show it: read a repository write
back through the repository, not with SQL.

## Tests that can't fail

- **Tautological.** The expected value is computed the way the code computes it, so the test passes by
  construction: `assertThat(checkDigit(number)).isEqualTo(luhn(number))` with the same algorithm, or an expected
  string built with the same formatting call. Expected values come from an independent source: a literal worked
  out by hand, a vector from the specification or a published example, a made-up number that follows the store's
  rules ([[add-a-catalogue-store]]).
- **Implementation-coupled.** The test breaks when the code is refactored but the behaviour hasn't changed: it
  checks a private helper or the order of internal calls instead of the outcome. A call count on a fake is fine
  when the count is the behaviour: a delete reaches the repository exactly once (`DetailViewModelTest`,
  `deleteCalls`).
- **Never seen red.** A test that was never run against code without the behaviour proves nothing. Step 2 of the
  loop is why every test is seen failing first.

These are the review's findings too (`.claude/commands/review-changes.md`). Adapted from the `tdd` skill in Matt
Pocock's skills collection ([[2026-11-09-adapted-third-party-skills]]).

## Which test for which layer

Paths are under `app/src/test/java/app/bdaniel/loyscan/`, in the same package as the code under test. The table picks
the harness; read the layer's section on the detail page before its first test, since the traps are there.

### Data and logic

Detail and traps: [[test-harnesses-data]].

| Layer | Test | Runner | Example |
|---|---|---|---|
| Domain logic (`domain/`) | Plain JUnit, no Android | default | `domain/cardnumber/CardNumberEngineTest` |
| Mapper (`data/mapper/`) | Plain JUnit on fixture entities | default | `data/mapper/LoyaltyCardMapperTest` |
| Drawing geometry, barcode encoding (`ui/barcode/`) | Plain JUnit on the pure function behind the drawing; barcodes read back with ZXing | default | `ui/barcode/BarcodeLayoutTest`, `BarcodeEncoderTest` |
| A picture's pixels changed (`ui/LogoTreatments.kt`, #240; `ui/LogoBackground.kt`, #252) | A pure function over an ARGB `IntArray`; its `Bitmap` wrapper on real bitmaps | default / Robolectric | `ui/LogoTreatmentsTest`, `ui/LogoTreatmentBitmapTest` |
| DAO / SQL (`data/local/db/`) | Real Room, `Room.inMemoryDatabaseBuilder(…).allowMainThreadQueries()` | Robolectric | `data/local/db/dao/LoyaltyCardDaoTest` |
| DB callbacks (catalogue, photo sweep) | The real callback on a real database, on disk when reopening matters | Robolectric | `data/local/db/CatalogueDatabaseCallbackTest`, `CardPhotoSweepCallbackTest` |
| The database as the app builds it | `DatabaseModule.provideAppDatabase(context)` | Robolectric | `di/DatabaseModuleTest` |
| Schema versions and migrations | The old database built from its exported schema (`testing/ExportedSchemas.kt`), opened through the app's builder | Robolectric (pins: default) | `data/local/db/DatabaseMigrationTest`, `FrozenSchemaTest` |
| Card photos as the app builds them (the `FileProvider`) | `CardPhotosModule.provideFileCardPhotos(context)` | Robolectric | `di/CardPhotosModuleTest` |
| Repository | The real repository over an in-memory database and a real `FileCardPhotos` | Robolectric | `data/repository/RoomLoyaltyCardRepositoryTest` |
| A Wallet pass file (`data/pass/`, #22) | `readPassFile` on a zip built in the test (`testing/Passes.kt`) | default / Robolectric (for `Uri`) | `data/pass/WalletPassTest`, `data/pass/ContentPassReaderTest` |
| Files the app keeps (`data/photos/`) | The real class over a `TemporaryFolder`, on real pixels (`@GraphicsMode(NATIVE)`) | Robolectric | `data/photos/FileCardPhotosTest` |
| Preferences repository | The real DataStore on a `TemporaryFolder` file | default | `data/repository/DataStoreUserPreferencesRepositoryTest` |
| Android's backup agent (#24) | The real agent through `testing/BackupArchive.kt` | Robolectric | `data/backup/LoyScanBackupAgentTest` |
| Device facts (`data/device/`) | The real implementation, facts set through Robolectric's shadows | Robolectric | `DeviceUserCountryTest` |

### Screens and navigation

Detail and traps: [[test-harnesses-ui]].

| Layer | Test | Runner | Example |
|---|---|---|---|
| ViewModel (no route) | A fake repository, Turbine on the `StateFlow`, `MainDispatcherRule` | default | `CardListViewModelTest` |
| ViewModel reading a route | Same, with `SavedStateHandle(route = Detail(…))` | Robolectric | `DetailViewModelTest` |
| A ViewModel's text-field state | Reads and writes seen by `Snapshot.observe` | default | `CardListViewModelTest.theQuery_isComposeState_writtenAndReadBackAtOnce` |
| Screen | `createComposeRule()`, a fake-backed ViewModel, recording `*Directions` | Robolectric | `CardListScreenTest`, `DetailScreenTest` |
| Screen across navigation (leaving and coming back) | The screen in an `AnimatedContent`; `StateRestorationTester` for process death | Robolectric | `ui/PhotoCropScreenTest` |
| Screen in Hungarian | `@Config(qualifiers = "+hu")`, `ShownTexts`, `assertEveryTextIsTranslated` | Robolectric | `CardListScreenTest.inHungarian_everyTextOnTheList_isTranslated` |
| Screen after a configuration change | `LocalConfiguration` and `LocalResources` swapped under the screen | Robolectric | `DetailScreenTest.theCopyToast_readsComposeResources` (#126) |
| Screen at a large font scale | `WithFontScale(2f)`, `assertTextFitsAndDoesNotOverlap` (`testing/Layout.kt`) | Robolectric | `CardListScreenTest.atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps` |
| A screen's colours (what is drawn) | `captureToImage()` pixels, `@GraphicsMode(NATIVE)` | Robolectric | `CardListScreenTest.aTile_isInItsStoresColour` |
| Screen under the system bars | A navigation bar sent with `dispatchApplyWindowInsets` | Robolectric | `CardFormScreenTest.theCropScreen_keepsItsButtonsAboveTheNavigationBar` |
| A screen's window effects (brightness, keep-screen-on, status bar icons, orientation) | `createAndroidComposeRule<ComponentActivity>()`, the effect alone | Robolectric | `ui/ScreenEffectsTest` |
| Screen with a system picker | The picker passed in as a parameter | Robolectric | `ScannerScreenTest`, `CardFormScreenTest` |
| Screen using the camera or a permission | `FakeCameraPermission`, a fake `ScannerCamera`, `FakePhotoCamera` | Robolectric | `ScannerScreenTest`, `CardFormScreenTest` |
| Camera / permission glue (`ui/scanner/`) | The real composable over a fake `CameraOpener` / `FrameReader` | Robolectric (analyzer: default) | `CameraXScannerTest`, `CameraPermissionTest` |
| System pickers and reading what they return (`ui/scanner/`) | A test `ActivityResultRegistry`; the reader's decoders passed in | Robolectric | `PicturePickerTest`, `ZxingCppPictureReaderTest` |
| Another app opened with an intent (`ui/LogoSearch.kt`) | The URL as a pure function; the started intent through `shadowOf(application)` | Robolectric | `ui/LogoSearchTest`, `ui/CardShareTest` |
| Where directions navigate | `TestNavHostController` over the app's routes with empty screens | Robolectric | `AddCardDirectionsTest` |
| App wiring / navigation | `@HiltAndroidTest`, `createAndroidComposeRule<MainActivity>()`, `InMemoryDatabaseModule` | Robolectric + `HiltTestApplication` | `AppNavigationTest` |
| App started by an intent (a share, a widget tap) | As above, with `createEmptyComposeRule()` and `ActivityScenario.launch(intent)` | Robolectric + `HiltTestApplication` | `ShareToLoyScanTest`, `ShareIntentTest`, `WidgetTapOpensCardTest` |
| An activity recreated after process death (#364) | Its saved state, through a `Parcel`, into a new `ActivityController` | Robolectric + `HiltTestApplication` | `AppLockFlowTest` |

### The launcher and the widget

Detail and traps: [[test-harnesses-launcher]].

| Layer | Test | Runner | Example |
|---|---|---|---|
| Launcher shortcuts as Android keeps them (`shortcuts/`, #23) | The real publisher on Robolectric's `ShortcutManager` | Robolectric | `shortcuts/ShortcutManagerCardShortcutPublisherTest`, `shortcuts/CardShortcutIconTest` |
| What starts the widget's updater (#319) | The wired-up app with a fake `CardWidgetRefresher`; the real `LoyScanApplication`, started after a widget is placed | Robolectric (+ `HiltTestApplication`) | `WidgetFollowsCardsTest`, `LoyScanApplicationTest` |
| Glance widget content (`widget/`) | `runGlanceAppWidgetUnitTest` | Robolectric | `widget/CardWidgetContentTest` |
| Glance widget layout on a home screen: a tile's real size (#216) | `WidgetRender`: the real RemoteViews inflated at a real width | Robolectric, `@GraphicsMode(NATIVE)` | `widget/CardWidgetRenderTest` |
| A static RemoteViews layout (the widget picker's preview, #155) | `RemoteViews(…).apply` at a launcher's size, read by pixel | Robolectric, `@GraphicsMode(NATIVE)`, `@Config(sdk = [32])` | `widget/WidgetPreviewTest` |
| Drawables, launcher icon (`res/drawable`, `res/mipmap-anydpi`) | The drawable drawn into a `Bitmap`; a golden PNG for Play's icon | Robolectric | `LauncherIconTest`, `StoreIconTest` |

### The repo, the build and the release

Detail and traps: [[test-harnesses-repo]].

| Layer | Test | Runner | Example |
|---|---|---|---|
| R8 keep rules the app needs | Reads `proguard-rules.pro` against the code | default | `RouteKeepRulesTest` |
| String resources (`res/values*/strings.xml`) | Compares the default and Hungarian `strings.xml` | default | `StringResourcesTest` |
| Rules the tests themselves follow | Reads the test sources | default | `testing/WaitTimeoutsTest` |
| Rules the app's sources follow | Reads `src/main/java` | default | `testing/DesignValuesTest` |
| The release workflow's rules (`.github/workflows/release.yml`) | Reads the workflow and `release-bundle.sh` | default | `ReleaseWorkflowTest` |
| The Tests workflow's wiring (`.github/workflows/tests.yml`) | Reads the workflow through `testing/Workflows.kt` | default | `TestsWorkflowTest`, `DependabotConfigTest` |
| What a CI script decides (`.github/scripts/ci-gate.sh`) | Runs the script in throwaway git repos with a fake `gh` | CI (bash) | `.github/scripts/check-ci-gate.sh` |
| What git keeps out of the repo | Runs `git check-ignore` on made-up paths | default | `GitIgnoreTest` |
| How the build runs the tests (`app/build.gradle.kts`) | Reads the build script's text | default | `TestLoggingTest` |
| Gradle's settings (`gradle.properties`) | Reads the file as `Properties` | default | `GradlePropertiesTest` |
| What the repo publishes (#200) | Reads every file `git ls-files` lists | default | `PublicSafeRepoTest`, `OldAppIdTest` |
| What the wiki names in the code (#222) | Reads every wiki page | default | `WikiReferencesTest` |
| Play's texts (`play/`): the listing, the privacy policy, App content | Reads the texts; each claim names its tests | default | `StoreListingTest`, `PrivacyPolicyTest`, `AppContentTest` |
| The release build (version scheme, signing) | Runs the build and reads the APK, the AAB and the logs | CI (bash) | `.github/scripts/check-release-build.sh` |
| An interactive wizard (`scripts/`) | Runs the wizard with piped answers in a sandbox | CI (bash) | `.github/scripts/check-release-wizard.sh` |
| The minified (R8) app, end to end | UiAutomator against the `smoke` build, by hand: `./gradlew connectedSmokeAndroidTest` | device (AndroidJUnitRunner) | `MinifiedAppSmokeTest` |
| A build type's identity (ID, name, icon, version name) | Robolectric's package manager for debug; the APK and a device for the others | Robolectric | `AppIdTest` |

Robolectric means `@RunWith(AndroidJUnit4::class)`. Keep end-to-end tests few, one per user flow; behaviour
details belong in the per-layer tests.

## Naming and shape

- Class: `<ClassUnderTest>Test`. Method: `subject_condition_expectedResult` or `behaviour_inPlainWords`, e.g.
  `getByIdWithStore_unknownId_emitsNull`, `clickingACard_navigatesToItWithItsStoreColor`.
- One behaviour per test, arranged as arrange / act / assert with blank lines between them. Assertions use Truth
  (`assertThat`), and `Flow`s are tested with Turbine (`flow.test { awaitItem() … }`).
- A regression test is named after the behaviour; a `// #N` comment links the issue.

## Fixtures and doubles

Shared helpers are in `testing/`; what each fake and helper does beyond its KDoc, and the traps: [[test-doubles]].
- **Fixture builders**, `aLoyaltyCard()`, `aStore()`, `aStoreEntity()`, `aLoyaltyCardEntity()`: every field has a
  default, so a test names only what it is about. Add a builder when you add a model. Use example data only,
  never real stores.
- **Fakes**, e.g. `FakeLoyaltyCardRepository`: a fake implements the real interface *and its edge cases*. For example,
  `getByIdWithStore` emits `null` for a missing id, as Room does. A failure the code must survive is a switch on the
  fake (`addFailure`), and a call in progress a gate (`addGate`). When you change an interface's contract, change the
  fake in the same commit. No mocking library.
- **A ViewModel restored after its activity was destroyed** is built from a **snapshot** of the handle
  (`SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })`), taken where the activity would save its
  state, not from the same handle: a write made after that point never reaches the restored ViewModel on a device, but
  would through a shared handle ([[2026-11-11-restored-form-saved-a-duplicate]], #99). For a form whose Save was tapped,
  that point is after `save()` returns and before the save ends, held by the fake's `addGate` / `updateGate`
  (`snapshotWhileTheSaveRuns`, #141).

Make code testable through constructor parameters, not test hooks. Pass a ViewModel and `*Directions` into
screens, and an `Executor` into callbacks. See [[testing-seams]].

## Running and reading coverage

- `./gradlew testDebugUnitTest`: all tests, in one JVM (parallel forks were measured and saved no time:
  [[2026-12-01-no-parallel-test-forks]]). Report: `app/build/reports/tests/testDebugUnitTest/index.html`.
  A failing test prints `Class > method FAILED` and, on the one indented line under it, its exception's class and
  message, with no stack trace: read the failure there before opening the report (#262, `TestLoggingTest`). The
  message's line breaks show as ` ⏎ `, so a multi-line Compose assertion keeps its `Reason:` on that line
  (`Failed to inject touch input. ⏎ Reason: Expected exactly '1' node but could not find any node that satisfies: …`):
  an agent shell's output filter keeps only the first indented line under `FAILED` (#280). A failing `@BeforeClass`
  prints as `Class > classMethod FAILED`; a failure Gradle reports on a suite rather than a test (a crashed test
  worker) prints once, as `Gradle Test Run :app:testDebugUnitTest FAILED` and the process's exit value. The printed
  lines were checked by hand on 2026-12-03, on throwaway tests: a Compose tap on a missing node, a three-line message, a
  throwing `@BeforeClass`, a worker that halts, and a second run reusing the configuration cache. If a message is still cut, the filter's
  last line says how to see all of it, or read the XML under `app/build/test-results/testDebugUnitTest/`.
  A repeated command reuses Gradle's configuration cache, so the second run of the same `--tests` filter starts
  faster ([[2026-12-01-gradle-caches]]).
- `./gradlew koverVerify`: the coverage gate (it runs the tests too). `./gradlew check` runs it as well.
- `./gradlew lintDebug`: Android lint; an error fails it, and the gate and CI include it (#126).
- `./gradlew koverHtmlReportDebug`: line-by-line report at `app/build/reports/kover/htmlDebug/index.html`. Red
  lines are untested. Look at them before deciding a test is "done".
- More on the commands and the test libraries: [[build-and-run]] → Tests. CI runs the same gate on every PR,
  as a merge gate, and on `master`: [[ci]].
