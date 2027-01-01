# Test harnesses: data and logic

How a test of the domain, the database, the files and the device facts is set up, and the traps met there. The table
that picks a harness by layer is in [[tdd]] → Which test for which layer; this page is its detail for the rows that
need more than the table says. Paths are under `app/src/test/java/app/bdaniel/loyscan/`.

## Drawing geometry, barcode encoding (`ui/barcode/`)

Plain JUnit. Robolectric's default (legacy) graphics mode doesn't draw, so what a `drawWithCache` block draws is
computed by a pure function (`barcodeRects`) and tested there. Encoded barcodes are read back with ZXing's reader.

## A picture's pixels changed (`ui/LogoTreatments.kt`, #240; `ui/LogoBackground.kt`, #252)

- The change is a pure function over an ARGB `IntArray` (`inSingleColour`, `recoloured`, `outlined`; the background
  cut, `backgroundCut(…)?.at(tolerance)`, over a `LogoPicture`), tested in plain JUnit on tiny pictures written out as
  literals (a disc with a letter cut out), with every expected pixel worked out by hand from the WCAG luminance, and a
  threshold probed just inside and just outside it with distances worked out outside the app (Recolour's CIELAB
  values); the `Bitmap` wrapper and the Coil `Transformation` around it are tested on real bitmaps
  (`@GraphicsMode(NATIVE)`): a new ARGB_8888 bitmap, the input untouched, the cache key per treatment.
