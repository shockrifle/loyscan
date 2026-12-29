# New-store form ("Other card")

"Other card" in the [[store-picker]] adds a card of a store that isn't listed: scan first, then this form creates the
store (name, colour, optional logo), then the store's card form opens with the scan. Why in this order:
[[2026-11-20-other-card-scan-first]] (#188). The same screen edits a custom store: [[edit-store]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`): `CustomStoreScreen.kt`, `CustomStoreViewModel.kt`; route
`CustomStore` and `customStoreDirections` in `Navigation.kt`; `namedExactly` and `matchingScan` in
`domain/StoreSearch.kt`.

## Behaviour

- **Order.** "Other card" opens the scanner with no store (`Scanner(storeId = null)`); a scan, or "Enter manually",
  replaces it with this form, and Create replaces the form with the new store's card form, with the scan or an empty
  number. So Back from the form or from that card form returns to the picker, which lists a created store. From a picker
  that already holds a barcode or `manualEntry` (#77, #22) "Other card" opens the form directly.
- **What the card's number will be** (`CustomStoreState.scan`, a `ScanLine`): "Scanned · <number> · <type>", the number as
  a card of a store without a rule shows it (GS1 data as printed, control characters as one space), or "Number entered by
  hand". The route holds it, so it survives process death.
- **Fields.** A name (required, trimmed) and one of ten colours, blue picked by default ([[edit-store]] → "The colours",
  "Colour swatches"). A Wallet pass gives its own opening values ([[wallet-pass-import]]). No barcode type is asked: a new
  store's typed cards start at Code 128, and each card's type is chosen on the card form
  ([[2026-11-20-barcode-type-per-card]], #187). The fields survive process death.
- **Logo slot:** the logo is held as a temporary file and saved with the store on Create ([[store-logo]] → "The new-store
  form's slot").
- **The scan looks like a listed store's card.** A scan a store's rule reads shows "This looks like a <store> card" with
  **Use <store>**, one row per store (`CustomStoreState.scanSuggestions`), ranked as the card form ranks its suggestions
  ([[2026-10-22-store-suggestion-trigger]]). Use replaces the form with that store's card form, with the scan
  (`CustomStoreDirections.useStore`); Create still works.
- **The name is a listed store's.** A typed name that is a store's name or alias, whole, ignoring case, accents and
  surrounding spaces (`namedExactly`), shows "<store> is already in the store list" with **Use <store>**
  (`CustomStoreState.nameMatches`). The user's own stores count too (a duplicate name); a store the scan already suggests
  and the store the form just created are left out. Create still works.
- **No repeated suggestion.** The card form after this one doesn't suggest again the stores suggested here for the scan
  and passed over (`CustomStoreState.passedOver`, carried in `CardForm.passedOver`): all of them after Create, the others
  after Use <store>. Not the name matches: the card form suggests a store only for the scan. A Create tapped before the
  store list has loaded passes none over.
- **Create** saves the store once (`StoreRepository.add`: UUID id, `isCustom = true`, no rule). A failed save says "The
  store couldn't be saved. Try again." and leaves the form open. Back during Create leaves the user on the picker, and the
  store is still created (#65). Back from a changed form asks "Discard this store?" first ([[edit-store]] → "Back with
  changes asks first").
- The edit form shows none of the scan line, the suggestions or the name hint.

Tests: `CustomStoreViewModelTest`, `CustomStoreScreenTest`; the order and what each step carries in `AddCardDirectionsTest`
and `AppNavigationTest`; `ShareToLoyScanTest.aStoreCreatedForAScanAListedStoreReads_getsACardFormThatDoesntSuggestThatStoreAgain`.

## Not implemented

A custom store abandoned before its first card stays in the picker until it is deleted there ([[edit-store]]).
