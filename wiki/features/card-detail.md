# Card detail

Shows one card at the checkout: a band in the store's brand color with Back, Edit and Delete and, between them, the
store's logo (or initials), then a `Card` with the card's label, the store name, the barcode on white, the display
number in large type and the card's note. The screen runs at full brightness; a double-tap on the barcode opens a
full-screen scan mode. Two parts have pages of their own: the band ([[card-screen-band]]), and counting, showing and
resetting the card's uses ([[card-usage]]).

**Entry points:** `DetailScreen` (`app/src/main/java/app/bdaniel/loyscan/DetailScreen.kt`); `DetailViewModel`
(`app/src/main/java/app/bdaniel/loyscan/DetailViewModel.kt`); route `Detail(cardId, color, countUse, added)`
(`app/src/main/java/app/bdaniel/loyscan/Navigation.kt`), where `cardId` is the card's UUID string.

## Behavior

- **Two data sources, on purpose:** the brand `color` comes from the navigation route until the card has loaded (the
  first frames, so the transition starts on the right colour); from then on it is the loaded card's `store.color`, so a
  store colour edited while the card was on the back stack shows on return (#226, e.g. card → "Add another" → picker →
  Edit store). Everything else comes from `DetailViewModel.card`, which starts as `LoyaltyCard.EMPTY` and fills in when
  Room emits. Why: [[2025-12-12-brand-color-in-route]].
- **A card that is gone** (#67): once Room has no card with the route's id (deleted elsewhere, or a stale route such as
  a widget tile for a deleted card), `DetailViewModel.gone` is true and the screen says "This card is no longer
  available." ("Ez a kártya már nem létezik.", `card_gone`) in place of the sheet. The band stays, with Back only: no
  Edit or Delete. It keeps the last card's store (colour, logo or initials), or for a card never found the route's
  colour and no logo. A delete dialog, scan mode, photo viewer or QR dialog open over it closes, and doesn't come back
  if the card does (an import). The screen doesn't close by itself, as the custom store form doesn't ([[edit-store]]).
  It isn't gone before Room's first answer, nor while the screen's own delete runs or once it is done (see Delete
  below), the guard `CustomStoreViewModel.storeGone` has; a delete that fails after the row went away is gone too, as
  there is nothing to retry. A missing card doesn't crash: [[2026-10-09-missing-card-throws-from-room]]. Tests:
  `DetailViewModelTest.aCardDeletedElsewhere_isGone_andKeepsItsLastCard`,
  `anOwnDeleteThatFailsAfterTheRowWentAway_isGone`,
  `DetailScreenTest.aCardDeletedElsewhere_saysItIsNoLongerAvailable_withOnlyBackInItsBand`,
  `aStaleRoute_saysTheCardIsNoLongerAvailable_inTheRoutesColour`. The screen tests' "before the card has loaded" hold
  the fake's first answer back (`cardLoadGate`).
