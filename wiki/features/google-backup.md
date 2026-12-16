# Google backup

An optional copy of everything in LoyScan in the user's own Google account, off until they turn it on (#24). Android makes
it, about once a day, and puts it back when LoyScan is installed again or on a new phone. The choices and why:
[[2026-12-16-opt-in-google-backup]]. A backup to a file the user keeps is [[backup-and-restore]].

**Entry points** (under `app/src/main/java/com/bdaniel/loyscan/`):
- `data/backup/LoyScanBackupAgent.kt`: what Android runs for a backup; named in the manifest.
- `data/backup/CloudBackupFiles.kt`: which files go, in what order, and how many photos don't fit.
- The choice: `UserPreferencesRepository.cloudBackup` (`domain/CloudBackup.kt`); the agent reads its file with
  `DataStoreUserPreferencesRepository.readCloudBackup`, not through a second DataStore.

## Behavior

- **Never turned on:** nothing goes to Google.
- **On:** the cards and stores, the settings (the sort, the app lock and this choice), the store logos and the card photos.
  Android allows an app 25 MB: past that, the photos of the cards used longest ago stay out. An abandoned photo pick never goes.
- **Turned off after being on:** the next backup is one small text file with no card data, which takes the copy's place.
- **Restoring is Android's**, when LoyScan is installed: there is no "restore now". A file can be imported at any time.
- **A transfer to a new phone** carries everything, whatever the choice.

## Tests

- `data/backup/LoyScanBackupAgentTest`: the real agent under `testing/BackupArchive.kt` ([[tdd]]): never on, no settings,
  unreadable settings, on and restored into an emptied app (also on Android 10), over the limit, turned off, and a new phone.
- `data/backup/CloudBackupFilesTest`: the order, what fits, the archive's overhead, missing, foreign and unreadable files.
- `BackupRulesTest`: the manifest and the two rules files.
- On a phone: [[test-backup-on-a-device]].
