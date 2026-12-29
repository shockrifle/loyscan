# The app ID comes from a domain the project holds

**Status:** Active · **Date:** 2026-12-18 · **Commits:** 15f2eba, 23dbaf7 · **Issue:** [#323](https://github.com/shockrifle/loyscan/issues/323)

The app's ID, its Kotlin package and Room's schema folder are `app.bdaniel.loyscan`, the reverse of the project's own
domain `bdaniel.app`. Until #323 they were `com.bdaniel.loyscan`, the reverse of a domain the project doesn't hold. This
page and [[move-cards-to-a-new-install]] are the only tracked files that may name the old ID; `OldAppIdTest` fails on
any other.

## Context

An Android app ID is written as a reversed domain by convention. Android and Play never check that the developer holds
the domain, but the ID can't change once the app is on Play: a new ID is a new app, with its own listing, and installs
beside the old one without its data. LoyScan had not been uploaded yet (#74, #75), so this was the last point where
the ID could change for free. `bdaniel.com` belongs to someone else.

## Options considered

- **Keep `com.bdaniel.loyscan`.** No work, but the ID would claim a domain the project doesn't hold, for good.
- **`app.bdaniel.loyscan`**, from `bdaniel.app`, which the project registered on 2026-12-18.
- **Change only `applicationId`, keep the Kotlin package.** Android allows the two to differ, but the namespace (the
  `R` and `BuildConfig` package) and the package would then name the old domain in every source file.

## Decision

The `applicationId`, the `namespace` and every Kotlin package (main, test, androidTest) moved to `app.bdaniel.loyscan`.
The `smoke` build keeps its suffix: `app.bdaniel.loyscan.smoke` ([[2026-11-05-r8-smoke-test-on-a-device]]). Room
names its schema folder after the database class, so `app/schemas/app.bdaniel.loyscan.data.local.db.AppDatabase/` moved
with it; the schema files themselves hold no package and are unchanged, so `FrozenSchemaTest`'s hashes still match.

## Why

- The ID is permanent after the first Play upload, so it should name a domain the project controls.
- `app.`, not `com.`: the domain held is `bdaniel.app`, and the reverse of it is `app.bdaniel`. A `.app` domain is
  served over HTTPS only (it is on the HSTS preload list), which suits a privacy policy or support page later.
- Moving the package too keeps the code, the IDs and the wiki on one name; a mixed one would have to be explained on
  every page that gives a path.

## Consequences

- An install of the old ID is a different app. Its cards move by the export and import of [[backup-and-restore]];
  settings and home-screen widgets are set up again: [[move-cards-to-a-new-install]].
- The backup format names no class or package ([[2026-12-03-card-backup-archive]]), so an export from the old app
  imports into the new one. `RoomBackupTest`'s hand-written version 1 archives check that format.
- Pages written before 2026-12-18 that gave a source path, a package or an `adb` target were rewritten to the new ID,
  including the output quoted on older pages (an R8 error, a `dumpsys` line); that output was seen under the old ID.
- `OldAppIdTest` reads every tracked file's path and text, and runs on a wiki-only PR too ([[ci]]).
