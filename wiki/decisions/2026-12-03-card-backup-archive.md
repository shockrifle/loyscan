# Card backup archive: one lossless zip, imported without overwriting

**Status:** Active · **Date:** 2026-12-03 · **Issue:** [#19](https://github.com/shockrifle/loyscan/issues/19)

## Context
#19 asks for a user-owned, offline backup: export every card to a file the user keeps where they like, and import it
on this or another phone. The issue said only "e.g. JSON + photos in a zip, and/or CSV". Its owner asked for one
card-snapshot format to serve #19, #22 (`.pkpass` import), #24 (opt-in Google backup, whose manual restore points
here) and #25 (sharing one card). Ids were made strings in [[2026-10-12-data-model-v2]] so that imports and restores
merge without clashes. The owner settled the open points in a grilling session on 2026-12-03.

## Options considered
- **Format.** A versioned JSON manifest plus the photo and logo files, in one zip (chosen); CSV only (no photos,
  logos or number rules, so not a restore); both now. Without usage stats, or without photos, were each rejected:
  a restore would lose the "most used" sort, or the photos.
- **An id that is already on the phone.** Skip it (chosen); newer `updatedAt` wins; keep both under a new id; replace
  everything behind a confirm.
- **A catalogue store this app's catalogue lacks** (an archive from a newer or older app). Import its cards under a
  custom store made from the archived store (chosen); skip them and list them.
- **Protection.** A note next to Export that the file isn't encrypted (chosen); nothing; password encryption.
- **Preferences** (the list's sort) in the archive: no (chosen); yes.

## Decision
- The archive is a zip: `cards.json` (`ArchiveManifest` in `app/src/main/java/app/bdaniel/loyscan/data/backup/ArchiveFormat.kt`,
  `formatVersion` 1) and `photos/<name>` for every photo and logo file it names. Every stored card field and every
  custom-store field is written, usage and timestamps included; instants as ISO-8601 text. A catalogue store is
  written by its slug, with the user's logo and its treatment, and its name, colour, barcode format and number rule as
  the fallback below; only one with a logo or a card is written. Values derived on read (barcode content, display
  number) and the preferences are not.
- Import (`RoomBackup.import` in `app/src/main/java/app/bdaniel/loyscan/data/backup/RoomBackup.kt`) never overwrites.
  A card or custom store whose id is here is skipped, and counted as "already on this phone". An archived logo is
  applied only where the phone's store has none (`StoreDao.setLogoWhereNone`). A custom store with a new id is its own
  store even when a store here has its name. A catalogue store this app lacks gets one custom store per import,
  made only when one of its cards is added, carrying the archived number rule so a typed card keeps its barcode.
- All or nothing: a newer `formatVersion` (read first, leniently) is refused as newer. A file with no manifest, an
  entry outside `photos/`, a manifest that doesn't parse strictly, a card whose store isn't in the archive, or a file
  it names that isn't there is refused as "not a LoyScan backup". Every row is written in one transaction. The files
  copied in are deleted on a refusal, a failure or a cancel, and so are those no added row names.
- No encryption: the Settings screen says the file holds the card numbers and photos unencrypted.

## Why
- One lossless format can be a restore (#24) as well as a migration; a subset of the same card shape can be a shared
  card (#25). CSV can't carry photos, logos or number rules.
- Skipping by id makes an import safe to repeat and never loses an edit made on the phone; an import has nothing to
  confirm. "Newer wins" would need photo swaps, and it can lose a change silently.
- A custom store for an unknown slug keeps every card, at the cost of a store that no longer follows the catalogue.
  Made per card added, so importing the same archive twice adds nothing (the plan critic's finding).
- The user picks where the file goes, so a note is enough for this slice; encryption is a decision of its own (a
  password, key derivation, a forgotten password). It isn't an issue yet.
- The sort is a trivial preference; it would tie the card format to settings that change more often.
  [[2026-10-28-datastore-for-user-preferences]] left it for #24 to decide.

## Consequences
- Field and enum names (`BarcodeFormat`, `LogoStyle`, `CardNumberRule`'s) are the file format; `LogoStyle` became
  `@Serializable` for it. `RoomBackupTest.aVersion1Archive_writtenByHand_imports` pins version 1 with a literal written
  by hand. A change to the shape needs `formatVersion` 2 and a reader for 1.
- The archive leaves the app's private storage ([[2026-11-03-card-photos-as-private-files]]) by the user's choice. It
  doesn't change [[2026-11-05-no-cloud-backup-in-v1]]: nothing goes to a cloud unless the user saves the file there. The
  privacy policy says so ([[google-play]]). (Update 2026-12-29: or unless they turn on the Google backup, since #24:
  [[2026-12-16-opt-in-google-backup]].)
- The files an import keeps are recorded inside its transaction: a cancel as it commits throws on the transaction's
  return with the rows already in, and deleting their files then left cards without photos (found in review, test
  `RoomBackupTest.anImportCancelledAsItsTransactionEnds_keepsTheFilesItsRowsName`). The other way round, a commit
  that fails after that, or a cancel just before it commits, leaves copies no row names, for the photo sweep to delete a day later ([[card-photos]]).
- Importing other apps' formats is #291; CSV and encryption are not planned.
