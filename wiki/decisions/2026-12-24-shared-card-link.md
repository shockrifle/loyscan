# Sharing a card: a link with the card in its fragment, read into the card form

**Status:** Active (slices 1 and 2; amended 2026-12-28, #349) · **Date:** 2026-12-24 · **Issue:** [#25](https://github.com/shockrifle/loyscan/issues/25)

## Context
#25 asks for one card to be sent to someone else who uses LoyScan, as a snapshot copy: no server, no live shared
card. Its owner settled the open points in a refinement on 2026-12-24 and split it into slices: slice 1 is the link
(share it, open it, save the card); "Show as QR" and recognising the link in the scanner, the hosted fallback page with
`assetlinks.json` and `autoVerify`, and a field check stay open in the issue. A card's barcode type is the card's own
since #187 ([[2026-11-20-barcode-type-per-card]]), and a typed card's barcode depends on its store's number rule, which
the receiver's catalogue may not have ([[2026-12-03-card-backup-archive]] solved the same for archives).

## Options considered
1. **Payload:** (a) versioned JSON through `kotlinx.serialization`, base64url; (b) CBOR or protobuf, base64url (a new
   dependency, a smaller QR later); (c) a readable query string.
2. **What a card's store carries:** (a) its id plus name, colour, starting type and number rule, always; (b) id, name
   and colour; (c) the id alone.
3. **The link:** (a) `https://bdaniel.app/loyscan/add`; (b) `https://bdaniel.app/add`; (c) a GitHub Pages address.
4. **The warning** that the recipient can use the card's points or benefits: (a) a confirm dialog every time; (b) a line
   in the shared message; (c) a dialog with "Don't show again".
5. **Receiving:** (a) a read-only preview with Add; (b) the card form, pre-filled.
6. **A store the receiver lacks** is made: (a) when the link is opened, by id; (b) through the new-store form first;
   (c) only when the card is saved.

## Decision
1a, 2a, 3a, 4b, 5b, 6a (the owner's choices, 2026-12-24). *Since 2026-12-28 6c, not 6a* (the owner's choice, #349; below).
- The link is `https://bdaniel.app/loyscan/add#<fragment>`, the fragment a `SharedCard` as JSON (UTF-8), base64url
  without padding: `v` (1), `store` (`id`, `custom`, `name`, `color`, `format`, `rule`), `label`, `number`,
  `scannedFormat`, `barcodeFormat` (`app/src/main/java/app/bdaniel/loyscan/data/share/CardLink.kt`). A null is left
  out. Never the note, photos, usage, the card's id or times, nor the store's logo.
- Reading: the version first, leniently; above 1 is `Newer` ("needs a newer LoyScan"), below 1 or none is `NotACard`.
  Then strictly: an unknown key or enum name is `NotACard`, so **a new field or a new `BarcodeFormat` value needs
  version 2**. Also `NotACard`: not base64url or UTF-8, a fragment over 64 KiB, a rule failing its own checks, a blank
  number or store name, a number over 7,089 characters (a version 40 QR code's numeric capacity), a label over 500 or a
  name over 100 (a Wallet pass's caps, [[2026-12-19-wallet-pass-import]]), a colour not `#RRGGBB`, a scan whose
  `barcodeFormat` isn't its `scannedFormat`, a custom store's id not a UUID in lower case, a catalogue id not a slug of
  at most 64 characters, a rule whose `padLength` is over 7,089 (*added in review, 2026-12-24*: a rule from a link isn't
  ours, as the catalogue's are, and a pad of a billion would build a gigabyte for the barcode; its other parts are
  bounded by the fragment's cap). The 64 KiB cap is applied where the intent is read too, before the route
  (`Intent.sharedCardLink` in `app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`).
- Writing (`CardLink.of`) returns a link only if it reads back as the same card, so a card over a cap has none and
  LoyScan never writes a link it refuses.
- The shared message holds the warning line and the link. Receiving opens the card form pre-filled; a store is looked up
  by id when the link is opened ([[share-card]]).
- *Amended 2026-12-28 (#349):* a store the receiver lacks is made **when the card is saved** (6c), in one transaction with
  the card, both or neither. Until then the card form's route carries it, so it outlasts process death.
- *Added for slice 2, 2026-12-24 (the owner's choices):* "Show as QR" draws **the link itself** as the QR code, not the
  bare payload, at error correction L; a card whose link is over a QR code's 2,953 bytes has no QR code and says so,
  and the link's caps stay as they are (lowering them to fit a QR code would refuse big links already sent). A scan
  counts as a card link only when it is a **QR code** whose text is exactly `https://bdaniel.app/loyscan/add#` and
  base64url, nothing before or after (`CardLink.fragmentIn`): the page without `#`, a trailing newline or another
  format is an ordinary code for the store picker; `#` with nothing after says it isn't a card. Every entry that scans
  counts (the scanner, a picture picked in it, "Other card", a picture shared to LoyScan); a Wallet pass's barcode
  stays the pass's.

## Why
- The QR code holds the link because any phone's camera can follow a link, to LoyScan or, once it is hosted, to the
  page that offers it; the bare payload, about a third smaller, would be unreadable text outside LoyScan and a second
  format to recognise. Only a QR code counts because only it carries a link of that size and is what "Show as QR"
  draws; a shop could print a card link in another format only by copying one, and then it is kept as it is.
- JSON is already how LoyScan writes cards (the archive's `ArchiveManifest`) and rules (the catalogue), so a link needs
  no new dependency; a few hundred bytes don't need a binary format, and base64url keeps the fragment safe in any URL.
  Version and strictness are the archive's: a newer link is told apart from a damaged one, and the user is told which.
- The rule travels with the store because a typed card's barcode is made by it: without it a fallback store would draw
  another barcode. The receiver's own store, when it has one by that id, wins, as an archive's catalogue store does.
- The fragment is never sent to a server by a browser, so the page that will host the "get LoyScan" fallback never
  sees a card number. The path under `/loyscan/` keeps the owner's domain free for other things.
- The id checks exist because a link is input from anyone: a custom store saved under a catalogue slug would be taken
  over by the catalogue when it ships that slug (`CatalogueDatabaseCallback` updates rows by id), and an id is a primary
  key. The caps keep a hostile link from carrying megabytes into the routes and the saved state (inferred; the same
  reason as the pass's message cap).
- 6c replaced 6a because a link is input from anyone: under 6a each opening of a crafted link, with a new UUID each time,
  added a store to the picker with nothing confirmed, and App Links would open such links in LoyScan directly. 6a
  matched "Other card", but there the user makes the store on a form of its own. One transaction, because a store whose
  card failed to save would be the same leftover.
- The warning in the message reaches the person who receives the card, every time, without a dialog in the sender's
  way (the owner's choice).

## Consequences
- Until the fallback page, `assetlinks.json` and `autoVerify` exist (a later slice, after Play's signing certificate,
  #74/#75), Android 12+ opens the link in the browser unless the user turns on LoyScan's supported links in "Open by
  default"; the browser then finds no page.
- The privacy policy says a shared card leaves the phone in a message the user sends ([[google-play]]). "Show as QR"
  changes nothing there: the code is on the screen, and LoyScan sends nothing (slice 2).
- A QR code whose text is exactly a card link can't be saved as an ordinary QR card from a scan; it can still be typed.
- Tests: `data/share/CardLinkTest`, `ui/barcode/CardLinkQrCodeTest`.
