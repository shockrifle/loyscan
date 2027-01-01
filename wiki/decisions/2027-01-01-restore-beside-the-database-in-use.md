# A restore lands beside the database in use, and the restricted backup mode goes

**Status:** Active · **Date:** 2027-01-01 · **Issue:** [#367](https://github.com/shockrifle/loyscan/issues/367) · supersedes
the manifest part of [[2026-12-30-restricted-backup-mode-stays]]

## Context
Android 16+ can run a restore in the full app's process. A placed widget then opens an empty database while the real one
arrives, which cost cards and photos in the checks for #319. `PROPERTY_USE_RESTRICTED_BACKUP_MODE` prevented that, but only
for an app that isn't running, and Android advises against it and may remove it. The widget's update comes before LoyScan
can tell that a restore is running, so the widget can't simply wait for the restore.

## Options considered
1. **Restore into a folder of its own, and swap on the next start** (chosen by the owner, 2027-01-01).
2. The widget reads only when a marker that isn't backed up exists, set by a LoyScan screen and cleared by the agent. It
   needs a new widget message and a path for existing installs, and doesn't cover a database that is already open.
3. The widget draws from a snapshot of the tiles that isn't backed up, and never opens the database. The most work.
4. Keep the property until Android removes it.

## Decision
- The agent puts the restored database beside the one in use, and it takes its place before LoyScan's next process opens the
  database. Restored pictures count as new. How: [[google-backup]] → How a restore lands.
- The manifest no longer sets the property (`BackupRulesTest.theManifest_doesntAskForTheRestrictedBackupMode`).
- The widget shows the restored cards when LoyScan is next opened. Nothing redraws it before that.
- A process that is still there 5 s after a restore is ended by the agent (chosen by the owner, 2027-01-01).
- Open screens aren't kept off the database during a restore: they show the old cards, and a change made there is lost.
- `LoyScanApplication` still opens nothing ([[2026-12-30-restricted-backup-mode-stays]]): a write during a backup can tear
  the copy ([#318](https://github.com/shockrifle/loyscan/issues/318)).

## Why
- An early open becomes harmless instead of forbidden, so the order in which Android does things doesn't matter, and a
  running LoyScan is covered too.
- A swap in the same process, when the restore finishes, would have connections open on the old files. Android ends the
  process after a restore (see Consequences), so the next one starts with none.

## Consequences
Checked on an Android 16 emulator (2027-01-01), debug builds with temporary logging, without the property, the full app asked
for, a widget placed, pictures dated a year back (how: [[test-backup-on-a-device]]). The card, its store, photo and logo,
the sort order and the backup switch came back in every run:

| Mode | LoyScan before the restore | Backup | Runs |
|---|---|---|---|
| device transfer | not running | with and without a `loyscan.db-wal` | 1 each |
| device transfer | running | with and without a `loyscan.db-wal` | 1 each |
| Google backup | running | with an empty `loyscan.db-wal` | 1 |
| Google backup | not running | with a `loyscan.db-wal` | 1 |
| Google backup, slowed down | opened mid-restore, which opened an empty database and ran the photo sweep | with a `loyscan.db-wal` | 1 |

- After the last run the widget showed the restored card with its photo, once LoyScan had been opened.
- Android called `onRestoreFinished` every time. It then ended the process in 24 of 25 restores, the 7 above and 18 more for
  this question. Once it lived on, with the old database open: the widget's update had opened it just before the restore's
  files came. That wasn't reproduced and its cause isn't known, so the agent ends such a process itself. Forced with
  `android:killAfterRestore="false"` in a test build, an open LoyScan ended 5 s after the restore, Android cleared nothing,
  and the next start had the restored card and its pictures (1 run).
- A restore broken off by killing LoyScan made Android clear all of LoyScan's data, the old cards included. The app can't
  prevent that; it only never opens the unfinished database.
- A **backup** in the full app's process has lost the property's protection too: a placed widget's update can open the
  database while its files are copied. Not seen in these runs, but seen in #319's with the updater still in
  `LoyScanApplication`. The torn copy this could give is [#318](https://github.com/shockrifle/loyscan/issues/318)'s.
- During a restore the phone holds the database twice.
- Not checked: Android 10–15 on a device (the agent's tests cover Android 10's rules), a real new phone's setup (#104), and
  Google's own transport.
