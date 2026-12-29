# The debug build is its own app, installed beside the release

**Status:** Active · **Date:** 2026-12-18 · **Commits:** 43becf1, 979564d · **Issue:** [#322](https://github.com/shockrifle/loyscan/issues/322)

Each build type is a different app to Android, with its own ID, name, icon and version name:

| | debug | smoke | release |
|---|---|---|---|
| App ID | `app.bdaniel.loyscan.debug` | `app.bdaniel.loyscan.smoke` | `app.bdaniel.loyscan` |
| Name (app, launcher, share entry) | LoyScan Debug | LoyScan Smoke | LoyScan |
| Icon background | dark teal `#00695C` | dark teal `#00695C` | plum `#5B2A4E` |
| Version name | `X.Y.Z-debug` | `X.Y.Z` | `X.Y.Z` |

## Context

Until #322 debug and release had the same ID, `app.bdaniel.loyscan`, but debug is signed with the machine's debug key
and release with the upload key ([[2026-11-17-release-signing-on-ci]]). Android refuses to install an app over one with
the same ID and another signature, so a phone held either the everyday debug build or a release, never both, and
trying a release meant uninstalling debug and its cards. `smoke` already had its own ID
([[2026-11-05-r8-smoke-test-on-a-device]]).

## Options considered

- **A suffix on debug** (`.debug`): **chosen**.
- **A suffix on release** (`.release`, or a separate Play ID): the release's ID is the Play listing's and permanent
  after the first upload ([[2026-12-18-app-id-from-our-own-domain]]); a suffix would be in it for good, to serve a
  build nobody outside the project installs.
- **Sign debug with the upload key**: one ID, but debug would replace the release on the phone instead of sitting beside
  it, and the upload key would be needed for every everyday build.
- **Reuse `.debug` for smoke too**: the smoke test installs its app and uninstalls it after the run, so it would
  replace, then remove, the everyday debug install and its cards.

How the name and icon differ:
- **A `src/debug` resource overlay** of `app_name` and `ic_launcher_background`: the usual way, but the JVM tests run on
  the debug variant only ([[build-and-run]]), so `LauncherIconTest`, `StoreIconTest` (against `play/store-icon.png`) and
  the About screen would then see debug's name and teal icon, not the ones release ships.
- **Manifest placeholders**: **chosen**. `appLabel`, `appIcon` and `appRoundIcon` are set in `defaultConfig` to release's
  `@string/app_name` and `@mipmap/ic_launcher`, and by `debug` and `smoke` to `app_name_debug` / `app_name_smoke` and
  `ic_launcher_dev` (`app/build.gradle.kts`). The manifest's application, `MainActivity` and `ShareActivity` take
  `${appLabel}`. Every resource is in `main`, so the tests read the real ones by name.

## Decision

- `debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }`, with its own name and icon placeholders.
- `smoke` keeps `.smoke` and takes `app_name_smoke` and the teal icon; its version name is release's.
- `release` keeps `app.bdaniel.loyscan` and the plum icon.
- The About heading reads `app_name` ("LoyScan") in every build; the version below it shows `-debug` in debug.
- The "Set as store logo" share entry (`ShareAsStoreLogo`) keeps its own label in every build (out of #322's scope).

## Why

- **Release keeps the plain ID** because it is the Play app's, permanent once uploaded; the builds that only the
  project installs carry the suffixes.
- **Smoke keeps `.smoke`**, apart from debug, because its test run installs and uninstalls it: with debug's ID it would
  take the everyday install's cards with it.
- **A name, an icon and a version name per build**, not only an ID: with two or three LoyScans on one phone, the launcher,
  the share sheet, recents and the About screen say which one is open. Teal is far from plum and from the template purple.
- **Placeholders, not an overlay**, so the tests that guard the shipped icon and name keep reading them on the debug
  variant (`LauncherIconTest.bothLauncherIcons_areOnPlum_evenInTheDebugBuildTheseTestsRunOn`).

## Consequences

- Each build's row is checked where that build can be seen: debug's by `AppIdTest` (JVM; the package manager reads the
  merged manifest with the placeholders filled in), release's on its APK by `.github/scripts/check-release-build.sh`
  (`aapt2 dump badging`, [[ci]]), smoke's by `MinifiedAppSmokeTest` on a device. The round icon's wiring and smoke's icon
  are seen only on a phone. `AboutScreenTest` checks the heading stays "LoyScan" while the app is "LoyScan Debug".
- The debug install from before #322 has the plain ID and the debug key: it gets no more updates, and a release can't
  be installed over it. Its cards move by export and import: [[move-cards-to-a-new-install]], which also covers a
  later move to the Play version.
- `adb` commands for the debug build name `app.bdaniel.loyscan.debug`, and an activity by its full class name
  (`app.bdaniel.loyscan.debug/app.bdaniel.loyscan.MainActivity`): the classes keep the namespace, so the short
  `/.MainActivity` would point into the `.debug` package. Commands quoted on older decision and bug pages are left as run.
- Lint reports `ic_launcher`, `ic_launcher_round` and `ic_launcher_background` as unused in the debug variant (a
  warning; warnings don't fail CI).
