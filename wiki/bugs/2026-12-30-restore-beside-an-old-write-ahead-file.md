# A restore over existing data could lose the restored cards

**Fixed in:** #319 (PR #366) · **Date:** 2026-12-30 · **Area:** [[google-backup]]

## Symptom
Found by the checks for #319 on an Android 16 emulator, never reported. LoyScan was cleared and its backup restored while
the app was running (a placed widget starts it). Android reported success and the photos were back, but LoyScan showed
"No cards yet": 0 of 4 restores gave the cards back, also on `master` as of `1a135a5`.

## Root cause
Android clears an app's data before a full restore only when the app has **no backup agent of its own**
(`FullRestoreEngine` in Android 16's source), and LoyScan has one since #24. The restored `loyscan.db` therefore landed
beside the `loyscan.db-wal` of the database already there. SQLite reads the two as one database, and the old file's
pages won: here those of an empty database the widget had opened.

A backup that holds a `loyscan.db-wal` of its own replaces the old one, which hid this: with LoyScan's own files the cards
came back. The losing backup had none, because `sqlite3` had been used on the database before it. How often a real backup
has none isn't known. A normal reinstall starts empty and isn't affected.

## Fix
`LoyScanBackupAgent.onRestoreFile` deletes the old database, with the files beside it, before the first restored
`loyscan.db*` file. Once per restore, since the files come one by one in any order; and not for a restore without a
database, such as the file that replaces the copy when Google backup is turned off. Tests in `LoyScanBackupAgentTest`:
`restoredOverAnAppWithData_theBackupsCardsAreThere_notTheOldDatabases`, and the guards
`aBackupsOwnWriteAheadFile_isRestoredWithItsDatabase` and `aRestoreWithoutADatabase_leavesTheCardsAlone`.

On the emulator, with the same backup in device-transfer mode, the cards came back in 5 of 5 restores into a running app
and 1 of 1 into a stopped one. Not checked there: the Google backup mode, which runs the same code.

**Since #367 (2027-01-01)** the restored files go to a folder of their own, and the old database is deleted only as they
take its place on LoyScan's next start ([[google-backup]] → How a restore lands). The same tests guard it.

## Lessons
- A SQLite database is up to three files. Replace or delete them together.
- A backup agent of one's own also takes over the clearing: the platform assumes the agent handles old data.
- "Restore finished" says nothing about the content. Open the app and look.
