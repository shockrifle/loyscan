# Card form

The last step of [[add-card]]: the card's number, checked live against the store's rule, its barcode type, a label, a note
and photos, then Save. The same form edits a card (`CardForm.cardId`, title "Edit card"); what differs then is on
[[edit-card]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`): `CardFormScreen.kt`, `CardFormViewModel.kt`
(`CardFormState`); route `CardForm` and `cardFormDirections` in `Navigation.kt`. Saving uses `LoyaltyCardRepository.add`,
which also makes a shared card's store when this phone lacks it ([[share-card]], #349).

## Number

- **A scan** fills the field with the number the card will show (`LoyaltyCard.displayNumber`: the core the store's rule
  recovers, formatted; otherwise the scanned content as text), and the form says "Scanned · <format>". While the field is
  untouched the card is saved as the scan: `number` = the scanned content verbatim, `scannedFormat` = its format
  ([[2026-10-12-data-model-v2]]: a scan is drawn exactly as scanned).
- **Any edit makes it a typed number:** `scannedFormat` is dropped, the number is stored as typed (trimmed), and the
  barcode is built from it by the store's rule while that applies (below).
- **A scan shown as something other than its content or core** (GS1 data as printed, `(01)…(10)…`, or control characters
  as spaces) is **read-only**, with "Type the number instead", which empties the field: editing that rendering would save
  it, brackets and all, as the barcode.
- The field isn't reformatted while typing. When the card will show the number differently (the rule's display pattern),
  the field says "Shown as 1234 5674" under it.

## The card's type

Every card is saved with its barcode type (#187, [[2026-11-20-barcode-type-per-card]]).

- A scan is saved in its scanned format, also after switching to a suggested store. A new typed card starts at the store's
  starting type (`Store.startingBarcodeFormat`: the rule's format, else the store's default).
- An edited scan the store's rule reads starts at the rule's type, since the field showed the rule's core, which only the
  rule turns back into the barcode. Any other edited scan starts at the scan's format when a typed card of the store can
  be in it (`Store.barcodeFormatChoices`: `BarcodeFormat.forCustomStores` plus the starting type), else at the starting
  type, so an edited GS1-128 scan isn't saved as GS1.
- The store's rule checks the number, formats it and makes its barcode only while the card is in the rule's format. In any
  other type the number is checked as a store without a rule checks it and drawn as typed, and the field asks for digits
  only while a digits rule applies (`CardFormState.numberDigitsOnly`).

### The type selector

An untouched scan shows its type as plain text. A typed or edited number shows "Barcode: <type>" as a row
(`BarcodeTypeSelector`, at least 48dp tall, click label "Change barcode type"); tapping it shows chips of
`CardFormState.barcodeFormatChoices`, and picking one sets the type (kept in the saved state) and collapses the chips. The
choices are `Store.barcodeFormatChoices` plus the card's own type when that isn't among them: an edited card moved from a
store whose rule is GS1-128 keeps that type, so it stays selectable (the owner's choice, 2026-11-27). A picked type comes
before every other rule for a typed number and is kept across a store switch. The open/closed state isn't saved.
`CardFormScreenTest.theTypeSelector_isTallEnoughToTap` measures the laid-out bounds: a node's touch bounds are padded to
48dp anyway, so they passed without the row's minimum height.

## Live check

The number is checked on every change ([[2026-10-09-card-number-rule-engine]]). With a problem shown, the button says
**"Save anyway"** and saves the card as it is; an empty field can't be saved.

- **Typed, the rule applies:** `CardNumberEngine.validate`; each error has a message (too short, too long, characters the
  store doesn't use, wrong start, check digit).
- **Typed, no rule applies:** any number the type can hold as it is passes. One it can't (`BarcodeEncoder.holdsAsIs`: it
  would fall back, or an EAN/UPC number one digit short would get a computed check digit) gets "This isn't a valid
  <format> number." (`NumberCheck.DoesNotFitFormat`). A number the type holds only in a 1D barcode too wide to draw
  readably (`BarcodeEncoder.tooWideToRead`, e.g. 49 letters in Code 128, [[2026-12-03-linear-barcode-width-limit]]) gets
  "Too long for a <format> barcode a till can read." (`NumberCheck.TooLongForFormat`, #285).
- **Untouched scan:** `CardNumberEngine.match`; if the rule can't have produced the content, "This barcode doesn't look
  like a <store> card." `RuleMatch.formatMatches` is ignored, so a scan whose symbology differs from the rule's isn't
  flagged. A store without a rule accepts any scan.

## Another store

For an untouched scan, the form lists other stores under "It looks like a card from:" (step 5 of #6): every store whose
rule reads the scan when the picked store has no rule or its rule rejects it, and in one case stores that name the scan's
GS1 format. When exactly, the ranking and why: [[2026-10-22-store-suggestion-trigger]]. Stores passed over on the
[[new-store-form]] are left out (`CardForm.passedOver`).

Tapping one makes the form that store's (`CardFormViewModel.switchStore`): the scan, label and note stay, the check runs
against the new rule, and the card is saved for it. The choice is kept in the `SavedStateHandle`, so Back still returns to
the picker and the choice survives process death.

## Label, note and photos

Label and note are optional; both are trimmed, and blank is stored as `null`. The note (#9) is free text of several lines
(e.g. a PIN hint, a membership tier, an expiry date), shown on [[card-detail]] and found by the list's search
([[card-list]]). Front and back photos are taken or picked, then framed in a crop screen ([[card-photos]], #10).

## Saving

- **Save** writes the card once (a second tap does nothing): `createdAt` = `updatedAt` = now from the injected `Clock`, no
  use yet. Its UUID is fixed when the form is first created and kept in its saved state (key `newCardId`), and a new
  card's save adds it only when no card has that id yet, else updates it: a form restored after its activity was destroyed
  mid-save would otherwise save the card twice (#99, [[2026-11-11-restored-form-saved-a-duplicate]]). A restored form looks
  unsaved; its Save writes any later change to the same card and opens it.
- **Once saving has started** (#70) the store switches, "Type the number instead" and the type selector are disabled, and
  the ViewModel refuses them.
- **Back during the save** (#64): the user stays where Back took them, and the card is still saved. The check is on the
  back stack, not on the entry's lifecycle, so a save that ends while the app is in the background still opens the card
  ([[2026-10-28-save-navigates-after-back]]).
- **A failed save** (e.g. the database is full) leaves the form open with "The card couldn't be saved. Try again.", and the
  button saves again (#49). Every exception but cancellation is caught, so a bug that makes every save fail shows the
  message instead of crashing; it is logged with Timber, which logs nothing in release builds.
- **Back with changes asks first** (#209): Back (system, gesture or the top bar's arrow) on a form whose values differ from
  what it opened with (the routed store and scan or shared values, nothing typed) shows "Discard this card?" with
  **Discard** and the form's own **Save** / **Save anyway**, or **Discard** and **Keep editing** when it can't be saved;
  Back or a tap outside keeps editing. Back straight after a scan leaves without asking. Discard deletes the photos picked
  in the form (`CardFormViewModel.discard`). Back while cropping still cancels the crop. Why the opening state is derived:
  [[2026-11-26-unsaved-changes-on-back]].

## State

- Label, note, typed number, picked type, picked photos, a photo waiting in the crop screen and a switched store are kept
  in the `SavedStateHandle`, so they survive process death. How the text fields hold their text:
  [[2026-12-19-text-field-state-in-the-viewmodel]].
- `onNumberChange` (the read-only guard) and `save` read `state.value`, so both refuse until the store has loaded: the
  initial state is editable, and the stores come from Room after construction. `state` is started `Eagerly` so it stays
  current when nothing observes it (#50).
- **A store deleted while the form is open** (a custom store, [[edit-store]]; #51): once the stores have loaded and none
  has the form's id, the form says "This store is no longer available." with no fields and no Save
  (`CardFormState.storeGone`). A shared card's store that isn't here yet (`CardForm.sharedStore`) isn't gone: the form
  shows it and saving makes it ([[share-card]]).

## Tests

`CardFormViewModelTest` (checks, types, what is saved, suggestions, restore), `CardFormScreenTest` (messages, controls,
dialogs), `domain/LoyaltyCardTest` (when the rule applies to a typed card). Two patterns to reuse: a save held open by
`FakeLoyaltyCardRepository.addGate`, to test what happens during it (#64, #70); and a restored form built from a snapshot
of the handle taken before the save ends, as the activity's saved state is (#99).

## Not implemented

A GS1 Aztec or PDF417 scan loses its GS1 mark when saved (#48).
