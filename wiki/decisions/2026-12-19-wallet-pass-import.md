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
  (later slices).
- `readPass` in `app/src/main/java/app/bdaniel/loyscan/data/pass/WalletPass.kt` takes the first of `barcodes`, then
  `barcode`, whose `format` is `PKBarcodeFormatQR`, `PDF417`, `Aztec` or `Code128` (LoyScan's `QR_CODE`, `PDF_417`,
  `AZTEC`, `CODE_128`) and whose `message` isn't blank or longer than 4,296 characters (a version 40 QR code's
  alphanumeric capacity; added in review, since the message travels in the routes and the saved state), as a plain (non-GS1) scan, the message as written.
- The file is read to its end. It is "not a pass" when it isn't a zip, is cut off, is over 10 MiB, inflates past
  10 MiB in all, or its top-level `pass.json` is missing, over 1 MiB or not a JSON object (a leading byte-order mark is
  allowed). A failure of the stream itself (the provider) is "couldn't be read", since the file may be fine.
- Accepted types: `application/vnd.apple.pkpass` only. Opening the same pass again can add a second card.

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
