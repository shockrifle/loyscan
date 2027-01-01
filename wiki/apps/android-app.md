# Android app (`:app`)

The app itself: one Compose UI in `MainActivity` and its subclass `ShareActivity`, package/applicationId
`app.bdaniel.loyscan` (from the project's own domain, [[2026-12-18-app-id-from-our-own-domain]]). Its other surface is the
home-screen [[card-widget]]. versionName `1.0.0`, versionCode 10000 (`loyscan.versionName` in `gradle.properties`,
[[2026-11-17-release-versioning]]). minSdk 29, targetSdk 36, compileSdk 37, Java/JVM 21 (`app/build.gradle.kts`).

## Entry points

- `LoyScanApplication` (`@HiltAndroidApp`) — plants Timber `DebugTree` in debug builds only, and opens nothing, in case
  Android starts it for a backup ([[2026-12-30-restricted-backup-mode-stays]])
  (`LoyScanApplication.onCreate` in `app/src/main/java/app/bdaniel/loyscan/LoyScanApplication.kt`).
- `MainActivity` (`@AndroidEntryPoint`, launcher; a `FragmentActivity` for the app lock's prompt since #20,
  [[2026-12-04-app-lock]]) — `enableEdgeToEdge()`, then
  `LoyScanTheme { Surface(background) { AppLockGate { SharedTransitionLayout { AppNavigation() } } } }` (the gate:
  [[app-lock]]) — the `Surface` is the
  only opaque app background; screens are transparent ([[card-transition]])
  (`MainActivity.onCreate` in `app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`).
- `AppNavigation` — opens what an intent brought: each shared picture (`sharedPictures`, #77), picture shared as a store
  logo (`sharedLogos`, #151), Wallet pass (`sharedPasses`, [[wallet-pass-import]], #22), shared card's link (`sharedLinks`,
  [[share-card]], #25) and card a widget tile or a launcher shortcut asks for (`openCards`, [[card-widget]],
  [[launcher-shortcuts]]). What still waits behind the app lock survives a recreated activity ([[app-lock]], #364).
  It holds a phone in portrait on every screen but the card (`ScreenOrientation`,
  [[2026-10-28-portrait-on-phones]]). Start destination [[card-list]]; also [[card-detail]], the [[add-card]] screens (store
  picker, custom store, [[barcode-scanner]], card form, and the shared picture, pass and link), the [[store-logo]]
  screens, [[settings]] and [[about]].

## Manifest facts

- **No `android.permission.INTERNET`** since #157 (2026-11-17). It was added in `c4d6bdc` for remote brand logos, and
  no store field used it after #151 ([[coil-image-loading]]). `AppPermissionsTest` reads the permissions from
  Robolectric's package manager, built from the debug unit-test merged manifest (the app's and every library's), and
  fails on `INTERNET`. A release-only dependency would not be seen there; there is none today. `ACCESS_NETWORK_STATE`,
  `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE` come from `androidx.work` (through Glance) and give no
  network access.
- `MainActivity` (the launcher's and the widget's) and `ShareActivity`, a subclass of it, both have the default
  `standard` launch mode. `ShareActivity` takes `ACTION_SEND` for `image/*` (Share → LoyScan, and the "Set as store
  logo" alias of it) and `ACTION_VIEW` and `ACTION_SEND` for `application/vnd.apple.pkpass` and
  `application/vnd.apple.pkpasses` (a Wallet pass or a bundle of them, [[wallet-pass-import]], #22), and `ACTION_VIEW` for a
  shared card's link, `https://bdaniel.app/loyscan/add` ([[share-card]], #25); the alias takes only pictures. It is declared
  with no task affinity and `documentLaunchMode="always"`, so every share runs in a task the
  launcher and the widget never reach ([[add-card]], [[2026-11-03-share-in-standard-launch-mode]],
  [[2026-11-25-launcher-stacked-on-a-share-task]], #77, #83, #189). `ShareActivity` takes its task out of Recents while
  nothing in it is unfinished, and `autoRemoveFromRecents` removes the task once the share is closed
  ([[2026-12-28-share-task-listed-while-unfinished]], #85, #354).
- A non-exported `.shortcuts.OpenCardShortcutActivity`, with no task affinity, no history, out of recents and
  `Theme.NoDisplay`, is where a launcher shortcut lands: it hands the card on to `MainActivity` as a widget tap does
  ([[launcher-shortcuts]], #23).
- `android.permission.CAMERA` for the [[barcode-scanner]], asked for at runtime. Declaring it also makes Android refuse
  `ACTION_IMAGE_CAPTURE` until it is granted, so taking a card photo with the camera app asks for it too ([[card-photos]]).
  A `<queries>` entry for `android.media.action.IMAGE_CAPTURE` lets the app see a camera app on Android 11+ (#10). `android.hardware.camera.any` is
  declared `required="false"`: cards can be entered by hand, so phones without a camera can install the app.
- A `FileProvider` (`androidx.core.content.FileProvider`, authority `${applicationId}.photos`, not exported, per-Uri
  grants) hands the camera app a file in `files/card_photos/` to write a card photo into (`res/xml/card_photo_paths.xml`,
  [[card-photos]], #10, `CardPhotosModuleTest`).
- A non-exported `<receiver>` `.widget.glance.CardWidgetReceiver` with the `APPWIDGET_UPDATE` filter and an
  `android.appwidget.provider` meta-data (`res/xml/card_widget_info.xml`) is the home-screen widget
  ([[card-widget]], #11); its `onUpdate` starts the live-update observer, as `MainActivity.onCreate` does. `MainActivity` also reads an open-card
  intent (`openCardIntent` / `Intent.openCard()`) the widget fires.
- Launcher icon (`@mipmap/ic_launcher`, `ic_launcher_round`): adaptive vectors only, in `mipmap-anydpi` (minSdk 29 is past API 26, so no raster fallbacks). Two fanned cards, the front card's barcode shaped as a heart, on plum `#5B2A4E` ([[2026-11-18-launcher-icon]]). Its own `ic_launcher_monochrome` cuts the barcode out of the card and the back card back from the front one, because a themed icon (Android 13+) is tinted by alpha alone. `LauncherIconTest` checks both layers' pixels (#75). Play's 512×512 store icon, `play/store-icon.png`, is rendered from the same layers and kept in step by `StoreIconTest` ([[google-play]] → Store listing assets).
- Native code: zxing-cpp ships `.so` files for `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64` ([[zxing-cpp]]).
- `allowBackup="true"` with a backup agent of our own, `LoyScanBackupAgent` (`backupAgent`, `fullBackupOnly`): nothing goes
  to the user's Google account until they turn the backup on, and a transfer to a new phone always carries everything
  ([[google-backup]], [[2026-12-16-opt-in-google-backup]], `BackupRulesTest`, `LoyScanBackupAgentTest`). Two rules files
  stand beside it: `data_extraction_rules.xml` (Android 12+) lets the cloud have the database and the files, which a
  restore checks; `backup_rules.xml` (10–11, one rule set for both) gates every domain to device transfers
  ([[2026-11-05-no-cloud-backup-in-v1]], #71). On 16+ a backup or a
  restore can also start `LoyScanApplication`, which is safe ([[2027-01-01-restore-beside-the-database-in-use]]). `allowBackup` stays `true` because `="false"` also drops D2D on some devices. The install crash
  that led to these rules: [[2026-11-05-no-cloud-backup-in-v1]].

## Theme

`LoyScanTheme` has the Android Studio template's colours: Material 3 with dynamic color on API 31+, purple fallback palette
on API 29–30 (`LoyScanTheme` in `app/src/main/java/app/bdaniel/loyscan/ui/theme/Theme.kt`). Card colors come from brand
data, not the theme; spacing and shapes are on [[design-system]]. Icons are hand-written `ImageVector`s — [[2025-12-08-hand-rolled-icons]].

## Build types

- `debug`: the everyday build; the JVM tests run on it. applicationId `app.bdaniel.loyscan.debug`, named "LoyScan Debug"
  with a teal icon (`ic_launcher_dev`) and version name `X.Y.Z-debug`, so it installs beside a release
  ([[2026-12-18-debug-installs-beside-release]], #322). The name and icon come from the `appLabel` / `appIcon` /
  `appRoundIcon` manifest placeholders, set per build type in `app/build.gradle.kts`.
- `release`: R8 on (`isMinifyEnabled`, `isShrinkResources`, #73). It's signed with the upload key when that is set up, unsigned otherwise ([[2026-11-17-release-signing-on-ci]], #74). Libraries ship their own
  keep rules. `app/proguard-rules.pro` adds only `-keepnames enum app.bdaniel.loyscan.domain.BarcodeFormat`, since
  Navigation looks up an enum route argument's class by name. `RouteKeepRulesTest` checks every route's enum
  arguments against that file.
- `smoke`: `initWith(release)`, signed with the debug key, applicationId `app.bdaniel.loyscan.smoke`, so it installs
  beside a real install; named "LoyScan Smoke", with debug's teal icon. It's `testBuildType`, for the on-device `MinifiedAppSmokeTest`. It also keeps `kotlin.**`
  and `androidx.tracing.**`, which the test runner takes from the app (`app/proguard-smoke-rules.pro`). Not shipped.

Why it's set up this way: [[2026-11-05-r8-smoke-test-on-a-device]].
`buildConfig = true` exists for `BuildConfig.DEBUG` (the Timber gate). See [[build-and-run]].
