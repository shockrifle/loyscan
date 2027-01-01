# Test backup and device-to-device transfer on one phone

Checks what Android's backup actually carries for LoyScan, on a single phone, without touching the user's own install
or cards. It uses the `smoke` build (`app.bdaniel.loyscan.smoke`, same backup rules, separate data; [[build-and-run]])
and the platform's local backup transport, which can pretend to be a device-to-device (D2D) transfer. First run
2026-11-12 for #71/#104; the result is in [[2026-11-05-no-cloud-backup-in-v1]] → Consequences. The opt-in Google backup
([[google-backup]]) was checked the same way on 2026-12-17, results below.

## Steps

```sh
P=app.bdaniel.loyscan.smoke
./gradlew installSmoke                      # then add a card with a photo and change the sort order in the app
adb shell bmgr transport                    # note the selected transport (the one marked *) to put back later
adb shell settings put secure backup_local_transport_parameters is_device_transfer=true   # omit for a cloud-mode run
adb shell bmgr transport com.android.localtransport/.LocalTransport
adb shell bmgr backupnow --non-incremental $P
adb shell bmgr backupnow @pm@               # the package metadata a restore needs
adb shell am force-stop $P && adb shell pm clear $P
adb shell bmgr restore 1 $P                 # 1 = the local transport's only set (`bmgr list sets`: "Local disk image")
# open the app: the card, its photo and the sort order should be back
```

### The Google backup (cloud mode)

Leave `is_device_transfer` unset, and run the backup, clear and restore lines above once per state of the switch
"Back up to Google". What each gave on Android 15 (2026-12-17, the minified smoke build):

| Switch | The backup took | After clear and restore |
|---|---|---|
| never turned on, one card with a photo | nothing: `Error -1002`, "Transport rejected package" | not run: there is no copy |
| on | `loyscan.db`, `loyscan.db-wal`, `user_preferences.preferences_pb`, the photo | the card, its photo, the sort order and the switch, on |
| turned off, over the copy above | `google_backup_off.txt` only | no cards, the switch off |
| never turned on, with `is_device_transfer=true` | everything, the database included | the card |

### Android 16: with or without the app's own process

From Android 16 on a backup or a restore can start `LoyScanApplication`, not only the agent, when the transport asks for it.
Results: [[2027-01-01-restore-beside-the-database-in-use]] (2027-01-01), and with the manifest property that prevented it until #367,
[[2026-12-30-restricted-backup-mode-stays]]. For both:

- Place a widget first: without one its updater never reads the database.
- The local transport asks for the full app when its parameters name the package. Parameters are separated by commas:
  `adb shell settings put secure backup_local_transport_parameters no_restricted_mode_packages=$P,is_device_transfer=true`.
- End LoyScan's process before a backup, or the backup runs in it. `am kill` can leave a recently used app running, and
  a force-stopped app may not be backed up; on a debug build `adb shell run-as <package> kill -9 <pid>` ends it.
- Which class ran and who opened the database shows only in a build with temporary log lines. A small restore ends before
  the updater gets to the database: add about 20 MB under `files/` (the local transport takes 25 MB at most).
- Date the photos back (`touch -d 2026-01-01T00:00:00 files/card_photos/*` in `run-as`): the orphan sweep spares files of
  the last day, so fresh ones hide a loss.
- To open the database in the middle of a restore, slow the restore down: a temporary `Thread.sleep` in
  `LoyScanBackupAgent.onRestoreFile`, then open LoyScan while it runs. Small restores end too soon.
- To have LoyScan's process outlive a restore, which Android rarely lets it, set `android:killAfterRestore="false"` on
  `<application>` in a test build. The agent then ends it after 5 s (`LoyScanBackupAgent.onRestoreFinished`).
- A backup with and one without a `loyscan.db-wal` restore differently ([[2026-12-30-restore-beside-an-old-write-ahead-file]]). For one without: `sqlite3
  databases/loyscan.db 'PRAGMA wal_checkpoint(TRUNCATE); PRAGMA journal_mode=DELETE;'` in `run-as`, LoyScan stopped.
- `pm clear` starts LoyScan by itself a moment later, through the placed widget, and the restore then runs in that
  process. Note `pidof` before each restore: running or not are two different cases.
- `pm clear` and a restore leave the widget placed, which a real reinstall doesn't. For that, run `bmgr autorestore true`,
  uninstall, and install again: Android restores during the install.

The local transport stands in for Google's: how Google's own servers keep and replace the copy isn't covered.

`adb logcat -d | grep "file_backup_helper:    Name:"` lists every file the backup took. Afterwards:
`adb shell settings delete secure backup_local_transport_parameters`, `adb shell bmgr transport <the noted one>`,
`adb uninstall $P`. The local transport keeps its set after that; the next run's backup overwrites it, so always
back up before restoring.

## Traps

- **Nothing is restored, with "No more packages" in logcat and `restoreFinished: 0`**, after the first use of the local transport: back up
  `@pm@` once *before* the package too. The `bmgr restore` of a package that was in the set also prints `onUpdate: 1 = <package>`.
- **LoyScan is empty after a restore that broke off** (LoyScan killed meanwhile): Android cleared its data, by design.
- **"Backup is not allowed"** for the package: it is in the *stopped* state (just installed, or `am force-stop`ped), and
  the platform doesn't back up a stopped app. Open the app once, then back up.
- **Restore reports success but the app is empty**, with `No metadata for <package>` in logcat: the restore set has no
  `@pm@` record for it. Back up `@pm@` (above) and restore again; the app's data from the earlier backup is still there.
- **A card shows no photo after the restore** but `card_photos/` was in the backup: check the photo was saved on the
  card before the backup (its tile shows the picture). A picked photo that was never saved stays in `card_photos/`
  until the orphan sweep ([[card-photos]], #95), so a device transfer carries it without any card naming it (the Google backup takes only the files a
  card or a store names).
- **A card's data is gone after "Size quota exceeded"**: the backup kept nothing, so a restore after `pm clear` has nothing
  to give back.
- **`Error -1002`** in a cloud-mode run means the app offered no data. That is right while "Back up to Google" was never
  turned on. A rejected backup leaves an earlier copy in place, so restore only after a backup that succeeded.
- `uiautomator dump` can fail with "null root node" (it did on 2026-12-17): go by screenshots.
- `run-as` doesn't work on the smoke build (not debuggable), so check the result in the app, not on disk.