- **The band** ([[card-screen-band]]): Back, Edit and Delete, and between them the store's logo or initials, on the brand
  colour, behind the status bar too. On a phone in landscape it is one slim 48dp row. The sheet then gives up height as
  well: the label and store name share one line, label first, each cut short with "…" rather than wrapped (`OneLine`:
  neither is cut below half the line while the other leaves it room), and the barcode's surface sits 16dp (`Spacing.l`)
  below them, not 24dp, so on a 360dp-tall phone with its status and navigation bars a 1D barcode and the number are on
  screen without a scroll (#234, [[2026-12-03-landscape-card-band]]). Tests:
  `DetailScreenTest.onAPhoneInLandscape_theLabelAndStoresName_shareOneLine_labelFirst_16dpAboveTheBarcode`,
  `onAPhoneInLandscape_aLongStoreName_takesTheRoomAShortLabelLeaves_onOneLine`,
  `onAShortPhoneInLandscape_a1dBarcodeAndTheNumber_areAboveTheNavigationBar` (real text measuring: Robolectric's default
  fonts make each line about 12dp taller than a device's).
- The number shown is `LoyaltyCard.displayNumber`: the number formatted by the store's card-number rule (for a scanned
  card, the core the rule recovers from the scan), or the raw number when there is no rule or no match
  ([[2026-10-12-data-model-v2]]). A GS1 scan (`BarcodeFormat.isGs1`: the `GS1_` formats, DataBar) with no matching rule
  is shown as printed under GS1 barcodes, `(01)09501101020917(10)12AB`; any other scanned content shows each run of
  control characters as a space ([[2026-10-21-gs1-scans-shown-as-hri]], #42).
- **Usage** ([[card-usage]], #292): once the card has been open for 2 s it counts as used, and a row under the note and
  photos says how often and when, with **Reset usage**.
- **Share card** (#25 slice 1, [[2026-12-24-shared-card-link]]), a text button under the usage row: it opens Android's
  share sheet with "<store, label>: a LoyScan card. Whoever opens this link can add it to LoyScan and use the card, with
  its points or benefits." and, on the next line, the card's link (`CardLink.of`,
  `app/src/main/java/app/bdaniel/loyscan/data/share/CardLink.kt`). It is off until the card has loaded, and for a card
  over the link's caps, which says "This card is too long to share as a link." under it (#25 review: a label or store
  name the forms allow can be longer than a link carries). In the sheet rather than the band, so the band's logo keeps
  its width between two buttons a side (#210) (inferred; the owner didn't choose the place). The share goes through
  `CardShare` (`ui/CardShare.kt`; the real `rememberCardShare` starts `Intent.createChooser` of an `ACTION_SEND` of
  `text/plain`). Tests: `DetailScreenTest.shareCard_sharesTheWarningAndTheCardsLink`,
  `shareCard_isOff_beforeTheCardHasLoaded`, `shareCard_isOff_forACardTooBigForALink`,
  `inHungarian_theSharedWarning_isInHungarian`; `ui/CardShareTest.aShare_opensTheShareSheet_withTheTextAsPlainText`.
  Opening the link: [[share-card]].
- **Show as QR** (#25 slice 2), beside Share card (a `FlowRow`: under it when a large font leaves no room): a dialog
  with the same link as a QR code (`cardLinkQrCode`, `ui/barcode/CardLinkQrCode.kt`, error correction L), as large as
  the dialog allows, not the card's 160dp matrix-code cap (#212, sized for a till; this one is for a phone's camera):
  square, in the height the warning leaves, so a phone in landscape still shows the warning (#25 review), black on white
  with its quiet zone, "Whoever scans this code can add the card to LoyScan and use it, with its points or benefits."
  under it, and Close. The screen is at full brightness already. Kept through a rotation; closed for good when the card
  goes, as the other overlays. Off before the card loads and with no link; for a card with a link over a QR code's 2,953
  bytes, off with "This card's link is too long for a QR code." under it, while Share card stays on. The link and its
  code are worked out once a card (`remember`). Tests:
  `DetailScreenTest.showAsQr_opensADialog_whoseCodeReadsAsTheCardsLink_withTheWarning` (the dialog's pixels decoded with
  ZXing against a link encoded by hand), `theQrDialog_onAPhoneInLandscape_showsTheWarning_andACodeThatStillReads`,
  `theQrDialog_closesBackToTheCard`, `theQrDialog_staysOpenThroughARotation`,
  `aCardGoneWhileTheQrDialogIsOpen_closesIt_forGood`,
  `showAsQr_isOff_forACardWhoseLinkIsTooLongForAQrCode_andSaysWhy_whileShareStaysOn`,
  `showAsQr_isOff_forACardTooBigForALink_withoutTheQrReason`, `showAsQr_isOff_beforeTheCardHasLoaded`,
  `inHungarian_theQrDialog_isInHungarian`, `inHungarian_theQrReason_isInHungarian`,
  `atFontScale2_onANarrowScreen_inHungarian_theShareButtonsAndTheQrReasonFit`,
  `atFontScale2_onANarrowScreen_inHungarian_theQrDialogsTextsFit`; the code itself `ui/barcode/CardLinkQrCodeTest`.
- **Barcode:** below the label and store name, a group of its own 24dp below them (16dp on a phone in landscape, #234)
  ([[design-system]], #108), on a white surface with the theme's medium corners and 16dp padding in both themes
  (`DetailScreenTest.theBarcode_isAGroupOfItsOwn_insetFromTheSheet`). The number follows 12dp under it, and the note and
  photos form the next group; the barcode carries its own quiet zone ([[zxing-core]]). `BarcodeEncoder` encodes
  `barcodeContent` in `barcodeFormat`, falling back to `CODE_128`, then QR (GS1 data: `GS1_128`, then GS1 QR)
  ([[zxing-core]]), and a 1D barcode wider than 592 modules counts as one the format can't hold
  ([[2026-12-03-linear-barcode-width-limit]]). When `encode` returns `null`, content too long even for QR (over 7089
  digits or 2953 bytes, #36, #285), the card shows "This number is too long to show as a barcode." where the barcode
  would be, and the number under it as usual; scan mode can't be opened. Empty content (a card not loaded yet) shows
  neither. Tests: `DetailScreenTest.contentTooLongForAnyBarcode_showsTheNumberAndSaysTheBarcodeCantBeShown`,
  `inHungarian_contentTooLongForAnyBarcode_saysSoInHungarian`, `cardWithNothingToEncode_showsNoBarcode`. 1D barcodes are
  120dp high across the card; 2D ones keep their aspect ratio. A matrix code (`EncodedBarcode.isMatrixCode`: QR, Data
  Matrix, Aztec and their GS1 forms, of the format drawn, so a fallback to QR counts) is at most 160dp wide
  (`CARD_MATRIX_CODE_WIDTH`, about 25 mm), centred on the surface, or the available width on a narrower screen; PDF417,
  a stacked code, keeps the full width (#212). At full width (about 300dp on a phone) a till's scanner had to be held
  farther off to read a QR code. ZXing picks the smallest Data Matrix symbol, rectangular ones included, so a Data
  Matrix can be wider than high: the cap is on its width. At 160dp a QR card scanned at a till from the usual distance
  (field check, 2026-12-03, #212); a long QR code (more modules, so smaller ones) hasn't been tried. On a phone in
  landscape (#234, [[2026-12-03-landscape-card-band]]) a matrix code is smaller where 160dp wouldn't leave the number on
  screen: `landscapeCodeMaxSize` takes the sheet's visible height (a `BoxWithConstraints` around the sheet) less the
  rest of the landscape layout, line heights from the type scale, and keeps the result between `LANDSCAPE_CODE_MIN_SIZE`
  (96dp, about 15 mm) and 160dp. On a 360dp-tall phone that is about 128dp; at a large font or on a shorter screen it
  stops at 96dp and the number scrolls. No size under 160dp has been tried at a till, so a landscape QR code on a short
  phone is a device check. Tests: `onAShortPhoneInLandscape_aQrCodeShrinksToFit_andTheNumberIsAboveTheNavigationBar`,
  `onATallerPhoneInLandscape_aQrCodeKeepsItsFull160dp`, `onAVeryShortScreenInLandscape_aQrCodeStopsShrinkingAt96dp`. The
  same size caps a PDF417's height there (it keeps its proportions, so it is narrower than the surface), as at full
  width it would be far taller: `onAShortPhoneInLandscape_aPdf417IsKeptLowEnough_forTheNumberToBeAboveTheNavigationBar`.
  The sheet's 16dp bottom padding isn't counted, so on a 360dp-tall phone the number ends right above the navigation
  bar. More tests: `DetailScreenTest.aQrCode_isAtMost160dpWide_centredOnItsWhiteSurface`,
  `aDataMatrix_isAtMost160dpWide`, `onAScreenNarrowerThanTheCap_aQrCodeFitsTheWidth`,
  `aLinearBarcode_keepsTheSurfacesFullWidth`, `aPdf417_keepsTheSurfacesFullWidth`;
  `BarcodeEncoderTest.matrixCodes_areQrDataMatrixAndAztec_withTheirGs1Variants`, `aCardFallingBackToQr_isAMatrixCode`.
  Its content description is "Barcode".
- **Fallback note:** when the barcode is drawn in a format other than the card's `barcodeFormat`, a `bodySmall` line
  under it names the format drawn, e.g. a DataBar card shows "Shown as GS1-128" (#35, #45). The name is
  `barcodeFormatName(format)` (`ui/BarcodeFormatName.kt`): `BarcodeFormat.displayName`, with the QR names translated
  (#72). A card drawn in its own format shows no note. Tests:
  `DetailScreenTest.cardDrawnInAFallbackFormat_namesTheFormatDrawn`,
  `contentNotEvenCode128CanHold_namesQrAsTheFormatDrawn`, `cardDrawnInItsOwnFormat_showsNoFormatNote`.
- **Encoded number note** (#54): when the barcode holds other data than the card's `barcodeContent`, a `bodySmall`
  line under it says what it holds: "Barcode encodes 5901234123457" ("A vonalkód tartalma: …", `barcode_encodes`).
  Today that is only a typed EAN-13, EAN-8, UPC-A or UPC-E number one digit short (kept by "Save anyway", or from an
  import), which ZXing completes with the check digit it computes (`EncodedBarcode.content`, [[zxing-core]] → Quirks).
  The comparison is with the content, not the number shown: a rule's display pattern, GS1 `(01)…` text and GS1-128's
  FNC1 are no different number. A fallback encodes the content as it is, so the two notes never show together. Like
  the fallback note, the extra line isn't counted in the landscape barcode sizing (#234). Tests:
  `DetailScreenTest.aNumberOneDigitShort_namesTheNumberTheBarcodeEncodes`,
  `inHungarian_aNumberOneDigitShort_namesTheNumberInHungarian`, `aFullLengthEan13_showsNoEncodesNote`,
  `aNumberFormattedByTheStoresRule_showsNoEncodesNote`, `scannedGs1_128Card_isDrawnAsGs1_128_withNoFormatNote`
  (the rule-formatted and GS1-128 ones are guards, seen red against a comparison with `displayNumber`).
- **Scan mode shows no fallback note** (product choice, 2026-10-16, #37): it stays barcode and number only. The note
  is for the user, who has just seen it on the detail card they opened scan mode from. Whether tills accept a
  fallback barcode is unknown ([[zxing-core]]); if one rejects it, the cashier keys in the number shown below the
  barcode. The space goes to the barcode. Test:
  `DetailScreenTest.scanMode_forAFallbackCard_showsNoFormatNote`. Nor the encoded number note (#54):
  `scanMode_forAShortEanCard_showsNoEncodesNote`.
- **Number:** `displayNumber` in `headlineMedium` below the barcode. A tap copies it to the clipboard exactly as
  shown, rule spacing included (product choice, 2026-10-15). Android 13+ confirms the copy itself; on 10–12 a toast
  says "Number copied".
- **Note** (#9): the card's note, when it has one, in `bodyMedium` under the number, start-aligned and on as many
  lines as it has (`CARD_NOTE_TAG`). It is read-only here: it is written in the card form, through Edit ([[add-card]],
  [[edit-card]]; product choice, 2026-10-30: one way to change a card). Under the number so the barcode keeps its
  place at the top; scan mode doesn't show it. Tests: `DetailScreenTest.showsTheCardsNote_underTheNumber`,
  `aCardWithoutANote_showsNone`, `scanMode_showsNoNote`; end to end
  `AppNavigationTest.aNoteWrittenInTheCardForm_isShownOnTheCard_andKeptByTheNextEdit`.
- **Photos** (#10): under the note, the card's front and back photos, each half the card's width in the card's
  proportions (a single photo keeps that size). A tap ("Show full screen") lays `PhotoViewer` over the whole screen:
  the photo whole on black. A tap or Back closes it, and it stays open through a rotation (`rememberSaveable`). Scan
  mode doesn't show them. A photo whose file is missing (deleted or otherwise lost) isn't shown (#87, [[card-photos]]).
- The card's content scrolls vertically when it doesn't fit.
- **Rotation:** the only screen that turns with a phone; every other screen is held in portrait on a phone
  ([[2026-10-28-portrait-on-phones]], `AppNavigationTest.onAPhone_onlyTheCardRotates`).
- **Full brightness:** `FullBrightness()` (`app/src/main/java/app/bdaniel/loyscan/ui/ScreenEffects.kt`) sets the
  window's `screenBrightness` to `BRIGHTNESS_OVERRIDE_FULL` while the detail destination is resumed and puts the
  window's previous value back on pause (home, app switch) and when the screen leaves composition (back). It follows
  the `NavBackStackEntry`'s lifecycle, so it only brightens once the enter transition has finished. Tests:
  `ScreenEffectsTest`, `DetailScreenTest`, `AppNavigationTest.detailsFullBrightness_isRestoredOnBack`.
- **Scan mode:** a double-tap on the barcode (or the accessibility action "Show full screen") lays `ScanMode` over the
  whole screen, status bar included: white, the barcode as large as fits inside 24dp padding (a matrix code too, unlike
  its 160dp on the card, #212) with the number below it in black (no note). 2D: square modules, height-bound in
  landscape so the number keeps its room. 1D in landscape: full width, 200dp high. 1D in portrait (the overlay taller
  than wide, `BoxWithConstraints`), #34: the full width and all the height the number leaves, and `barcodeRects` runs
  the barcode down that long side, turned a quarter with its start at the top, whole-pixel modules and its quiet zone;
  the number stays horizontal under it. Tests: `DetailScreenTest.scanMode_inPortrait_runsA1dBarcodeAlongTheLongSide`,
  `scanMode_inLandscape_drawsA1dBarcodeAcrossTheWidth`, `scanMode_inPortrait_keepsA2dBarcodeSquare`,
  `scanMode_inLandscape_keepsTheNumberUnderA2dBarcode`, `BarcodeLayoutTest.linear_inATallArea_…`. It keeps the screen on
  (`KeepScreenOn()`, `FLAG_KEEP_SCREEN_ON`, same resumed-only rule as the brightness). A tap anywhere or back closes it.
  Its open state survives rotation (`rememberSaveable`). Its content, and the photo viewer's, keeps inside the system
  bars (`WindowInsets.safeDrawing`, #108): at a large font the number sat under the navigation bar
  (`DetailScreenTest.scanMode_andThePhotoViewer_stayAboveTheNavigationBar`).
- Back arrow → `directions.toBack()` → `navigateUp()`. The Edit icon opens the card form for this card
  (`directions.toEdit(cardId, storeId)`, [[edit-card]]); it is disabled until the card has loaded. Edit and Delete are
  not shown once the card is gone (#67).
- **Delete** (#8): the band's Delete icon asks "Delete this card?" ("It is removed from this phone for good."). "Cancel"
  or a tap outside closes the dialog. "Delete" calls `DetailViewModel.delete()` → `LoyaltyCardRepository.delete(id)`
  (`deleteAll` for one id: `LoyaltyCardDao.deleteReturningPhotos`, one transaction that reads the card's photo names and
  deletes the row, then the photo files go, [[card-photos]]), and once it is gone (`Deletion.DELETED`; the enum in
  `Deletion.kt` is shared with deleting a custom store, [[edit-store]]) the screen goes back (`directions.toBack()`, to
  the list). Until then the card stays on screen: the card flow skips the `null` a deleted card emits, and the card
  isn't reported as gone while its own delete runs or once it is done (#67). A failed delete (the repository throws) is
  logged with Timber, and the dialog says "The card couldn't be deleted. Try again."; "Delete" tries again (as a failed
  save does, #49). Closing the dialog forgets the failure (`dismissDeletion`), and a delete already under way or done
  isn't repeated. Tests: `DetailViewModelTest.delete_…`, `DetailScreenTest.deleteAction_…`, `confirmingDelete_…`,
  `aDeleteThatFails_…`, `AppNavigationTest.deletingACard_afterConfirming_returnsToTheListWithoutIt`. **Back during the
  delete** (#65): the card is still deleted (`withContext(NonCancellable)`), and `toBack` goes back only while the
  card's own back-stack entry is current (`detailDirections(entry)`), so it can't leave a card opened since
  ([[2026-10-28-save-navigates-after-back]]). Tests: `DetailViewModelTest.aDeleteStillRunningWhenTheCardCloses_…`,
  `AddCardDirectionsTest.aCardDeletedAfterBack_leavesACardOpenedSinceAsItIs`.
- **Right after adding** (`Detail.added`), a snackbar says "Card added" and offers "Add another", once
  ([[add-card]], #6).
- **Language** (#72): every text on the card screen, its dialogs, scan mode and the photo viewer is a string resource,
  in English or Hungarian by the phone's language; the card's own data isn't translated. The barcode format's name is
  ("Megjelenítve: QR-kód") only for the QR formats; the others are proper names ([[2026-11-09-ui-language]]). The delete
  dialog uses the list's plurals for one card. Tests: `DetailScreenTest.inHungarian_everyTextOnTheCard_isTranslated`,
  `onAndroid12OrOlder_copyingTheNumber_saysSo`, `inHungarian_copyingTheNumber_saysSoInHungarian`,
  `inHungarian_contentNotEvenCode128CanHold_namesQrInHungarian`, `ui/BarcodeFormatNameTest`.
- The whole `Scaffold` is the shared element `card/{id}` — [[card-transition]].
