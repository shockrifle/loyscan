# Test doubles and shared test helpers

What is in `app/src/test/java/app/bdaniel/loyscan/testing/` beyond the fixture builders: the fakes, the modules that
replace the app's in `@HiltAndroidTest`s, and the helpers for files, waits and system Back, with the traps each one
exists for. The rules for fixtures and fakes are in [[tdd]] → Fixtures and doubles; the parameters the fakes are passed
through are in [[testing-seams]].

**The switches follow one pattern.** A `…Failure` property makes a call throw, a `…Gate`
(`CompletableDeferred`) holds it until the test completes it, and a list or a count records the calls. The KDoc in each
fake says which it has; only what needs a warning is below.

## Fakes

- **`FakeLoyaltyCardRepository`** and **`FakeStoreRepository`**: each a `MutableStateFlow` you set.
  - With `photos = …` (a `FakeCardPhotos`) an update deletes the photos an edit drops, and a new logo the one it
    replaces, as Room's do, so a test sees which files are left (`CardFormViewModelTest`, #141;
    `StoreLogoViewModelTest`, #252). `FakeLoyaltyCardRepository(stores = …)` saves a new store given to `add` or
    `update` with the card, both or neither, unless its id is taken (#349).
  - `cardLoadGate` holds back `getByIdWithStore`'s first answer. Since #67 an empty fake means the card screen's card is
    gone, so a test of the card *before it has loaded* uses the gate (`DetailScreenTest.notLoadedYet()`).
  - `recordUse` has two gates: `recordUseStartGate` before the write, `recordUseGate` after it, a use written but not
    yet returned (#292).
  - `FakeStoreRepository.add` refuses a store whose id is taken, as Room's plain insert does.
- **`FakeCardPhotos`**: `stored` is the set of photo names that exist, and each kind of file gets a name of its own
  (`staged-1`, `photo-1`, `logo-1`, `cut-1`, `pass-logo-1`, `capture-1`, `imported-1`, …).
  - Only `stage` refuses an SVG (a Uri whose path ends `.svg`); `stageLogo` takes one, as the real ones do (#211).
  - A pick stages then crops asynchronously, so a crop-flow test asserts on `viewModel.state.value` after driving both
    steps (a `getStateFlow` reads back even before Turbine delivers the item), rather than on a Turbine item.
  - It only answers `exists`: the image loader still looks for the file in `files/card_photos/`. A screen test that needs
    the photo to load writes one there with `File.writeOnePixelPng()` and waits for it in the app loader's memory cache,
    idling the main looper (`CardListScreenTest.aCardWithAFrontPhoto_…`); a name with no file there is a photo that
    fails to load (`aFrontPhotoThatCantBeLoaded_…`).
- **`FakeBackup`**, **`FakeDocuments`** and **`FakeCloudBackupSpace`** stand in for `Backup`, `Documents` and the photos
  the Google backup leaves out, in the Settings tests (#19, #24). A document's `contents` are set when it is closed
  (`closed` completes then).
- **`FakeCardWidgetRefresher`** stands in for the placed widget (#11): `hasWidget` says whether there is one, `refreshes` counts
  the redraws (safe to read from another thread), `failNextRefresh` throws once.
- **`FakeCardShortcutPublisher`** stands in for Android's launcher shortcuts (#23): `dynamic` is the long-press menu,
  `pinnedShortcuts` the pinned ones. As Android's: a new dynamic set updates a pinned shortcut of the same card, and a
  disabled one leaves the dynamic set and throws when set or updated until it is enabled. `refusing` is the rate limit.
- **`RecordingShortcutManager`**: Robolectric's `ShortcutManager` that also lists the shortcuts disabled, each with its
  message, and enabled, since Robolectric marks neither on the shortcut (#23). Static, so a test clears it in `@Before`
  (`resetRecording()`).
- **`FakeAuthenticator`** stands in for the app lock's prompt (#20): each prompt waits in `requests` until the test calls
  `answer(recognised)`. **`FakeElapsedTime`** is the lock's time away, and moves only on `advance(by)`.
- **`anAppTask(id)`** (`testing/AppTasks.kt`, #85): one of the app's tasks for `ShadowActivityManager.setAppTasks`, which
  Robolectric leaves empty; every activity has task id 0 there. `shadowOf(task).isExcludedFromRecents` says whether the
  app took it out of Recents. A new one is in Recents, so a test that expects that takes it out first, or it can't fail.

## Modules in every `@HiltAndroidTest`

`@TestInstallIn` swaps these in; the test injects the fake or the database and sets it:
- **`InMemoryDatabaseModule`** for `DatabaseModule`: an empty database.
- **`TemporaryPreferencesModule`** for `PreferencesModule`: a new preferences file per test, since DataStore throws when
  two stores open one file.
- **`FakePictureReaderModule`**, **`FakeAuthenticatorModule`** and **`FakeElapsedTimeModule`**: one singleton of each fake.

## Coroutines and ViewModels

- **`MainDispatcherRule`** for anything that uses `viewModelScope`. A timer in a ViewModel takes its duration as a
  constructor parameter (`ScannerViewModel(hintDelay)`): `advanceTimeBy` tests it in virtual time, and a screen test
  passes `Duration.ZERO`. A timeout around work on another thread fires at once under `runTest`, which jumps virtual
  time ahead whenever the test thread is idle: run the work on the test scheduler behind a `CompletableDeferred`, or
  use `runBlocking` for a test about real threads (`ZxingCppPictureReaderTest`, #79).
- **`ViewModelStore().keep { … }`** (`testing/ViewModelStores.kt`): creates a ViewModel that `clear()` on the store
  clears, as leaving its screen does (`CardFormViewModelTest`, #64).
- **A restored ViewModel** is built from a *snapshot* of the handle, not the same handle: [[tdd]] → Fixtures and doubles.

## Files, waits and Back

- **`testing/PhotoFiles.kt`** writes real PNGs where the app's loader finds them: `writeOnePixelPng()`, `writeWidePng()`
  (2×1, wordmark-shaped, for the logo crop's zoom-out, #151), `writeSolidPng(argb)` in a colour you choose (#240) and
  `writeSquareOnClearPng(argb)`, a square on a clear field for an Outline's ring. The last two encode with
  `Bitmap.compress`, so the test needs `@GraphicsMode(NATIVE)`.
- **`WAIT_TIMEOUT_MS`** (`testing/Waits.kt`, 10 s): the timeout every `waitUntil*` passes; `WaitTimeoutsTest` fails on one
  that doesn't (#59). `pickStore(name)` in the same file waits for a store picker row, then taps it (#217).
- **`pixelOnceDrawn(node, expected, read)`** (`testing/Waits.kt`): a pixel test reads a logo's pixel through it, then
  asserts it is `expected`. It recaptures the node, idling the main looper each try, until the pixel is `expected` or
  `WAIT_TIMEOUT_MS` runs out, and returns the last pixel read, so a wrong drawing still fails naming its colour.
  Waiting for the image loader's memory cache isn't enough: Coil fills it on its own thread before the result reaches
  the main looper, so a capture straight after read the badge's background on CI once (#330). The usual `read` is
  `PixelMap.centrePixel()` or `ringPixel()` (`testing/PhotoFiles.kt`). Its own test, `testing/PixelWaitsTest`, waits the
  full 10 s in its never-drawn case.
- **`SystemBack`** (`testing/SystemBack.kt`): system Back and a tap outside a dialog, for a screen test (#209). Call
  `capture()` in `setContent`; `onTheScreen()` presses Back on the activity's `OnBackPressedDispatcher`, `inTheDialog()`
  on the dialog's own, since a Compose dialog is a window with its own dispatcher (found through Robolectric's
  `ShadowDialog.getLatestDialog()`), and `tapOutsideTheDialog()` sends that window a tap outside its bounds. Each waits
  for idle first: a `BackHandler` enabled by a keystroke is only enabled after the recomposition, so a press straight
  after typing went to the activity (seen while writing it). Espresso isn't a test dependency (`CardFormScreenTest`).
- **`Throwable.rootCause`** (`testing/Throwables.kt`): the innermost cause. A parser test that must tell a rule check
  from a JSON error asserts the root cause is exactly `IllegalArgumentException` (what `require` throws), while a
  JSON error's root is a `SerializationException`, a subclass
  (`CardNumberRulesTest.parse_rejectsInvalidRuleDefinitions`, #115). It holds whether kotlinx-serialization wraps the
  check's exception (1.12) or not (1.13): [[dependency-versions]].