- On a screen, a logo in its own brand colour (`writeSolidPng`, `testing/PhotoFiles.kt`) is drawn in the tint at its
  centre (`captureToImage`, read through `pixelOnceDrawn`, #330), seen red with the transformation left out; an
  Outline's ring on a square on a clear field (`writeSquareOnClearPng`, probed with `ringPixel()`), at
  `@Config(qualifiers = "xxhdpi")` so the ring is a few pixels wide, not blended by scaling.

Examples: `ui/LogoTreatmentsTest`, `ui/LogoBackgroundTest`, `ui/LogoTreatmentBitmapTest`,
`CardListScreenTest.aLogoInSingleColour_isDrawnInItsColour_onTheTile`.

## DAO / SQL (`data/local/db/`)

Real Room, `Room.inMemoryDatabaseBuilder(…).allowMainThreadQueries()`. A write that must be all or nothing is failed
part-way by a trigger made through `db.openHelper` (`RAISE(ABORT, …)` on one row's update, `failUpdatesOf`, #292).

## DB callbacks (catalogue, photo sweep)

The real callback on a real database; an on-disk one, closed and reopened, when the behaviour is about reopening.

## The database as the app builds it

`DatabaseModule.provideAppDatabase(context)` on Robolectric's file system; close it and delete `loyscan.db` after.

## Schema versions and migrations

- The old database is built from its exported schema with `createDatabaseFromExportedSchema`
  (`testing/ExportedSchemas.kt`), filled with that version's columns written out, then opened through
  `DatabaseModule.provideAppDatabase`. After a migration, Room's open checks the tables against the entities.
- A hand-written migration that works a value out per row (#187) gets one test per branch, each with a literal
  expected value that the other branches wouldn't give.
- Room's `MigrationTestHelper.createDatabase` fails on Windows (its driver matches the path by `/`), so it isn't used.
- Released schemas' hashes are pinned in plain JUnit, reading `app/schemas/` from the module directory
  ([[database-schema-changes]], #12).

## Card photos as the app builds them (the `FileProvider`)

`CardPhotosModule.provideFileCardPhotos(context)`; the provider is resolved from the manifest by Robolectric's package
manager, and a capture's Uri is written through the app's `ContentResolver`. That write is skipped on Windows
(`assumeFalse`): androidx's `FileProvider` matches a file to its root with `/`, so on a Windows path it finds none
("Failed to find configured root", checked 2026-11-03). CI runs it.

## A Wallet pass file (`data/pass/`, #22)

- Plain JUnit on `readPassFile(InputStream)` (the test's own `readPass` for the scan alone; its logo files, slice 3,
  are made-up bytes in `aPassFile`'s `after`, compared as text): the pass is a zip built in the test
  (`aPassFile(passJson, before, after)`, `testing/Passes.kt`) with `pass.json` written out by hand (made-up passes
  only); a cut-off file is the bytes `copyOf` a shorter length, an oversize one random bytes (they don't compress), a
  zip bomb a large zeroed entry, a provider failing midway an `InputStream` that throws partway.
- A bundle (slice 4) is `aBundle(entries)` of passes made with `aPassOf(message, fields, files)`; a pass whose file
  must be as big as what it holds (so the bundle's inflate count, not the pass's own, is what fails) is built with
  `stored = true` (its entries uncompressed, zeroed), and the bundle's zip then squeezes it to almost nothing; each
  cap test was seen red with its guard turned off (the drain, the bundle-failure wrapper, the 20 and the logo budget).
- Opening it behind a URI (`ContentPassReader`) is tested with the provider and the logo's store (`storeLogo`, which
  records the logos it was handed) passed in as suspending lambdas and the read on the test scheduler, so its 30 s
  timeout is in virtual time, as the picture reader's.
- Its `pass.strings` are byte literals (UTF-8, UTF-16 with either byte order, each with its byte-order mark) in
  `data/pass/PassStringsTest`, and `.lproj` entries in `aPassFile`'s `after` for the language lookup; the phone's
  languages reach the injected reader through `@Config(qualifiers = "hu-rHU")`.
- Above it, `FakePassReader` (`testing/FakePassReader.kt`, like `FakePictureReader`: a `result`, a `gate`, the
  `reads`) stands in for the reader in `SharedPassViewModelTest` and `SharedPassScreenTest`.

## Files the app keeps (`data/photos/`)

- The real class over a `TemporaryFolder` directory; a picked picture is a `Uri.fromFile`, read through the app's
  `ContentResolver`, or an `InputStream` passed as `openPicture` that blocks on a latch (cancel midway) or throws
  partway.
- Pictures are real: `@GraphicsMode(NATIVE)`, so `BitmapFactory`, `Bitmap.compress`, `Canvas` and `ExifInterface` work
  on real pixels, a fixture is drawn and encoded in the test (`aPicture`, as JPEG, PNG or WebP; EXIF tags through
  `withExif`, which uses androidx's `ExifInterface` since the platform's can't write PNG or WebP on API 29), and the
  result is checked by decoding it.
- A behaviour of an older Android runs on that SDK with `@Config(sdk = [29])` (#92); CI downloads a newly pinned SDK's
  jar once per cache scope (the PR, then `master`) and caches it from then on: the cache key includes a hash of the
  jars present (#94, [[ci]]).
- This runs on Windows too, but `ImageDecoder` doesn't ("Not supported on Windows", checked 2026-11-03 on Robolectric
  4.17). Decode from a stream the code closes: `BitmapFactory.decodeFile` left the file open there, so it couldn't be
  deleted (#88).
- An SVG logo is a file of SVG text written in the test (`anSvg`), and AndroidSVG draws it on real pixels in this mode
  too ([[androidsvg]]); a test that must see where the drawing runs passes its own `drawSvg` to `FileCardPhotos` and
  an executor dispatcher, and compares the threads (#211).
- A pass's logo (`storePassLogo`, #22 slice 3) is checked for being decoded sampled down, not whole, on a greyscale
  PNG written out by hand (`aGreyPng`, 1-pixel black and white columns): sampled, a pixel stays black or white;
  decoded whole and scaled, it would be grey (seen red with the sampling turned off).
- A test of a picture too big to decode doesn't work there: Robolectric's native graphics decoded 16000 × 8000 whole
  (checked 2026-12-20).

## Preferences repository

The real DataStore on a `TemporaryFolder` file; a restart is a second store on the same file after the first one's
scope is cancelled. Write each file at most once ([[2026-10-28-datastore-for-user-preferences]]).

## Android's backup agent (#24)

The real agent through `testing/BackupArchive.kt`: `fullBackup(context, agent, target)` runs it for the cloud or a new
phone and returns the files it wrote, `restore(…)` hands them back through the platform's `onRestoreFile`. Its
`afterEachFile` is what the app's process does meanwhile, such as opening the database, and `finished = false` is a restore
that broke off (#367). "LoyScan's next start" is a new `provideAppDatabase`.
`ShadowFullBackup` (a Robolectric shadow, `@Config(shadows = [ShadowFullBackup::class])`) replaces only the native tar
writer, so the folder checks, the rules files and the platform's walk over the app's folders are the real ones. The
helper fills in what Robolectric leaves out: the app's library folder, the manifest's two rules attributes (without
them every restore is accepted) and the credential-protected storage being the app's own. A test that nothing is sent
passes on an agent that does nothing, so it was seen red with the agent broken.

Closing Room's database folds its write-ahead file in, so a test that needs one (#319) copies the folder while the
database is open and puts the copy back (`killedWithTheDatabaseOpen` in `LoyScanBackupAgentTest`).

## Device facts (`data/device/`)

The real implementation on Robolectric, the facts set through its shadows (`shadowOf(TelephonyManager)`) and the
locale through `@Config(qualifiers = "hu-rHU")`; callers get a lambda for the `fun interface`.
