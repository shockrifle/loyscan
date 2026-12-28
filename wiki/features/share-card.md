# Share a card

"Share card" on a card's screen sends that one card to someone else who uses LoyScan, as a link in a message the user
sends through an app they pick; opening the link in LoyScan opens the card form pre-filled with the card, and Save adds
it. "Show as QR" shows the same link as a QR code for another phone's camera. A snapshot copy: no server, no live shared
card. Issue [#25](https://github.com/shockrifle/loyscan/issues/25), slice 1 (2026-12-24) and slice 2 (QR, 2026-12-24);
the hosted fallback page and App Links stay open there.
The choices and why: [[2026-12-24-shared-card-link]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `data/share/CardLink.kt`: `CardLink.of(card)` (the link, or `null` over a cap) and `CardLink.read(fragment)`
  (`LinkRead.Card` / `Newer` / `NotACard`), `SharedCard`, `SharedStore`, the caps.
- Sending: the "Share card" button on `DetailScreen` ([[card-detail]]), through `CardShare` (`ui/CardShare.kt`); "Show as
  QR" beside it, drawing `cardLinkQrCode(link)` (`ui/barcode/CardLinkQrCode.kt`).
- Receiving: `app/src/main/AndroidManifest.xml`, a `VIEW` filter on `ShareActivity` for `https://bdaniel.app/loyscan/add`
  (an exact path, no `autoVerify`); `Intent.sharedCardLink()` and the `sharedLinks` channel in `MainActivity.kt`
  (`onNewIntent` forwards a link to a LoyScan task of its own, as a shared picture or pass, #83); route
  `SharedLink(fragment)`, `openSharedLink` and `sharedLinkDirections` in `Navigation.kt`; `SharedLinkViewModel.kt`,
  `SharedLinkScreen.kt` (in the shared file's frame, `SharedFileScaffold`).
- Scanning it: `ScannedBarcode.sharedCardLink()` in `Navigation.kt`, used by `scannerDirections` and the shared
  picture's directions, through `CardLink.fragmentIn`.
- The form: `CardForm.sharedNumber` / `sharedFormat` (a typed card's number and type) or `scannedContent` /
  `scannedFormat` (a scan), `passLabel` for the label, and `sharedStore` for a store this phone lacks ([[add-card]]).

## Behaviour

- **The message.** "<store, label>: a LoyScan card. Whoever opens this link can add it to LoyScan and use the card, with
  its points or benefits." and, on the next line, `https://bdaniel.app/loyscan/add#<card>`. In English or Hungarian,
  as the sender's LoyScan. Tests: [[card-detail]] → Share card.
- **The QR code** holds the link itself, at error correction L, so any phone's camera can follow it; a card whose link
  is over a QR code's 2,953 bytes has no QR code, and says so (a long number or label; Share card still works).
  Tests: [[card-detail]] → Show as QR, `ui/barcode/CardLinkQrCodeTest`.
- **The link** carries the card's store (id, name, colour, starting type, number rule), label, number, scan format and
  type; never the note, photos, usage or the store's logo. Read strictly, with caps and id checks
  ([[2026-12-24-shared-card-link]] → Decision). Tests: `data/share/CardLinkTest`.
- **Opening it.** A `https://bdaniel.app/loyscan/add#…` link opens LoyScan in a task of its own, over the card list in
  place of anything above it, saying "Opening the shared card…" while its store is looked for; the card form then
  replaces it, so Back from the form returns to the list. Tests: `ShareIntentTest.aCardLink_resolvesToTheShareActivity_only`,
  `aLinkToAnotherPathHostOrScheme_doesNotResolveToLoyScan`, `aCardLink_isItsFragment`,
  `aLinkElsewhere_orReopenedFromRecents_isNoCardLink`, `aCardLinkForwardedToALoyScanOfItsOwn_isTheSameLink`;
  `AddCardDirectionsTest.aCardLink_opensOverTheList_whateverWasOpen`,
  `aCardLinksForm_replacesTheLink_soBackFromTheFormReturnsToTheList`, `backFromACardLink_returnsToTheList`;
  `ShareToLoyScanTest.aCardLinkReachingTheOpenLoyScan_keepsItsForm_andOpensInALoyScanOfItsOwn`,
  `backFromASharedCardLinksForm_returnsToTheCardList`.
- **The store.** A store with the link's id on this phone is used as it is (this phone's name, colour and rule win). One
  that isn't here goes with the card form (`CardForm.sharedStore`, the link's `SharedStore` as JSON) and is **made when
  the card is saved**, in the same write, so leaving the form leaves no store (#349). A custom store is made under the
  sender's id; a catalogue store this phone's catalogue lacks becomes a custom store under the name-based UUID of its
  slug (`sharedStoreId`). Either is made with the link's name, colour, starting type and rule, no logo, and a second link
  to it finds it. If a store with that id appears while the form is open (another link's card was saved), it is used as
  it is. A card saved under another store the form suggests makes no store. A failed save leaves neither the store nor
  the card, and the form says so as for any card ([[add-card]]). Tests: `SharedLinkViewModelTest`
  (`aCardOfAStoreThisPhoneHas_opensTheFormForThatStore_withItsTypedNumberTypeAndLabel`,
  `aCustomStoreThisPhoneLacks_goesWithTheForm_underTheSendersId_andIsNotSaved`,
  `aCatalogueStoreThisPhoneLacks_goesWithTheForm_underAnIdFromItsSlug_andIsNotSaved`,
  `aCatalogueStoreMadeForAnEarlierLink_isUsedAsItIs`); `CardFormViewModelTest`
  (`aSharedCardsNewStore_isShownWithItsRule_andNotSavedBeforeTheCard`,
  `savingASharedCard_makesItsCustomStore_underTheSendersId`,
  `savingASharedCard_makesItsCatalogueStoreACustomOne_underTheRoutesId_notItsSlug`,
  `twoSharedCardsOfTheSameNewStore_savedTogether_makeItOnce`, `aFailedSaveOfASharedCard_leavesNoStore_andCanBeTriedAgain`,
  `aSharedCardSavedUnderAnotherStore_makesNoStore`, `aStoreMadeMeanwhileUnderASharedStoresId_isUsedAsItIs`,
  `aSharedCardsFormRestored_stillHasItsNewStore`); the one write in `RoomLoyaltyCardRepositoryTest`
  (`add_withANewStore_savesBoth`, `add_thatFails_leavesNoNewStore`, `update_thatFails_leavesNoNewStore`); end to end,
  `ShareToLoyScanTest.leavingASharedCardLinksForm_ofAStoreThisPhoneLacks_leavesNoStore`.
- **The form** opens with the label, and a typed card's number in its type (the rule off when it isn't the rule's,
  [[2026-11-20-barcode-type-per-card]]) or the scan as scanned; untouched, they are no change for Back. Opening the same
  link twice adds two cards. Tests: `CardFormViewModelTest.aSharedTypedNumber_opensTheFormWithItInItsType_andIsSavedAsTyped`,
  `aSharedTypedNumber_inAnotherTypeThanTheRules_keepsThatType_withTheRuleOff`,
  `anUntouchedSharedNumberAndType_areNoChange_butAnEditIs`; end to end, the saved card's barcode content and display
  number checked against values worked out by hand:
  `ShareToLoyScanTest.aSharedCardLink_ofAStoreThisPhoneLacks_opensThePreFilledForm_andSavingAddsTheSameCard`,
  `aSharedCardLink_ofAScannedCard_opensTheFormWithTheScan_andSavingAddsTheSameCard`.
- **Scanning the QR code.** A QR code whose text is exactly a card link opens the shared card, in place of the screen
  that read it, from the scanner of a picked store, "Other card"'s scanner, a picture picked in the scanner, or a
  picture shared to LoyScan; the card's form (or its refusal) then sits where that scan's form or picker would have, so
  Back returns to the picker or to the list. Any other scan, the same text in another format, or the page with no `#`
  or with anything after the card, goes on as before; a Wallet pass's barcode stays the pass's
  ([[2026-12-24-shared-card-link]]). Tests: `CardLinkTest.aScannedCardLink_isItsFragment`,
  `aScannedCardLinkWithNothingAfterItsHash_isAnEmptyCard_soLoyScanSaysItIsNotOne`,
  `scannedTextThatIsNotExactlyACardLink_isNone`; `AddCardDirectionsTest.aCardLinksQrCode_onAStoresScanner_opensTheSharedCard_inPlaceOfTheScanner`,
  `aCardLinksQrCode_onOtherCardsScanner_opensTheSharedCard_inPlaceOfTheScanner`,
  `aCardLinksQrCode_inASharedPicture_opensTheSharedCard_inPlaceOfThePicture`,
  `aCardLinksQrCodeReadAfterBackFromTheScanner_leavesTheUserOnThePicker`,
  `aScanThatIsNotACardLinksQrCode_stillOpensTheFormWithIt`,
  `aScanThatIsNotACardLinksQrCode_inASharedPicture_stillOpensThePickerWithIt`,
  `aCardLinksQrCode_onAWalletPass_staysThePassesBarcode`; end to end, with values worked out by hand,
  `ShareToLoyScanTest.aSharedPictureOfACardLinksQrCode_opensThePreFilledForm_andSavingAddsTheSameCard`. A picture
  picked in the scanner and "Other card" reach the same `scannerDirections.onScanned` as a camera scan.
- **A link LoyScan can't add** says why, with Back only. A link to the page with no card after `#`, or one over the
  fragment's cap, is handed on as an empty card (`Intent.sharedCardLink`), so it says it isn't a card rather than doing
  nothing or carrying the text into the route and saved state (#25 review:
  `ShareIntentTest.aCardLinkWithoutItsCard_orOverTheCap_isAnEmptyCard_soLoyScanSaysItIsNotOne`). The messages: "This link isn't a LoyScan card, or part of it is missing.",
  "This card was shared from a newer LoyScan. Update LoyScan to add it." Tests: `SharedLinkScreenTest`, `SharedLinkViewModelTest.aLinkFromANewerLoyScan_saysSo_andMakesNoStore`,
  `aLinkThatIsNotACard_saysSo_andMakesNoStore`.
- **Privacy.** The card leaves the phone only in the message the user sends; LoyScan still has no internet access
  (`AppPermissionsTest.theApp_doesNotAskForNetworkAccess`). The privacy policy says so ([[google-play]]).

## Not implemented

- The page at `https://bdaniel.app/loyscan/add`, `assetlinks.json` and `autoVerify` (#25, after #74/#75). Until then
  Android 12+ opens the link in the browser, which finds no page, unless the user turns on LoyScan's supported links in
  its "Open by default" settings.
- Whether messengers keep the fragment intact, and App Link verification, haven't been checked on a phone (#25's field
  check).
