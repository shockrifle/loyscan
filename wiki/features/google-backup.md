# Google backup

An optional copy of everything in LoyScan in the user's own Google account, off until they turn it on (#24). Android makes
it, about once a day, and puts it back when LoyScan is installed again or on a new phone. The choices and why:
[[2026-12-16-opt-in-google-backup]]. A backup to a file the user keeps is [[backup-and-restore]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `data/backup/LoyScanBackupAgent.kt`: what Android runs for a backup; named in the manifest.
- `data/backup/RestoredDatabase.kt`: a restored database, kept beside the one in use until LoyScan's next start (#367).
- `data/backup/CloudBackupFiles.kt`: which files go, in what order, and how many photos don't fit.
- The choice: `UserPreferencesRepository.cloudBackup` (`domain/CloudBackup.kt`); the agent reads its file with
  `DataStoreUserPreferencesRepository.readCloudBackup`, not through a second DataStore.
- The switch: `SettingsScreen.kt` (`GoogleBackupRow`) on [[settings]], `SettingsViewModel.cloudBackup` / `setCloudBackup`.
  Whether the photos fit comes from `CloudBackupSpace` (`di/CloudBackupModule.kt`), over the same plan as the agent's.

## Behavior

- **The switch** "Back up to Google" is off on a fresh install and says what is kept and where. While it is on, it also says
  backup must be on in the phone's settings (an app has no public way to see that), and, when some photos are past Android's
  limit, that they don't fit. That is worked out when Settings opens, when the switch changes and after an import.
- **Never turned on:** nothing goes to Google.
- **On:** the cards and stores, the settings (the sort, the app lock and this choice), the store logos and the card photos.
  Android allows an app 25 MB: past that, the photos of the cards used longest ago stay out. An abandoned photo pick never goes.
- **Turned off after being on:** the next backup is one small text file with no card data, which takes the copy's place.
- **Restoring is Android's**, when LoyScan is installed: there is no "restore now". A file can be imported at any time.
  The restored database replaces the one there, whole, when LoyScan next starts ("How a restore lands").
- **A transfer to a new phone** carries everything, whatever the choice.

## How a restore lands

A placed widget can open the database at any moment of a restore, so the agent doesn't write over the one in use (#367):

1. `LoyScanBackupAgent.onRestoreFile` puts every `loyscan.db*` file in `files/restored_database.partial/`. A picture gets
   the current time as its date, or the photo sweep of an empty database would delete it ([[card-photos]]).
2. `onRestoreFinished` renames the folder to `restored_database`. Android calls it only when everything has arrived, and
   nearly always ends the process right after; if it doesn't, the agent ends it 5 s later. Not at once: Android clears the
   app's data when the process is gone before it has finished. A restore that broke off is never finished, so its files are never opened; the next
   restore or backup deletes them. Android goes on after a file it couldn't write, so a database with
   a file missing or cut short is deleted too, and the one in use stays.
3. `RestoredDatabase.takeOver` deletes the old database with the files beside it and moves the restored ones in, before
   anything opens the database: from `DatabaseModule.provideAppDatabase`, and from the agent before a backup, since
   LoyScan may not have been opened since. Cut off, it goes on where it stopped; a failed move is thrown.

Until the next start an open screen shows the old cards, and a change made there is lost. The widget shows the restored
cards once LoyScan is opened.

**Traps of Android's own**, read in Android 17's source; the last two also seen on an Android 16 emulator (2027-01-01):
- A restored file whose path isn't under one the rules files allow is dropped without an error, and the paths are compared
  as text with the **canonical** ones. An app's `filesDir` is `/data/user/0/…`, the canonical path `/data/data/…`, so
  `RestoredDatabase` uses `canonicalFile`. Without it a Google restore brought no cards (`LoyScanBackupAgentTest` fails).
- A restored file is dated January 1970: Android hands the date on in seconds and sets it as milliseconds.
- When a restore breaks off because the app's process died, Android clears all of the app's data.

## Tests

- `data/backup/LoyScanBackupAgentTest`: the real agent under `testing/BackupArchive.kt` ([[tdd]]): never on, no settings,
  unreadable settings, on and restored into an emptied app (also on Android 10), over the limit, turned off, and a new phone;
  a restore with the database opened between its files, one broken off, two in a row, a backup right after one, and
  a process that outlives one (#367).
- `di/DatabaseModuleTest`: a takeover cut off is finished on the next start.
- `data/backup/CloudBackupFilesTest`: the order, what fits, the archive's overhead, missing, foreign and unreadable files.
- `BackupRulesTest`: the manifest and the two rules files.
- `LoyScanApplicationTest`: started alone, as Android 16 could do for a backup, the app leaves the database closed
  ([[2026-12-30-restricted-backup-mode-stays]]).
- `SettingsViewModelTest`, `SettingsScreenTest`: the switch, a failed save, the notes, 2× font, Hungarian;
  `di/CloudBackupModuleTest`: the space check over the app's own files.
- On a phone: [[test-backup-on-a-device]].
