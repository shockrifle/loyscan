# Google backup

An optional copy of everything in LoyScan in the user's own Google account, off until they turn it on (#24). Android makes
it, about once a day, and puts it back when LoyScan is installed again or on a new phone. The choices and why:
[[2026-12-16-opt-in-google-backup]]. A backup to a file the user keeps is [[backup-and-restore]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `data/backup/LoyScanBackupAgent.kt`: what Android runs for a backup; named in the manifest.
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
  The restored database replaces the one there, whole: the agent deletes the old files first ([[2026-12-30-restore-beside-an-old-write-ahead-file]]).
- **A transfer to a new phone** carries everything, whatever the choice.

## Tests

- `data/backup/LoyScanBackupAgentTest`: the real agent under `testing/BackupArchive.kt` ([[tdd]]): never on, no settings,
  unreadable settings, on and restored into an emptied app (also on Android 10), over the limit, turned off, and a new phone.
- `data/backup/CloudBackupFilesTest`: the order, what fits, the archive's overhead, missing, foreign and unreadable files.
- `BackupRulesTest`: the manifest and the two rules files.
- `LoyScanApplicationTest`: started alone, as Android 16 could do for a backup, the app leaves the database closed
  ([[2026-12-30-restricted-backup-mode-stays]]).
- `SettingsViewModelTest`, `SettingsScreenTest`: the switch, a failed save, the notes, 2× font, Hungarian;
  `di/CloudBackupModuleTest`: the space check over the app's own files.
- On a phone: [[test-backup-on-a-device]].
