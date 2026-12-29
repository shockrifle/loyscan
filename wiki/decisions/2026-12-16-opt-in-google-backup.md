# Opt-in Google backup: Android's Auto Backup behind our own agent

**Status:** Active · **Date:** 2026-12-16 · **Issue:** [#24](https://github.com/shockrifle/loyscan/issues/24) · amends
[[2026-11-05-no-cloud-backup-in-v1]]

## Context
Nothing protected a user's cards against a reinstall or a lost phone but an export they remembered to make
([[backup-and-restore]]). [[2026-11-05-no-cloud-backup-in-v1]] had emptied the cloud backup, because it ran unasked, and
left an opt-in to #24. The owner settled the open points on 2026-12-16 and chose to ship it in v1.

## Options considered
- **Where the copy goes.** Android's Auto Backup to the user's own Google account (chosen). Syncing to Google Drive needs
  the `INTERNET` permission, a sign-in and Drive's API. A backend of our own makes us a holder of everyone's cards.
- **What gates it.** A `BackupAgent` that reads the user's choice (chosen). The rules files are static: they can't know it.
- **What it carries.** Everything a transfer to a new phone carries, the settings included (chosen); the cards and
  photos only; everything but the app lock.
- **Over Android's 25 MB.** The cards first, then the photos that fit (chosen); all photos or none; only a warning.
- **After it is turned off.** Overwrite the copy with a file that holds no cards (chosen); leave the copy and say so.
- **A phone with no screen lock**, whose backup isn't end-to-end encrypted: back it up too (chosen); skip it.
- **The phone's own backup switched off.** A note that is always there while the switch is on (chosen); reading the
  hidden `backup_enabled` setting, which has no public API.

## Decision
- `LoyScanBackupAgent` (`app/src/main/java/app/bdaniel/loyscan/data/backup/LoyScanBackupAgent.kt`) reads the transport's
  flags. A device-to-device transfer gets the platform's default, everything. The cloud gets nothing, the planned files,
  or the one file that replaces the copy, by the stored choice (`CloudBackup`: never on, on, turned off;
  [[2026-10-28-datastore-for-user-preferences]]). A choice that can't be read counts as never on.
- `CloudBackupFiles` (`app/src/main/java/app/bdaniel/loyscan/data/backup/CloudBackupFiles.kt`) plans the files: the
  database and the settings always, then logos, then photos by their card's last use, each while it fits. A file costs its
  size in 512-byte blocks and three more for its headers; 256 KB stay free for what Android adds.
- `data_extraction_rules.xml` (Android 12+) lets `<cloud-backup>` have `database` and `file`. The agent's own
  `fullBackupFile` calls don't consult the rules, but the platform's restore does. `backup_rules.xml` (10–11) stays gated
  to device transfers: a restore on those versions ignores `requireFlags` (tested on both).
- The manifest sets `fullBackupOnly` (with an agent Android would otherwise ask for key/value backups) and
  `PROPERTY_USE_RESTRICTED_BACKUP_MODE`. `restoreAnyVersion` stays off, so a newer version's database isn't restored into
  an older app ([[2026-11-05-room-schema-frozen-from-v2]]).
- No `BackupManager.dataChanged()`: its documentation says it works only for key/value backups.

## Why
- The user's own account, through the system they already use for the rest of the phone, needs no permission, no sign-in
  and no server, so "LoyScan has no internet access" stays true.
- Restoring the settings keeps the switch on after a reinstall. Otherwise protection would lapse without the user noticing.
- Android uploads nothing at all from an app over the limit, so a few photos too many would cost the user their cards.
- An app can't delete its copy, and Android skips an empty backup (`Error -1002`, [[test-backup-on-a-device]]), so "off"
  without the replacing file would leave the cards in the account.

## Consequences
- The agent is the gate on Android 12+: without it in the manifest the rules would send the cards unasked.
  `BackupRulesTest.theManifest_namesTheBackupAgent_whichDecidesWhatGoesToTheCloud` pins it.
- **Restricted mode is discouraged.** Android's documentation (`PackageManager.PROPERTY_USE_RESTRICTED_BACKUP_MODE`, API 36)
  advises against `true` "unless absolutely necessary" and may drop it. We set it because `LoyScanApplication` starts the
  widget updater, which could open the database while a restore replaces it. Not checked on an Android 16 device, and
  the phone check (Android 15, a build without logs) couldn't show whether the updater starts. It is a
  documented setting doing what it is for, so it has no page under `hacks/`; if Android drops it, the updater has to stay
  out of a backup's process some other way. Open: [#319](https://github.com/shockrifle/loyscan/issues/319).
- The old copy goes at the next backup, about a day later, not at once.
- The agent copies the database's files as they are, with the write-ahead log, as the platform's default does. A write in
  the middle of a backup could tear the copy. The transfer to a new phone has always had this risk, but it runs once; a
  daily backup meets it more often. Accepted, because Android runs backups on an idle phone. The next
  backup replaces a bad copy, but a phone lost before that restores it, and the cards in it may be lost. Open:
  [#318](https://github.com/shockrifle/loyscan/issues/318).
- Checked on an Android 15 phone with the local transport (2026-12-17): never on sends nothing, on comes back whole, and
  turning it off replaces the copy ([[test-backup-on-a-device]]). Not checked: Google's own transport.
- A restored card whose photo didn't fit shows as having none (#87, [[card-photos]]).
- Play's Data safety page doesn't mention Android's own backup ([[google-play]]).
