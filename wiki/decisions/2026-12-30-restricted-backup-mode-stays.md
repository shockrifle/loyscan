# The restricted backup mode stays, and the widget's updater starts with a screen, not with the process

**Status:** Active for the updater; the manifest part is superseded by
[[2027-01-01-restore-beside-the-database-in-use]] (#367) · **Date:** 2026-12-30 · **Issue:** [#319](https://github.com/shockrifle/loyscan/issues/319) · amends
[[2026-12-16-opt-in-google-backup]]

## Context
`LoyScanApplication` started the widget's updater, which reads the database when a widget is placed. #24 set
`PROPERTY_USE_RESTRICTED_BACKUP_MODE` to `true`, so that Android 16+ would run the backup agent without `LoyScanApplication`.
Android's documentation advises against `true` "unless absolutely necessary" and may remove the mode. Without the property,
an app targeting Android 16 gets the mode the backup transport asks for: restricted, unless the transport names the app
(`BackupAgentConnectionManager.shouldUseRestrictedBackupModeForPackage` in Android 16's source).

## Options considered
1. **Start the updater elsewhere and keep the property** (chosen by the owner, 2026-12-30).
2. Start it elsewhere and drop the property. Chosen first; the review of PR #366 led to the restores below, which changed it.
3. Drop it and keep the widget off the database during a restore. Its update arrives before LoyScan can tell that a
   restore is running, so this needs a design of its own.

## Decision
- `CardWidgetUpdater.ensureObserving()` is called from `MainActivity.onCreate` (so `ShareActivity` too) and, as before, from
  `CardWidgetReceiver.onUpdate`. `LoyScanApplication` opens nothing.
- The manifest keeps the property at `true`, pinned by a test in `BackupRulesTest` (until #367).

## Why
- The cards change only on a LoyScan screen, so a process without one has nothing to follow, and a backup that runs in
  the full app's process leaves the database alone.
- Moving the updater doesn't cover a restore with a widget already placed. Android sends the widget an update as the full
  app starts; the updater, and the widget's own drawing, then open an **empty** database while the real one is being
  restored. The restored cards can be lost, and opening the database runs the orphan sweep ([[card-photos]]), which
  deletes photos older than a day that no card names yet.
- The agent has since deleted the old database first ([[2026-12-30-restore-beside-an-old-write-ahead-file]]). That covers
  only a database opened before the restored one arrives, not one opened between its files, nor the photo sweep. It
  wasn't checked without the property, so it is no reason to drop it.
- With the property the app isn't started, so none of this runs. That is the "absolutely necessary" case for now.

## Consequences
Checked on an Android 16 emulator, debug builds with temporary logging, a widget placed (how: [[test-backup-on-a-device]]).

**Who runs, and who opens the database.** Google backup and device transfer, no LoyScan process running before. The card,
its photo, the sort order and the backup switch came back in these runs.

| Build and mode | `LoyScanApplication.onCreate` | Database opened by the updater |
|---|---|---|
| Property set | not run, backup or restore | no |
| No property, the transport says nothing | not run, backup or restore | no |
| No property, the transport asks for the full app, updater in `LoyScanApplication` | run, both | in both backups, as the files were copied; in the restores the process ended first |
| The same, updater moved | run, both | in no backup; in larger restores (20 MB), yes |

**What a restore can lose.** Device transfer, the full app asked for, photos dated months back.

| Backup | Property | LoyScan's process before the restore | Cards back |
|---|---|---|---|
| without a `loyscan.db-wal` | none | none | 0 of 4; one of 16 photos gone in one of them |
| without a `loyscan.db-wal` | set | none | 4 of 4 |
| without a `loyscan.db-wal` | set | running | 0 of 4; fixed since, 5 of 5 ([[2026-12-30-restore-beside-an-old-write-ahead-file]]) |
| LoyScan's own files, with the `-wal` | none | none | 2 of 2, all photos too |

- **The property doesn't cover a running app**: a backup or a restore of a live LoyScan runs in its process, with the
  property or without it.
- A real reinstall was fine in two of two, without the property: no widget is placed then, and its update came after the
  restore, in a new process. Not checked: the order of things while a new phone is set up.
- Whether Google's own transport ever asks for the full app isn't known; the check used the platform's local transport.
- Android may remove the mode one day. Then option 3 is needed. (Update 2027-01-01: done another way in #367, by making an
  early open harmless.)
- A write during a backup can still tear the copy: [#318](https://github.com/shockrifle/loyscan/issues/318).
