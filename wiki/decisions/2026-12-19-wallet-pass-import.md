# Wallet passes: the barcode goes through the add-card flow, the file isn't verified

**Status:** Active · **Date:** 2026-12-19 · **Issue:** [#22](https://github.com/shockrifle/loyscan/issues/22)

## Context
#22 asks LoyScan to open Apple Wallet passes (`.pkpass`): a zip with `pass.json` (the pass's data: `barcodes`, the
legacy `barcode`, `organizationName`, `description`, colours), images, `manifest.json` (SHA-1 hashes of the files) and
`signature` (a PKCS#7 signature over the manifest by the issuer's Apple certificate). The issue was two sentences; its
owner settled the open points in a grilling session on 2026-12-19, and the issue body now holds them as criteria,
split into four slices (barcode → add-card flow; name, colour and label; logo; `.pkpasses` bundles).
[[2026-12-03-card-backup-archive]] once named #22 among the users of its archive format; a pass has a format of its
own, so it doesn't go through `ArchiveManifest`.

## Options considered
- **How a pass becomes a card.** The store picker holding the pass's barcode as a scan, as a shared picture does
  ([[add-card]], #77), then the card form (chosen); match `organizationName` to a listed store and open its form;
  save the card at once, with a custom store named after the issuer.
- **Which passes.** Any type with a usable barcode, `voided` and `expirationDate` ignored (chosen); store cards and
  generic passes; store cards only.
- **Which barcode.** The first of `barcodes` with a format LoyScan knows and a non-blank `message`, else the legacy
  `barcode` (chosen); let the user choose when there are several.
- **`messageEncoding`.** Ignored, the message kept as written (chosen, amending the issue's first wording, "decoded
  with `messageEncoding`"); decode with it.
- **What Android hands over.** `VIEW` and `SEND` of `application/vnd.apple.pkpass` (chosen); also
  `application/octet-stream`. `.pkpasses` bundles: yes, in a slice of their own.
- **Trust.** No signature or hash check, size caps (chosen); verify the signature against Apple's certificate; check
  only the manifest's hashes.
- **The same pass twice.** Nothing special (chosen); warn on the same store and number; skip by the pass's serial.

## Decision
- A pass's barcode opens the store picker holding it as a scan; nothing is saved without the card form. The issuer's
  name, colour and logo only pre-fill "Other card"'s new-store form, and the pass's `description` is the card's label
  (later slices; slice 2 below).
- `readPassFile` (`readPass` until slice 3) in `app/src/main/java/app/bdaniel/loyscan/data/pass/WalletPass.kt` takes the first of `barcodes`, then
  `barcode`, whose `format` is `PKBarcodeFormatQR`, `PDF417`, `Aztec` or `Code128` (LoyScan's `QR_CODE`, `PDF_417`,
  `AZTEC`, `CODE_128`) and whose `message` isn't blank or longer than 4,296 characters (a version 40 QR code's
  alphanumeric capacity; added in review, since the message travels in the routes and the saved state), as a plain (non-GS1) scan, the message as written.
- The file is read to its end. It is "not a pass" when it isn't a zip, is cut off, is over 10 MiB, inflates past
  10 MiB in all, or its top-level `pass.json` is missing, over 1 MiB or not a JSON object (a leading byte-order mark is
  allowed). A failure of the stream itself (the provider) is "couldn't be read", since the file may be fine.
- Accepted types: `application/vnd.apple.pkpass`, and `application/vnd.apple.pkpasses` since slice 4 (below). Opening
  the same pass again can add a second card.

## Why
- **Picker, not a guess.** It reuses the tested shared-picture flow with its "Suggested" stores and the card form's
  checks, and never files a card under a wrong store silently. Every other way to add a card ends on the card form.
- **Any type.** The user chose to open the file; refusing a coupon or a ticket helps nobody.
- **`messageEncoding`.** Apple's PassKit reference describes it as the encoding used to turn the message string into
  bytes when the barcode is drawn. The JSON string is text already; LoyScan keeps a scan's content as text and its
  encoder picks the bytes, as for a camera scan.
- **No signature check.** LoyScan reads only the barcode and display data; a forged pass gains nothing a typed
  number doesn't. Checking would need Apple's certificates in the app and a crypto library, and expired certificates
  would reject valid old passes. The caps keep a hostile file from filling memory: the whole file is read (so a file
  over the cap or cut off after `pass.json` is still refused), and inflated bytes are counted, so a zip bomb stops at
  10 MiB.
- **MIME only.** `application/octet-stream` would list LoyScan for every unknown file. Whether real mail, browser and
  file apps send the pass type is a field check.

## Consequences
- A pass sent as `application/octet-stream` doesn't reach LoyScan.
- A pass whose only barcode is in another format (none exist in PassKit today) says it has no barcode, with "Enter the
  number by hand".
- Duplicates are possible, as with a repeated scan.

## Slice 2: name, colour and label (amended 2026-12-20)
The owner settled these in a grilling session on 2026-12-19 and in the slice's plan review.
- **Localised texts.** `organizationName` and `description` are looked up as keys in the pass's
  `<lang>.lproj/pass.strings` (`parsePassStrings` in `app/src/main/java/app/bdaniel/loyscan/data/pass/PassStrings.kt`;
  `Translations` in `WalletPass.kt`). Options: the phone's language list (chosen), LoyScan's own UI language (English or
  Hungarian only), the first language only. For each language the full tag, then each shorter prefix (`zh-Hans-CN`,
  `zh-Hans`, `zh`: Apple names a script's folder `zh-Hans.lproj`; found in review); the first language
  whose file has the key wins (chosen over "the first matching file only": a translation shows whenever one exists for
  any of the phone's languages). Both texts, not only `description`, since Apple treats every pass text as a key; a
  name left as written would show a key such as `ORG_NAME`. A file over 1 MiB is ignored.
- **Colour.** `backgroundColor` `rgb(r, g, b)` maps to the custom-store colour nearest in CIE76 ΔE (Lab), chosen over
  RGB distance: on the dark, muted brand colours passes mostly use, Lab is closer to what the eye sees (`rgb(20, 40,
  100)` goes to blue, where RGB distance picks grey). Known odd picks: pure blue `rgb(0, 0, 255)` lands on purple and
  saddle-brown `rgb(139, 69, 19)` on red; the user can pick another colour on the form. Worked out on 2026-12-19
  outside the app (sRGB to Lab, D65). **Neutrals** (Lab chroma under 5: white, black, greys; the grey swatch is 9.9)
  give the default blue: Lab sent white to teal and black to brown, and many passes are white or black (found in review,
  2026-12-20). The owner's choice was to add black and white to the custom-store colours, a change of its own; until
  then the default. *Amended 2026-12-20 (#340):* white and black are custom-store colours now. A neutral at L* 90 or
  above gives white, at L* 20 or under black, and a grey between keeps the default. Options: exact `#FFFFFF` and
  `#000000` only (off-white and near-black passes, which are common, would still get blue), splitting the neutrals
  by lightness (chosen, the owner's choice), every neutral to the nearer of white and black (no grey keeps the
  default). White and black stay out of the hue search: in it, a dark navy (`#001030`) would go to black and a pale
  yellow (`#FFF5CC`) to white (found in plan review).
- **Caps by cutting.** The name is cut to 100 UTF-16 units and the label to 500, never splitting a character, rather
  than dropped as an over-long barcode message is: the user sees and edits them.
- **Carried on the no-barcode path too** ("Enter the number by hand"), chosen over carrying them only with a barcode.
- **Not a change for Back.** A form that still holds exactly what the pass gave isn't a change (#209), as a routed scan
  isn't; chosen over asking "Discard?" on every untouched import.

## Slice 3: the logo (amended 2026-12-20)
The owner settled these in a grilling session on 2026-12-20; the plan review added the copy on Create and the tests of
each path that deletes a held logo.
- **Which logo.** The first of the top-level `logo@3x.png`, `logo@2x.png` and `logo.png` that decodes as a picture
  (`readPassFile` in `app/src/main/java/app/bdaniel/loyscan/data/pass/WalletPass.kt`, `ContentPassReader.withLogo`).
  Options: in that order (chosen: the largest scale first, and a broken one doesn't cost the logo); by decoded pixel
  size (a bounds decode of each). Logos in `<lang>.lproj/` are ignored (chosen over looking them up as slice 2 looks up
  texts: most passes have only the top-level ones). Each file over 1 MiB (`MAX_PASS_LOGO_BYTES`) is skipped for the
  next, as a big `pass.strings` is ignored: a stated cap, since a real logo is a few kilobytes and Apple's largest
  (`@3x`, 480 × 150) is far under it.
- **Shape.** Stored whole in the middle of a transparent square (`encodeSquareLogo` in
  `app/src/main/java/app/bdaniel/loyscan/data/photos/CardPhotoEncoding.kt`), as a wide logo framed zoomed out in the
  logo crop, at most 512 px a side and decoded sampled down. Options: padded (chosen); the form opens its square crop on
  it (one more step on every import). Store logos are square: the picker's round badge assumes it.
- **Where it waits.** A temporary logo file in the photos' directory, stored when the pass is read, named in the pass's
  details and the routes. Options: that, left to the sweep (chosen); the same, deleted as soon as the picker is left
  without Create (needs the picker and the form to track who owns it); read from the pass again on "Other card" (the
  read grant can be gone after process death or recents, and it needs a second 30 s path). The form holds it as its
  logo but doesn't own it (`CustomStoreViewModel.discardOwned`): nothing the form does deletes it, so "Other card"
  again finds it, and Create gives the store a copy (`CardPhotos.stagePhoto`), so two stores from one pass don't share a
  file that deleting one would take. One no store names is deleted by `CardPhotoSweepCallback` after a day. This
  changes the feature's Privacy line: the logo is the one part of a pass that is kept.
- **Back.** The pass's logo, untouched, isn't a change, as its name and colour aren't
  ([[2026-11-26-unsaved-changes-on-back]], amended); removing, replacing or cutting it is.

## Slice 4: bundles (amended 2026-12-20)
The owner settled the first four points in a grilling session on 2026-12-20; the plan review added the rest.
- **How a tapped pass reaches the picker.** The bundle is read once, whole, and each pass's barcode and details are kept
  in the pass screen's saved state; a tapped one opens the store picker as a single pass's do (chosen). Options: every
  pass's logo stored as it is read (chosen: one rule with slice 3, and the sweep takes the unused ones) or only the
  tapped one's (its bytes held in memory, gone after process death); the route carrying the bundle's URI and the
  entry's name, read again on tap (the read grant can be gone after process death or recents, as slice 3 found).
- **Limits.** The bundle shares a single pass's file caps, 10 MiB and 10 MiB inflated over all its entries, and the one
  30 s read; each pass keeps its own caps inside it; at most 20 passes (`MAX_BUNDLED_PASSES`). Options: 20 (chosen) or
  50 (closer to the 30 s on a slow phone, each logo stored as it is read). The 20 count passes, not entries, so junk
  entries can't push passes out. Any failure of the bundle's own file while one of its passes is read (cut off, past a
  cap) is the bundle's (`BundleFailure`), not that pass's, and a pass read inside the bundle passes it on (review: a last entry read whole could swallow it): a bundle cut short isn't a shorter list. Each entry is read to
  its end through the count, past the end of the pass's own zip, so a tail can't inflate uncounted. At most 10 MiB of
  logos (`MAX_BUNDLE_LOGO_BYTES`) are kept while it is read (20 passes × 3 logos × 1 MiB would be 60 MiB); a pass past
  it is listed without one (plan review).
- **Which entries.** Top-level entries named `*.pkpass`, in any letter case, that read as passes, in the zip's order; a
  pass without a usable barcode is listed, and tapping it opens the picker for a number typed by hand. Options: those
  (chosen); only passes with a barcode. A bundle in a bundle isn't a pass. A bundle with none left is "not a pass", with
  slice 1's message.
- **Told by content, not type.** A file without a top-level `pass.json` whose `*.pkpass` entries are passes is a bundle,
  whatever type it came with: a sender may give a `VIEW` its URI alone, and the one reader needs no second path. A file
  with a top-level `pass.json` is a pass; its `*.pkpass` entries, if any, aren't read as passes.
- **Rows and a bundle of one.** A row is the pass's name over its description, one alone when the other is blank, or
  "Pass N" ("Wallet-kártya N") by its place when both are; the entry's file name was the other option (often
  meaningless). A bundle of one pass is that pass all the way: no list, and Back from its picker returns to the card
  list. From a list, the picker opens above it, so Back returns to the list.
- **Saved state.** The list is kept as one plain string list a field, not as JSON, which would escape a control
  character as six: 20 passes at their caps (4,296-character messages) stay under 256 KiB
  (`SharedPassViewModelTest.aBundleOf20PassesAtTheirCaps_savesUnder256KiB`).
