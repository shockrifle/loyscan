# No restricted backup mode: the widget's updater starts with a screen, not with the process

**Status:** Active · **Date:** 2026-12-30 · **Issue:** [#319](https://github.com/shockrifle/loyscan/issues/319) · amends
[[2026-12-16-opt-in-google-backup]]

## Context
`LoyScanApplication` started the widget's updater, which reads the database when a widget is placed. #24 set
`PROPERTY_USE_RESTRICTED_BACKUP_MODE` to `true`, so that Android 16+ would run the backup agent without `LoyScanApplication`.
Android's documentation advises against `true` "unless absolutely necessary" and may remove the mode. Without the property,
an app targeting Android 16 gets the mode the backup transport asks for: restricted, unless the transport names the app
(`BackupAgentConnectionManager.shouldUseRestrictedBackupModeForPackage` in Android 16's source).

## Options considered
1. **Start the updater elsewhere and drop the property** (chosen by the owner, 2026-12-30).
2. Start it elsewhere and keep the property as a second guard, until Android drops it.
3. Change nothing and record why the property stays.

## Decision
- `CardWidgetUpdater.ensureObserving()` is called from `MainActivity.onCreate` (so `ShareActivity` too) and, as before, from
  `CardWidgetReceiver.onUpdate`. `LoyScanApplication` opens nothing.
- The manifest has no restricted-backup property (`BackupRulesTest.theManifest_leavesTheBackupModeToAndroid`).

## Why
- The cards change only on a LoyScan screen, so a process without one has nothing to follow.
- The property never covered a running app: a backup of a live LoyScan runs in its process, `LoyScanApplication` included,
  with the property or without it.
- With the updater out of `LoyScanApplication`, a backup in the full app's process leaves the database alone, as the check
  below shows. What the property still added is the risk below.

## Consequences
Checked on an Android 16 emulator, debug build with temporary logging, a widget placed, the Google backup and the device
transfer each (how: [[test-backup-on-a-device]]). The card, its photo, the sort order and the backup switch came back every time.

| Build and mode, no LoyScan process running | `LoyScanApplication.onCreate` | Database opened by the updater |
|---|---|---|
| Property set | not run, backup or restore | no |
| No property, the transport says nothing | not run, backup or restore | no |
| No property, the transport asks for the full app, updater in `LoyScanApplication` | run, both | in both backups, as the files were copied; in the restores the process ended first |
| The same, updater moved (this decision) | run, both | in no backup; in a restore, see below |

- **The risk left:** a widget already placed when a restore starts, with the full app started. Android sends the widget an
  update as that process starts, and `CardWidgetReceiver` starts the updater. With 20 MB to restore it opened an empty
  database before the real one was put back, in three of three runs. The card came back each time, and with the property set
  the database stayed closed. Accepted: a restore normally comes with an install, when no widget is placed. In two of two
  reinstalls the widget's update came after the restore, in a new process.
- Whether Google's own transport ever asks for the full app isn't known; the check used the platform's local transport.
- A write during a backup can still tear the copy: [#318](https://github.com/shockrifle/loyscan/issues/318).
