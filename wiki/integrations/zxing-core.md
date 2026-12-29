# ZXing core (barcode drawing)

The barcode on the detail screen, and a shared card's link as a QR code ([[share-card]]), are encoded with **ZXing core 3.5.4** (`com.google.zxing:core`, Apache-2.0): pure
Java, no Android or network code. Only its writers are used, in `BarcodeEncoder`
(`app/src/main/java/app/bdaniel/loyscan/ui/barcode/BarcodeEncoder.kt`); Compose draws the result
(`app/src/main/java/app/bdaniel/loyscan/ui/barcode/Barcode.kt`). Scanning is a separate library: [[zxing-cpp]].

## Contract

- `BarcodeEncoder.encode(content, format)` returns an `EncodedBarcode` (module grid, the format actually used, and the `content` encoded, with the EAN/UPC check digit ZXing adds) or
  `null` in two cases (#36, #285): empty content, and content no format in the chain can draw. **A 1D barcode wider
  than `BarcodeEncoder.MAX_LINEAR_MODULES` (592 modules, quiet zones included) counts as content its format can't
  hold**, so the chain moves on ([[2026-12-03-linear-barcode-width-limit]]). ZXing's Code 128 and Codabar writers have
  no length limit, so before #285 ASCII content of any length was drawn, in Code 128 if nothing before it held it (7090
  digits on a QR card), with modules far narrower than a pixel. Now 48 letters keep Code 128 (585 modules) and 49 go to
  QR (596); digits too wide for Code 39, Code 93, ITF or Codabar go to Code 128, which pairs them; GS1 data too wide
  for GS1-128 goes to GS1 QR. Tests: `BarcodeEncoderTest.linearBarcodeAtMostTheCardScreensWidth_keepsItsFormat_andOneWiderFallsBack`
  (each 1D format's width at the limit, worked out by hand), `linearBarcodeTooWideForTheCardScreen_fallsBackToCode128_thenQr`,
  `gs1ContentTooWideForGs1_128_fallsBackToGs1Qr`. So `null` is content too long for QR as well: QR version 40-L
  holds 2953 bytes or 7089 digits, so 7090 digits are drawn in nothing (`contentTooLongForQr_encodesNothing`), and
  2953 Latin-1 letters are drawn as QR from every format (as GS1 QR on a GS1 QR card, its own format) and 2954 are not
  drawn at all (`contentAtQrByteCapacity_fallsBackToQr`, `contentNoFormatCanHold_encodesNothing`); text beyond
  Latin-1 goes in as UTF-8 bytes, so it holds fewer letters. The card screen then draws no barcode and says the number is too long to show as one ([[card-detail]]). It tries the
  card's format, then `CODE_128`, then `QR_CODE` (#4); for a GS1 format
  (`BarcodeFormat.isGs1`) whose content is a GS1 element string (`Gs1.humanReadable`) `GS1_128`, then `GS1_QR_CODE`,
  so GS1 data keeps its mark (#45). Other content, e.g. a number typed for a DataBar store, falls back without an
  FNC1, which would make a GS1 till reject it. Test: `BarcodeEncoderTest.nonGs1ContentOnAGs1Card_fallsBackWithoutTheGs1Mark`. The returned `format`
  says which one worked.
- Encoding is at size 0×0: ZXing then returns the smallest matrix, one pixel per module, and a single row for 1D
  formats. The screen scales it (`barcodeRects`): whole-pixel modules when there's room, so all bars of one width
  match; 1D barcodes are stretched to the full height (in an area taller than wide they run down its height instead,
  turned a quarter: scan mode in portrait, [[card-detail]], #34), 2D ones keep square modules and are never turned.
- **No ECI, ever (#214).** With `EncodeHintType.CHARACTER_SET` set, ZXing writes an ECI segment into Aztec, Data
  Matrix (compact mode), PDF417 and QR codes, even for ASCII. Printed cards carry none: a scanned QR card with Á and Ő
  held its UTF-8 bytes in plain byte mode, while the redraw started with ECI 26 (UTF-8). A till set to pass ECIs on
  would send `\000026` in front of the data, or reject the code. So `BarcodeEncoder` never passes a charset hint
  (`hintsFor`): text ISO-8859-1 can hold goes in as it is (one byte per letter, ZXing's default), and other text goes
  to the 2D writers as its UTF-8 bytes, one character per byte (`asBytesFor`), GS1 Data Matrix and GS1 QR included.
  The 1D writers get the text as it is: they reject non-ASCII anyway, and a UTF-8 lead byte U+00F1–F4 would be a
  Code 128 function character. The scanned code's own ECI can't be followed instead: [[zxing-cpp]] 3.1.1 doesn't say
  whether a code had one. Tests: `BarcodeEncoderTest.nonLatin1Content_inQr_readsBackWithoutAnEci`,
  `nonLatin1Content_isWrittenAsItsUtf8BytesWithoutAnEci`, `nonLatin1Gs1Content_keepsItsGs1MarkWithoutAnEci`,
  `latin1AccentedContent_isWrittenAsLatin1Bytes`, `latin1Content_isEncodedWithoutACharsetHeader`.
  **How a test sees an ECI** (ZXing 3.5.4's reader, which strips the segment from the text): QR's symbology identifier
  is `]Q2` with one, `]Q1` without (GS1: `]Q4` / `]Q3`); GS1 Data Matrix `]d5` / `]d2`. Aztec and PDF417 report `]z0`
  and `]L0` either way, and plain Data Matrix `]d1`, but these readers decode a code with ECI 26 as UTF-8 and one
  without as ISO-8859-1, so UTF-8 bytes with no ECI read back as `KÃ¡rtya Å\u0090 42` for `Kártya Ő 42`: the
  test compares with that, written out by hand. The QR reader guesses UTF-8 and returns the text itself; its
  `BYTE_SEGMENTS` give the bytes.
- `BarcodeEncoderTest` decodes every format with ZXing's own `MultiFormatReader`, so a format that stops encoding
  correctly fails the build.

## Quirks

- **No DataBar writers.** ZXing core reads `RSS_14` / `RSS_EXPANDED` but can't write them, and has no DataBar
  Limited at all. `DATABAR*` cards are always drawn as `GS1_128` with the same content (as `CODE_128` until #45), and
  the detail screen says so under the barcode ([[card-detail]] → Fallback note). Whether tills accept that is unknown.
- **EAN and UPC writers complete a short number.** The EAN-13, EAN-8, UPC-A and UPC-E writers also accept the number
  without its check digit (12, 7, 11, 7 digits) and add the one they compute, so a typed number one digit short draws
  as a different, valid-looking number. `EncodedBarcode.content` is that completed number (#54): the input plus the
  check digit, computed as ZXing does (GTIN mod 10, over the UPC-A expansion for UPC-E, `UPCEReader.convertUPCEtoUPCA`);
  for any other content it is the input as given, without the GS1 mark (a leading FNC1, a GS1 QR code's `%%`).
  `BarcodeEncoder.holdsAsIs` is true only when the format drawn is the card's and `content` is the input; the card form
  uses it where no store rule applies ([[card-form]]), the card screen compares `content` to say what the
  barcode holds ([[card-detail]] → Encoded number note). Found in review, 2026-10-22. Tests: `BarcodeEncoderTest.holdsAsIs_…`,
  `aNumberOneDigitShort_isDrawnWithTheCheckDigitZxingAdds` (read back with ZXing's reader), `contentDrawnAsIs_isTheContent`.
- **GS1-128 needs an escape character, not a hint.** ZXing has no GS1-128 format: it is Code 128 with a leading FNC1.
  `EncodeHintType.GS1_FORMAT` doesn't add that FNC1 to Code 128. In 3.5.3 `Code128Writer` reads only `CODE128_COMPACT`
  and `FORCE_CODE_SET` (checked in its bytecode, 2026-10-20; the class is unchanged in 3.5.4), and the GS1 hint is read only by 2D writers. Instead,
  the Code 128 writer writes FNC1–FNC4 for the characters U+00F1–U+00F4 (`ñ` `ò` `ó` `ô`), so `BarcodeEncoder` puts
  U+00F1 in front of `GS1_128` content (`withFnc1For`). Test: `BarcodeEncoderTest.gs1_128_isCode128WithALeadingFnc1`.
  ZXing's reader reports symbology identifier `]C1` for GS1-128 and `]C0` for plain Code 128. *Correction 2026-10-20:* this
  page used to say `GS1_FORMAT` adds the FNC1.
  The FNC1 that ends a variable-length GS1 field comes from a scan as GS (U+001D, [[zxing-cpp]] → Contract), and is
  drawn as FNC1 too, as the GS1 spec asks. As itself, GS would be a literal character in code set A, which also needs a
  code set switch (#42). Test: `BarcodeEncoderTest.gs1_128_separatorIsDrawnAsFnc1`. ZXing's own reader returns such an
  FNC1 as GS only with `DecodeHintType.ASSUME_GS1`, and then puts `]C1` in front of the text. A DataBar card falls back to
  GS1-128, so the same applies to it (#45).
- **GS1 Data Matrix and GS1 QR come from hints** (#45). `EncodeHintType.GS1_FORMAT` makes the 2D writers start with
  FNC1, but `DataMatrixWriter` reads it only together with `DATA_MATRIX_COMPACT` (its minimal encoder, which also
  writes each GS as FNC1, per its source; a read-back test can't check this, since ZXing's reader returns a literal GS
  and an FNC1 alike); its default encoder ignores it (3.5.3 source, unchanged in 3.5.4). In a QR code a GS in byte mode already is
  GS1's FNC1. In alphanumeric mode, which ZXing picks when every character fits it, a single `%` means FNC1 and the
  `%` sign is `%%`; ZXing doesn't escape it, so `BarcodeEncoder` doubles `%` for such content (`withFnc1For`). ZXing's
  reader reports `]d2` / `]Q3` for them (`]d1` / `]Q1` plain). Its Data Matrix reader returns every FNC1 as GS, the
  leading one too, so the read-back test drops that one. Tests: `BarcodeEncoderTest.gs1DataMatrixAndQr_areDrawnInGs1Mode`,
  `gs1DataMatrixAndQr_separatorReadsBackAsASeparator`, `gs1Qr_percentSignIsNotReadAsASeparator`. Aztec and PDF417
  have no GS1 mode in ZXing core.
- **Those four characters are never letters in Code 128.** Because of the same escape mapping, Code 128 content that
  contains `ñ`, `ò`, `ó` or `ô` would be written with a function character in that place, not the letter, and no error
  is raised. So `BarcodeEncoder` skips Code 128 (and GS1-128) for such content (`CODE_128_ESCAPES`), and the chain
  moves on to QR, without an ECI (one byte per letter for Latin-1 text, UTF-8 bytes otherwise). GS1-128, and a DataBar card's GS1-128 fallback, move on to GS1 QR instead (#45). Test:
  `BarcodeEncoderTest.code128ContentWithAnEscapeCharacter_fallsBackToQr` (#46).
- **Data Matrix throws on a charset hint for non-Latin-1 text.** Its default encoder rejects such text with a
  `CHARACTER_SET` hint ("Message contains characters outside ISO-8859-1 encoding", 3.5.4), so before #214 a Data
  Matrix card with, say, Ő fell back to QR (and Code 128 before it, which rejects it too). Given the UTF-8 bytes as
  ISO-8859-1 text it encodes them, so such a card is now drawn as Data Matrix and `holdsAsIs` is true. Test:
  `BarcodeEncoderTest.nonLatin1Content_holdsAsDataMatrix`.
- **Rejection is an exception.** 1D writers throw `IllegalArgumentException` for content they can't hold (EAN-13 with
  the wrong length or check digit, a non-ASCII character in Code 128, an odd-length ITF). For content too long, QR
  ("Data too big") and PDF417 throw `WriterException`, Aztec and Data Matrix `IllegalArgumentException` (3.5.4, checked
  2026-12-03, #36). `BarcodeEncoder` catches both and moves to the next format. The Code 128 and Codabar writers have no
  length limit: 7090 digits encode in either; `BarcodeEncoder` drops a 1D result wider than `MAX_LINEAR_MODULES`
  itself (#285, see Contract).
- **ZXing's quiet zones are too narrow or missing.** At size 0 the 1D writers split a 9–10-module margin over both
  sides (4–5 each; EAN-13 needs 11 on the left, Code 128 10 a side), QR gets 4, Aztec and Data Matrix none. A fixed
  screen padding doesn't fix it: a 2D code drawn at full width (scan mode; PDF417 on the card too) has modules wider
  than 16dp. So `BarcodeEncoder` asks
  for `MARGIN = 0` and `EncodedBarcode` adds each symbology's own minimum in modules (`quietZoneModules`: 11 for 1D,
  4 for QR, 2 for Aztec, Data Matrix and PDF417; the same for their GS1 forms). Test: `BarcodeEncoderTest.everyBarcode_carriesItsSymbologysQuietZone`;
  the read-back test draws barcodes with no extra border, and UPC-E and Data Matrix fail to read without it.
- Barcodes are black on white in both themes: scanners need dark bars on a light background.
