# Backup and restore

The user exports every card to one archive file they save where they like, and imports such a file on this or another
phone, offline (#19). The format and the import rules, and why: [[2026-12-03-card-backup-archive]]. Issue
[#19](https://github.com/shockrifle/loyscan/issues/19).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `SettingsScreen.kt`: the "Export cards" and "Import cards" rows on [[settings]]. Each opens a system picker
  (`ui/BackupPickers.kt`: `rememberExportPicker`, `CreateDocument("application/zip")` with the suggested name
  `SettingsViewModel.exportFileName`, `loyscan-backup-<date>.zip` in the phone's time zone; `rememberImportPicker`,
  `OpenDocument` on zips and untyped files). The picker grants the one document, so no storage permission is needed.
- `SettingsViewModel.kt`: `export(uri)` / `import(uri)` open the document through `Documents`
  (`data/device/Documents.kt`, `ContentResolverDocuments`: output in mode `"wt"`, so a shorter file over a longer one
  leaves no old tail). They run `Backup` (`data/backup/RoomBackup.kt`) and put the outcome in `state`
  (`BackupState`).
- `di/BackupModule.kt` binds `RoomBackup` and `ContentResolverDocuments`.

## Behavior

- Next to Export the screen says the file holds the card numbers and photos unencrypted (the owner's choice: a note,
  no encryption).
- One action at a time: while one runs, both rows are disabled and the screen says "Exporting…" or "Importing…". A
  cancelled picker does nothing.
- Results, as a polite live region under the rows: "Your cards were exported."; "N cards added, M already on this
  phone" (`import_result` joins the plurals `cards_added` and `cards_already_here`); a newer backup ("Update the app to
  import it"); a file that isn't a backup or is damaged; a document that can't be written or read. Any exception
  other than a cancel is a failure message, not a crash.
- An export runs to the end once started (`NonCancellable`), even if Settings closes, so leaving the screen
  never leaves the document half-written; an export that fails midway does (#297). An import is cancelled with the screen; `RoomBackup.import` then adds nothing and deletes what it copied.
- What an import adds and skips: [[2026-12-03-card-backup-archive]]. Its files land in the card photos' directory
  ([[card-photos]]); a logo applied to a store is the store's logo ([[store-logo]]).
- Texts are string resources in English and Hungarian ([[add-a-string]]). The privacy policy says the export exists
  and is unencrypted ([[google-play]]).

## Tests

- `data/backup/RoomBackupTest`: the export/import round trip, the hand-written v1 archive, skip-existing, the
  logo rule, the unknown catalogue store, every refusal and a cancel ([[2026-12-03-card-backup-archive]]).
- `SettingsViewModelTest`: the dated file name (also across midnight in Budapest), each result, both failures, a
  non-IO exception, one action at a time, and an export still running when Settings closes (`ViewModelStore().keep`).
- `SettingsScreenTest`: the unencrypted note, the picker opened with the dated name, each message, the rows disabled
  while one runs, 2× font, Hungarian. The pickers are parameters: fakes that call the ViewModel with a test Uri.
- `ui/BackupPickersTest`: the real pickers over a test `ActivityResultRegistry`: the contract, the suggested name, the
  types, the picked Uri or `null`.
- `data/device/ContentResolverDocumentsTest`: Robolectric's content resolver on file Uris; a shorter write truncates.
- On a real provider (Drive, a USB stick, the Files app), saving and picking is not tested.
