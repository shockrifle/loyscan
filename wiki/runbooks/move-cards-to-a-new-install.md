# Move cards to a new install

**Use when** a phone has LoyScan installed under the old ID, `com.bdaniel.loyscan`, from before #323, and the app now
installs under the new one ([[2026-12-18-app-id-from-our-own-domain]]): `app.bdaniel.loyscan` for a release, and
`app.bdaniel.loyscan.debug` for a debug build since #322 ([[2026-12-18-debug-installs-beside-release]]; this page said
`installDebug` gave `app.bdaniel.loyscan` until then). The two are different apps to Android: the new one installs
beside the old one and starts empty. The same steps move cards between any two installs with different IDs.

For two installs with the **same ID but different signing keys**, such as a debug install from before #322 and a
release, see [the next section](#from-an-old-debug-install-to-a-release): the new one can't install beside the old.

## Steps

1. In the old app: Settings → **Export cards**, and save the file somewhere the new app can read it, such as
   Downloads ([[backup-and-restore]]). Check the file is there and not empty.
2. Install the new app (`./gradlew installDebug` for a debug build, [[build-and-run]]; `./gradlew installRelease` for a
   release signed with the upload key, [[release]]). It installs beside the old one.
3. In the new app: Settings → **Import cards**, and pick the file. The result says how many cards were added.
4. Open a few cards in the new app: the number, the barcode, the photos and the store's logo.
5. Set up again what the export doesn't carry: the app lock and its time, the Google backup switch, the list's sort, and
   any home-screen widgets (remove the old app's widgets and add the new app's).
6. Uninstall the old app: from the phone, or `adb uninstall com.bdaniel.loyscan`. Its cards and settings go with it.

## From an old debug install to a release

**Use when** a phone has a debug build from before #322: it is `app.bdaniel.loyscan`, the release's ID, but signed with
the machine's debug key. It gets no more updates (debug is `app.bdaniel.loyscan.debug` since then), and Android
refuses to install a release, signed with the upload key, over it. So the old app goes before the release comes in,
and the order is: export, check, uninstall, install, import.

1. In the old app: Settings → **Export cards**, and save the file somewhere that survives the uninstall and the new
   app can read, such as Downloads ([[backup-and-restore]]).
2. Check the file before going on: it is there, it isn't empty, and its date is today's. Copy it off the phone too
   (`adb pull`), as it is the only copy of the cards once step 3 is done.
3. Uninstall the old app: from the phone, or `adb uninstall app.bdaniel.loyscan`. Its cards and settings go with it.
4. Install the release: `./gradlew installRelease`, with the upload key set up on this machine ([[release]]).
5. In the release: Settings → **Import cards**, and pick the file. Open a few cards to check them (step 4 of the
   steps above).
6. Set up again what the export doesn't carry: the app lock and its time, the Google backup switch, the list's sort,
   and any home-screen widgets (the old app's widgets went with it).

The debug build can be installed again beside the release at any time (`./gradlew installDebug`); it starts empty.

**Switching to the Play version later** is the same move: the Play version is `app.bdaniel.loyscan`, signed by Play's
app signing key, not the upload key ([[google-play]]), so it doesn't install over a locally signed release either.
Export, check, uninstall, install from Play, import, and set up the settings and widgets again.

## If it doesn't help

- "Update the app to import it": the file came from a newer app than the one importing; install the newer build.
- "Not a backup" or a damaged file: export again from the old app (step 1) before uninstalling it.
