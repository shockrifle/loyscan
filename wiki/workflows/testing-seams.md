# Testing seams

How the code is made testable: for each kind of thing a test can't run or control, the parameter or interface it goes
through, and the fake a test passes. The test-first loop and which test each layer gets: [[tdd]]. The layers themselves:
[[architecture]].

Tests run on the JVM (`./gradlew testDebugUnitTest`, see [[build-and-run]]); shared helpers live in
`app/src/test/java/app/bdaniel/loyscan/testing/`. The one exception is the on-device smoke test of the minified build
(`app/src/androidTest/`, `MinifiedAppSmokeTest`): it drives the app from outside with UiAutomator, by visible text and
content descriptions, so it needs no seam in the app ([[2026-11-05-r8-smoke-test-on-a-device]]). The release build's
own configuration (version scheme and signing, #74) is checked by a shell script on CI, through Gradle's resolved values and its
outputs ([[tdd]] → the layer table).

- **ViewModels** are constructed directly with `FakeLoyaltyCardRepository` / `FakeStoreRepository` /
  `FakeUserPreferencesRepository` (each a
  `MutableStateFlow` of domain models)
  and `MainDispatcherRule` in place of `Dispatchers.Main`. A route-reading ViewModel gets
  `SavedStateHandle(route = Detail(…))` from navigation-testing. A text field's text, Compose state in the ViewModel,
  is checked through `Snapshot.observe`'s read and write observers (`CardListViewModelTest.theQuery_isComposeState_writtenAndReadBackAtOnce`).
- **Screens** take the ViewModel and a `*Directions` object as parameters, so a test passes a fake-backed
  ViewModel and lambdas that record navigation (`CardListScreenTest`). What Robolectric can't run is a parameter too:
  `ScannerScreen` takes a `CameraPermission` and a `ScannerCamera` composable lambda, which `ScannerScreenTest`
  replaces with `FakeCameraPermission` and a recording fake ([[barcode-scanner]] → Tests). A system picker is a
  `PicturePicker` parameter, and reading what it returns a `PictureReader` in the ViewModel (`FakePictureReader`); a
  Wallet pass's reading is a `PassReader` (`FakePassReader`, [[wallet-pass-import]]). The
  card form makes one picker per photo side, so it takes a `photoPicker` factory; copying a picked picture in is
  `CardPhotos` (`FakeCardPhotos`, [[card-photos]]). The camera app that takes a card photo is a `photoCamera` factory
  returning a `PhotoCamera` (`FakePhotoCamera`); the real `rememberPhotoCamera` is tested over a test
  `ActivityResultRegistry` (`PhotoCameraTest`).
- **A document the user picks** (a backup archive, #19) is read and written through `Documents` (`data/device/Documents.kt`),
  so a ViewModel test passes `FakeDocuments`; the system pickers are `ExportPicker` / `ImportPicker` parameters of
  `SettingsScreen` ([[backup-and-restore]]).
- **Another app opened for the user** (the browser for "Find a logo online", #151) is a `fun interface LogoSearch`
  parameter, so a screen test passes a recording lambda; the real `rememberLogoSearch` (`ui/LogoSearch.kt`) is tested on
  Robolectric through the started intent, and with `checkActivities(true)` for no browser (`LogoSearchTest`). The share
  sheet for "Share card" (#25) is the same: `fun interface CardShare` (`ui/CardShare.kt`), `CardShareTest`.
- **System Back** is the activity's `OnBackPressedDispatcher`, and a dialog's own while one shows: a screen test
  presses it through `testing/SystemBack.kt` ([[test-doubles]], #209), so a screen's `BackHandler` needs no seam.
- **Layout at a large font scale** is checked through the screen's semantics: `testing/Layout.kt`
  (`WithFontScale`, `assertTextFitsAndDoesNotOverlap`) reads every text node's bounds and text layout, under
  `@GraphicsMode(NATIVE)` so text is measured for real ([[tdd]], [[design-system]], #108).
- **The phone's prompt** (the app lock, #20) is an `Authenticator` (`lock/Authenticator.kt`), so a screen test passes a
  `FakeAuthenticator` and answers its prompts; `@HiltAndroidTest`s get one singleton through `FakeAuthenticatorModule`.
  Time away is an `ElapsedTime` (`FakeElapsedTime`, `FakeElapsedTimeModule`), not the injected `Clock` ([[app-lock]]).
- **Android's launcher shortcuts** (#23) are a `CardShortcutPublisher` (`shortcuts/`), so the updater is tested with
  `FakeCardShortcutPublisher`; the real one is tested on Robolectric's `ShortcutManager` ([[launcher-shortcuts]], [[tdd]]).
- **The placed widget** (#11) is a `CardWidgetRefresher` (`widget/`): `FakeCardWidgetRefresher` in `CardWidgetUpdaterTest`, and
  bound in place of `WidgetModule` in `WidgetFollowsCardsTest` ([[test-harnesses-launcher]]).
- **Device facts behind a seam.** The user's country is a `fun interface UserCountry` (`data/device/UserCountry.kt`), so
  a ViewModel test passes a lambda (`StorePickerViewModel(repository) { "HU" }`) and only `DeviceUserCountry` reads
  the phone, tested on Robolectric's telephony shadow (`DeviceUserCountryTest`).
- **Hardware behind a seam.** The CameraX glue takes a `CameraOpener` and a `FrameReader`, so the camera lifecycle
  is tested with fakes (`CameraXScannerTest`) and only the few lines that call the real camera or native code are
  untested. A permission request is answered by an `ActivityResultRegistry` provided through
  `LocalActivityResultRegistryOwner` (`CameraPermissionTest`).
- **DAOs and the repository** are tested against `Room.inMemoryDatabaseBuilder` (`LoyaltyCardDaoTest`,
  `RoomLoyaltyCardRepositoryTest`, `RoomStoreRepositoryTest`; the backup over two of them, one per phone,
  `RoomBackupTest`), with a real `FileCardPhotos` over a `TemporaryFolder`
  so a test can check which photo files are left. Database callbacks are tested on a real database too: an on-disk one that is
  closed and reopened for the catalogue loader (`CatalogueDatabaseCallbackTest`). A database an older release left
  behind is built from its exported schema (`testing/ExportedSchemas.kt`) and opened through the app's builder
  (`DatabaseMigrationTest`); `FrozenSchemaTest` pins each released schema's hash.
- **Pixels changed in code** (a store logo's treatment, #240) are a pure function over an ARGB `IntArray`
  (`inSingleColour`, `recoloured`), tested in plain JUnit on pictures written out by hand; the image loader and the widget call it through
  a `Bitmap` wrapper ([[tdd]]).
- **The Glance widget** ([[card-widget]], #11) keeps its logic out of the composable: which tiles, in what order and
  their colour is a pure function (`toWidgetTiles`, `WidgetTile`) tested in plain/Robolectric JUnit, and the composable
  is asserted with Glance's JVM unit test (`runGlanceAppWidgetUnitTest`, `glance-appwidget-testing`) without inflating
  RemoteViews. Where a tile lands and how big it is, which depends on the layout the launcher picks and the widget's real
  width, is measured on the real RemoteViews inflated in a host view (`widget/WidgetRender.kt`, #216). The widget
  picker's preview, a static layout, is applied as RemoteViews the same way and compared with that render
  (`widget/WidgetPreviewTest`, #155). The
  `GlanceAppWidget`/receiver glue runs only on a real home screen and is excluded from coverage.
- **The wired-up app** (`MainActivity`, Hilt, navigation) runs in `@HiltAndroidTest`s on Robolectric.
  `testing/TemporaryPreferencesModule` swaps `PreferencesModule` for a new preferences file per test, and
  `testing/InMemoryDatabaseModule` (`@TestInstallIn`) swaps `DatabaseModule` for an empty in-memory database
  that the test injects and fills (`AppNavigationTest`). `testing/FakePictureReaderModule` swaps the zxing-cpp
  `PictureReader` for one injected `FakePictureReader`. An activity started by an intent (a share, #77) is launched
  with `ActivityScenario.launch(intent)` under `createEmptyComposeRule()` (`ShareToLoyScanTest`). A Wallet pass there
  is read by the real `ContentPassReader` from a zip the test builds (`aPassFile`) and serves through the content
  resolver; that stream is served once, so a second read would show "not a pass" (#22). Whether a share's task is in
  Recents (#85) is read from Robolectric's `ShadowAppTask`, on tasks the test registers (`testing/AppTasks.kt`).
- **Language.** Screen tests run in English, Robolectric's default locale, and assert English literals. A screen's
  Hungarian is checked by one test at `@Config(qualifiers = "+hu")` that collects every text it shows (`ShownTexts`) and
  fails on any that isn't the fixture's data or a `values-hu` value; `StringResourcesTest` checks `values-hu` covers
  every default string ([[2026-11-09-ui-language]], [[add-a-string]]).
- **Waits.** Every Compose `waitUntil*` passes the shared `WAIT_TIMEOUT_MS` (`testing/Waits.kt`), never the 1 s default
  that timed out on CI; `WaitTimeoutsTest` reads the test sources and fails on a wait that doesn't ([[tdd]], #59). A
  pixel test waits for the pixel with `pixelOnceDrawn`, not for the image loader's cache (#330).
- **Play's listing texts** (`play/listing/`, #75) are files, so `StoreListingTest` reads them as the owner pastes them
  into Play Console and checks them against the app's own strings and the shipped catalogue ([[google-play]]). The
  privacy policy (`play/privacy-policy/`) is read the same way by `PrivacyPolicyTest`, each statement tied to its tests,
  and Play's App content answers (`play/app-content.md`) by `AppContentTest`, each tied to the policy bullets it rests on.
- Fixture builders (`aLoyaltyCard()`, `aStoreEntity()`, …) give every field a default; `cardId(n)` makes distinct UUID-shaped card ids.
