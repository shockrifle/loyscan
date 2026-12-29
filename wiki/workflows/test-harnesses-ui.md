# Test harnesses: screens and navigation

How a test of a ViewModel, a screen or the wired-up app is set up, and the traps met there. The table that picks a
harness by layer is in [[tdd]] → Which test for which layer; this page is its detail. Paths are under
`app/src/test/java/app/bdaniel/loyscan/`.

## A ViewModel's text-field state

Compose state, not a flow ([[2026-12-19-text-field-state-in-the-viewmodel]]): the change runs inside
`Snapshot.observe(writeObserver = …)` and the read inside `Snapshot.observe(readObserver = …)`, and each observer must
have seen a state object; a `StateFlow`'s `value` reads back as well but is seen by neither. No dispatcher advance,
nothing collected.

## Screen

`createComposeRule()`, a fake-backed ViewModel, recording `*Directions` lambdas, wrapped in
`SharedTransitionLayout { AnimatedVisibility(true) { … } }`. Robolectric's default screen is 320×470dp; a screen
taller than that gets `@Config(qualifiers = "w411dp-h891dp")`.

## Screen across navigation (leaving and coming back)

As above, but the screen sits in an `AnimatedContent` whose other state is an empty `Box`, inside a
`rememberSaveableStateHolder()` provider, as the `NavHost` keeps a back-stack entry's saved state; a
`StateRestorationTester` adds process death. A restore at another size (a rotation) lays the screen out in a `Box`
whose size is a plain `var` read while composing, changed just before `emulateSavedInstanceStateRestore()`; the test
checks the layout really changed (#100).

Examples: `CardListScreenTest.returningFromACard_…`, `ui/PhotoCropScreenTest`.

## Screen in Hungarian

As a screen, with `@Config(qualifiers = "+hu")` (the `+` keeps the class's other qualifiers). `ShownTexts`
(`testing/TranslatedText.kt`) collects every node's text, content description and action labels from all windows as
the test walks the screen through its states, then `assertEveryTextIsTranslated(userData…)` fails on any text that is
neither the fixture's data nor a `values-hu` value (format arguments match anything): an English string left in the
code. `assertSeen` checks a few Hungarian texts written by hand, so a collection that missed a state can't pass
([[add-a-string]], #72).

Examples: `CardListScreenTest.inHungarian_everyTextOnTheList_isTranslated`,
`DetailScreenTest.inHungarian_everyTextOnTheCard_isTranslated` (a toast: `ShadowToast.getTextOfLatestToast()`,
`inHungarian_copyingTheNumber_saysSoInHungarian`); a lazy list composes only the rows on screen, so a long one runs
tall (`"+hu-w411dp-h891dp"`, `StorePickerScreenTest.inHungarian_everyTextOnThePicker_isTranslated`). A state that
needs another route or fixture (a dialog for one card, for none) is its own small test, since a compose rule sets its
content once (`CustomStoreScreenTest.inHungarian_deletingAStoreWithOneCard_saysSo`).

## Screen after a configuration change

As a screen, with `setScreen(wrap = …)` putting it in a `CompositionLocalProvider` of `LocalConfiguration` and
`LocalResources` held in a `mutableStateOf`; the test swaps them for a copy of the configuration with another locale
(`createConfigurationContext(…).resources`), as Compose does on a change it handles, while `LocalContext` stays as it
was. Copy the current configuration: a fresh `Configuration()` loses the screen size the layout reads.

## Screen at a large font scale

As a screen, inside `WithFontScale(2f)` (`testing/Layout.kt`), on Robolectric's default 320dp-wide screen (a class
pinned to `w411dp` gets `@Config(qualifiers = "w320dp-h470dp")` on the test), with `@GraphicsMode(NATIVE)`: in the
default mode every text measures a few pixels wide. `assertTextFitsAndDoesNotOverlap` fails on a text leaf outside the
screen horizontally, one that doesn't all show (a line cut or ellipsized, more lines than allowed) or one overlapping
another text; text-field input is skipped, and `fitsByDesign` names texts meant to ellipsize or auto-size (an
auto-sized text's semantics report its largest size). Horizontal only: a text scrolled below the screen isn't clipped.
`under = hasTestTag(…)` checks only the texts under one node, for an overlay over a screen that keeps its own texts
(the crop screen over the card form), or a dialog, measured against its own window
(`CardFormScreenTest.atFontScale2_onANarrowScreen_theDialogsTextsFit`, #209). The helper is tested on small layouts
(`testing/LayoutTest`) (#108).

Examples: `CardListScreenTest.atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps`, the same test in
`DetailScreenTest`, `CardFormScreenTest`, `StorePickerScreenTest`, `CustomStoreScreenTest`.

## A screen's colours (what is drawn)

As a screen, with `@GraphicsMode(NATIVE)` on the method, so Robolectric draws:
`onNodeWithTag(…).captureToImage().toPixelMap()`, and a pixel clear of text and rounded corners equals a hand-written
colour. A test that the default mode can pass doesn't count: it captures nothing drawn, so see it red with the colour
changed in the code (#178).

## Screen under the system bars

As a screen, with the view it is composed in captured (`LocalView.current` in `setContent` or `wrap`);
`ViewCompat.dispatchApplyWindowInsets(view, WindowInsetsCompat.Builder().setInsets(Type.navigationBars(), Insets.of(0, 0, 0, bar)).build())`
sends it a navigation bar, as the app's edge-to-edge window does on a device, and the test checks the content ends
above it (#108).

Examples: `CardFormScreenTest.theCropScreen_keepsItsButtonsAboveTheNavigationBar`,
`DetailScreenTest.scanMode_andThePhotoViewer_stayAboveTheNavigationBar`.

## A screen's window effects (brightness, keep-screen-on, status bar icons, orientation)

- `createAndroidComposeRule<ComponentActivity>()` with the effect alone in `setContent`, behind a `mutableStateOf` to
  leave composition; pause and resume through `activityRule.scenario.moveToState`.
- The status bar icons are read and set through
  `WindowCompat.getInsetsController(window, decorView).isAppearanceLightStatusBars`, which Robolectric keeps on the
  default SDK. Set the window's starting value opposite to what the test expects: the test activity has no theme of
  its own for the effect to differ from, so a test that starts at the expected value passes without the code. In
  `AppNavigationTest` (`MainActivity`, `enableEdgeToEdge()`) the starting value follows `+night` / `+notnight` (#233).

Examples: `ui/ScreenEffectsTest`, `DetailScreenTest.onALightBrandColour_theStatusBarIconsAreDark`,
`AppNavigationTest.inDarkMode_aLightCard_drawsDarkStatusBarIcons_andBackGivesTheAppsLightOnesBack`.

## Screen with a system picker

As a screen, with the picker passed in: `ScannerScreen(picker = …)`,
`CardFormScreen(photoPicker = { onPicked -> PicturePicker { onPicked(uri) } })`. `hiltImageLoader()` works here:
Robolectric starts the real `LoyScanApplication`, and the entry point builds only the image loader.

## Screen using the camera or a permission

As above, with the hardware passed in: `FakeCameraPermission` and a fake `ScannerCamera` lambda; the card form's
camera app is a `FakePhotoCamera` (`photoCamera = { onResult -> camera.also { it.onResult = onResult } }`), which
answers `take` at once with its `answer`; its `allowed` is the permission as the test sets it, and a return from the
settings is the activity paused and resumed (`createAndroidComposeRule<ComponentActivity>()`,
`activityRule.scenario.moveToState(STARTED)` then `RESUMED`, #97).

## Camera / permission glue (`ui/scanner/`)

The real composable over a fake `CameraOpener` / `FrameReader`; frames are `FakeImageProxy`. A permission request is
answered by a test `ActivityResultRegistry` (`LocalActivityResultRegistryOwner`), the grant and rationale by
Robolectric's shadows.

Examples: `CameraXScannerTest`, `CameraPermissionTest`, `ScanAnalyzerTest`, `ui/PhotoCameraTest` (the registry answers
the permission and the camera app by the input's type; a camera app is an activity with an `IMAGE_CAPTURE` filter on
the shadow package manager).

## System pickers and reading what they return (`ui/scanner/`)

The picker's request and result go through a test `ActivityResultRegistry`, as for the permission; the reader runs
with its decoder and native reader passed in as lambdas.

Examples: `PicturePickerTest`, `ZxingCppPictureReaderTest`, `ui/BackupPickersTest` (the backup's document pickers,
#19).

## Another app opened with an intent (`ui/LogoSearch.kt`)

The URL is a pure function checked against hand-written literals (accents, spaces, `&`). The real launcher is set with
`createComposeRule().setContent { rememberLogoSearch() }`, called in `runOnIdle`, and checked through
`shadowOf(application).nextStartedActivity`; with no app to open it, `shadowOf(application).checkActivities(true)`
makes `startActivity` throw as a device does, and the toast is read with `ShadowToast` (#151). The share sheet
(`ui/CardShare.kt`, #25) the same way: the started intent is the chooser, its `EXTRA_INTENT` the `ACTION_SEND`.

## Where directions navigate

`TestNavHostController` with `ComposeNavigator` and `DialogNavigator`, a `NavHost` of the app's routes with empty
screens; call the `*Directions()` factory and check the back stack.

## App wiring / navigation

- `@HiltAndroidTest` with `createAndroidComposeRule<MainActivity>()` and `InMemoryDatabaseModule`.
- A test that checks a card photo's file is deleted first waits for the photo's load to finish
  (`waitForThePhotoToLoad`: the app's `ImageLoader`, injected, has it in its memory cache): on Windows a file the
  image loader still has open can't be deleted, so the delete failed after the card screen had just loaded it (#10).
  That wait idles the main looper itself (`ShadowLooper.idleMainLooper()`), since Coil delivers its result there and a
  condition that reads no Compose node doesn't pump it.
- Every `waitUntil` passes `WAIT_TIMEOUT_MS` (10 s, `testing/Waits.kt`), text waits through `waitForText`: the 1 s
  default timed out on a slow CI runner (#56).
- After a form's Save, wait for the form to close (`waitForTheCardFormToClose`, `waitForTheStoreFormToClose`) before
  waiting for text it also holds in its fields: otherwise Back can land on the form while the save runs, and leave it
  instead of the screen the test meant to leave (CI run 40681591473; before #64 the save then also opened the card
  over the list). Key that wait on something the form shows until it leaves, such as its title: the custom store form
  drops its fields as soon as its store is deleted.
- Then wait for the text itself, not only for the next screen's title, since a list row can recompose after the title
  shows (#118); the same before tapping a row: the store picker's rows load after its title, so a test taps a store
  with `pickStore` (`testing/Waits.kt`), which waits for the row first (#217).
- After leaving a screen, wait for a text to go (`waitForTextToGo`) rather than `assertDoesNotExist` at once: the
  leaving screen can still show it (#62).
- Before typing into a form opened to edit, wait for one of its fields (`waitForTheCardFormToLoad`,
  `waitForTheStoreFormToLoad`, by test tag), not its title: "Edit card" and "Edit store" show as soon as the form
  knows it is editing, before the card or store has loaded and the fields are drawn (#123).

## App started by an intent (a share, a widget tap)

- As above, but `createEmptyComposeRule()` and `ActivityScenario.launch(intent)`, closed after the test; `onNewIntent`
  through `InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent`, an activity it starts through
  `shadowOf(application).nextStartedActivity`, rotation through `scenario.recreate()`.
- `recreate()` keeps the activity's ViewModels, so it isn't process death. For that, `killedAndReopened` in
  `AppLockFlowTest` saves and destroys one activity through `Robolectric.buildActivity`, passes its state through a `Parcel` and sets up a
  new activity with it. A scenario moved to `CREATED` doesn't save the state either: call the instrumentation's
  `callActivityOnSaveInstanceState` for that (#364).
- What the manifest declares is checked on Robolectric's package manager (`queryIntentActivities`; the permissions
  through `getPackageInfo(…, GET_PERMISSIONS).requestedPermissions`, read from the unit-test merged manifest, so a
  library's permission shows up too: `AppPermissionsTest`, #157). A cold `launch(intent)` is the dead-process case
  (`WidgetTapOpensCardTest`, #11).
- An `activity-alias` launches like an activity when the intent's component names it; a shared picture's bytes come
  from `shadowOf(contentResolver).registerInputStream(uri, …)`, and a test that decodes or crops them needs
  `@GraphicsMode(NATIVE)` on that method (#151).
