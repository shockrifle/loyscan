# A 1D barcode is at most 592 modules wide

**Status:** Active · **Date:** 2026-12-03 · **Issue:** #285

`BarcodeEncoder` treats a 1D barcode wider than `BarcodeEncoder.MAX_LINEAR_MODULES` (592 modules, quiet zones
included) as content its format can't hold, and tries the next format in its chain ([[zxing-core]] → Contract). The
limit applies everywhere the encoder is used: the card screen, scan mode and the card form's format check.

## Context

ZXing's Code 128 and Codabar writers have no length limit. Before #285, content no other format held was drawn as a
Code 128 of any width (7090 digits on a QR card), with modules far narrower than a pixel, and the card screen gave no
sign that it couldn't be scanned (found in #36).

## Options considered

1. A limit of one whole pixel per module on the card screen of a small phone; a wider 1D barcode falls back (to Code
   128, then QR), and only content nothing holds is not drawn.
2. The same limit, but a wider barcode is not drawn at all, with no fallback.
3. Two pixels per module (1D at most 296 modules, 2D at most 160 a side), with the fallback.
4. A limit worked out at layout time from the real screen, in the composable.

## Decision

Option 1 (the user's choice, 2026-12-03). 592 = the card screen's barcode width on a 360dp phone, 296dp (360dp less
the card's and the white surface's 16dp padding on each side, `DetailScreen`), at 2× density. 2D codes get no limit:
QR version 40, 177 modules + 4 quiet a side, gets more than a pixel a module inside the card screen's 160dp cap at 2×.
The limit is global: scan mode, which has more room, draws the same code as the card screen (the user's choice).

## Why

- Thinner than a pixel, a module can't be drawn at all. The limit marks that, not readability on the card screen
  itself: there 296dp is about 47 mm, so a 592-module barcode has modules of about 0.08 mm, under the 0.13–0.19 mm
  till scanners typically need for Code 128 (review of #286). A cashier scans in scan mode, which runs a 1D barcode
  along the phone's long side (about 95 mm or more, [[card-detail]]), where 592 modules come to about 0.16 mm. Neither
  is tried on a till. A stricter limit (about 360 modules at 0.13 mm on the card screen, or 296 at 2 px) was weighed
  and not taken (the user's choice, 2026-12-03): it would turn Code 128 cards of 28 or more letters (at 360) or 22 or more (at 296) into QR
  codes, which a till that reads only 1D barcodes can't scan.
- Falling back is what the chain already does for content a format can't hold, so a too-wide barcode is one more
  case of it, and the card screen's fallback note names the format drawn ([[card-detail]]).
- Option 3 would turn Code 128 cards of about 22 or more letters, which may scan fine today, into QR codes.
- Option 4 can't be tested in the encoder, and the barcode drawn would depend on the phone.
- One code for both views: a cashier who has seen the card screen's code finds the same one in scan mode.

## Consequences

- A card whose Code 128 holds 49 or more letters (about 98 or more digits) is drawn as a QR code, with "Shown as QR
  code" on the card screen and no note in scan mode. Digits too wide for Code 39, Code 93, ITF or Codabar are drawn as
  Code 128, and GS1 data too wide for GS1-128 as GS1 QR.
- Content too long for QR as well (over 7089 digits or 2953 bytes) is drawn as nothing (`encode` returns `null`).
- `BarcodeEncoder.holdsAsIs` is false for a too-wide number, so the card form flags it for a store without a rule,
  as "Too long for a <format> barcode a till can read.", not "isn't a valid", since the number is valid
  (`BarcodeEncoder.tooWideToRead`; the user's choice, 2026-12-03; [[card-form]]).
- Tests: `BarcodeEncoderTest.linearBarcodeAtMostTheCardScreensWidth_keepsItsFormat_andOneWiderFallsBack`,
  `linearBarcodeTooWideForTheCardScreen_fallsBackToCode128_thenQr`, `contentTooLongForQr_encodesNothing`.
