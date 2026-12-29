# Add card

The list's "Add card" button starts adding a card: pick the store, scan its barcode (or enter the number by hand),
check the number and give the card a label, then save it. The new card opens and offers to add another. Issue
[#6](https://github.com/shockrifle/loyscan/issues/6), done 2026-10-30. Everything runs offline on the local database.
This page is the flow; each step has its own.

| Step | Page |
|---|---|
| Pick the store: search, "Frequently added", "Suggested", badges, logo mode | [[store-picker]] |
| Scan the barcode, from the camera or a picture | [[barcode-scanner]] |
| "Other card": scan first, then create a store that isn't listed | [[new-store-form]] |
| Check the number, pick its type, label, note and photos, save | [[card-form]] |
| Start from a picture shared to LoyScan (#77) | [[share-picture]] |

Two more ways in end on the same forms: a Wallet pass ([[wallet-pass-import]], #22) and a shared card's link or QR code
([[share-card]], #25).

## How the steps connect

Routes and directions are in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt`; `CardListDirections.toAddCard` starts
the flow.

- **A listed store:** `StorePicker` → `Scanner(storeId)` → `CardForm` → `Detail`. A scan, or "Enter manually", *replaces*
  the scanner with the form (`popUpTo<Scanner> { inclusive = true }`), so Back from the form returns to the picker, not
  to a scanner that has already handed on its one scan.
- **"Other card":** `StorePicker` → `Scanner(storeId = null)` → `CustomStore` → `CardForm` → `Detail`, each step after the
  picker replacing the one before ([[2026-11-20-other-card-scan-first]], #188).
- **A picker that already holds a barcode**, or `manualEntry`, from a shared picture or a Wallet pass, skips the scanner:
  a store opens its card form directly (`addCardStep`), "Other card" the new-store form.
- **A QR code of a shared card's link**, scanned here or in a shared picture, opens that card instead ([[share-card]]).
- **After the save** the card's detail opens in place of the whole flow (`popUpTo<CardList>()`), so Back from it returns to
  the list. That opening isn't counted as a use (`Detail.countUse = false`): it is the end of adding the card, not
  showing it at a till.
- Every direction navigates only while its own screen is the current one ([[2026-10-28-save-navigates-after-back]]).

Tests: `AddCardDirectionsTest` (where each step leads, incl. GS1 separators surviving the route) and `AppNavigationTest`
(end to end).

## Add another

Step 6 of #6; a snackbar was the product choice, 2026-10-29. The new card opens with `Detail.added = true` (set by
`cardFormDirections` when the form's route has no `cardId`, so not after an edit), and says "Card added" in a snackbar
with an "Add another" action (`SnackbarDuration.Long`; Material's `SnackbarHost` lengthens it when accessibility services
are on). The action opens the store picker over the card, so Back from the picker returns to the new card, and saving the
next card replaces the whole stack above the list as usual.

The offer is made once: a `rememberSaveable` flag keeps it while it shows, so a rotation shows it again, and drops it
when the snackbar ends (timed out or used) or Edit is tapped, so it isn't made again on return from the picker or the
form (leaving composition cancels the snackbar before it ends). Scan mode covers the snackbar, so the offer waits while
scan mode is open and is made afresh when it closes. Tests: `DetailScreenTest.aCardJustAdded_…`, `theOffer_…`.

## Share → LoyScan

A picture shared to LoyScan starts this flow with the picture's barcode: [[share-picture]].

## Language

Every text on the store picker, its search, the scanner, the shared picture screen, the new-store form, the card form (its
problem messages, photo slots and "Choose store" dialog) and the photo crop screen is a string resource, in English or
Hungarian by the phone's language (#72); store names are data and aren't translated ([[add-a-string]]). Each screen's test
class has `inHungarian_…` tests; `CardFormScreenTest.inHungarian_everyTextOnTheNewCardForm_isTranslated` walks the number
checks, the photo menu, the crop screen and a failed save.
