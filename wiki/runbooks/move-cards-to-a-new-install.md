# Move cards to a new install

**Use when** a phone has LoyScan installed under the old ID, `com.bdaniel.loyscan`, from before #323, and the app now
installs as `app.bdaniel.loyscan` ([[2026-12-18-app-id-from-our-own-domain]]). The two are different apps to Android:
the new one installs beside the old one and starts empty. The same steps move cards between any two installs with
different IDs or signing keys.

## Steps

1. In the old app: Settings → **Export cards**, and save the file somewhere the new app can read it, such as
   Downloads ([[backup-and-restore]]). Check the file is there and not empty.
2. Install the new app (`./gradlew installDebug`, [[build-and-run]]). It installs beside the old one.
3. In the new app: Settings → **Import cards**, and pick the file. The result says how many cards were added.
4. Open a few cards in the new app: the number, the barcode, the photos and the store's logo.
5. Set up again what the export doesn't carry: the app lock and its time, the Google backup switch, the list's sort, and
   any home-screen widgets (remove the old app's widgets and add the new app's).
6. Uninstall the old app: from the phone, or `adb uninstall com.bdaniel.loyscan`. Its cards and settings go with it.

## If it doesn't help

- "Update the app to import it": the file came from a newer app than the one importing; install the newer build.
- "Not a backup" or a damaged file: export again from the old app (step 1) before uninstalling it.
