# A text field's text is Compose state in its ViewModel, written through to the saved state

**Status:** Active · **Date:** 2026-12-19 · **Commits:** the PR for [#60](https://github.com/shockrifle/loyscan/issues/60)

A text field held in a ViewModel reads its text from a `MutableState<String>` in that ViewModel, not from a `StateFlow`
through `collectAsState`. One private setter writes both that state and the field's `SavedStateHandle` key. The key's
`getStateFlow` drives the flows derived from the text and survives process death. This covers the two search fields,
`CardListViewModel.query` (`writeQuery`) and `StorePickerViewModel.query`, the custom store form's name
(`CustomStoreViewModel.name`), and the card form's label, note and number (`CardFormViewModel.label`,
`CardFormViewModel.note`, `CardFormViewModel.number`).

## Context

With `collectAsState`, a keystroke reaches the ViewModel, goes into a flow, and only comes back to the field after the
collector runs, a frame or more later. Android's guidance on TextField state warns that this can drop characters or
move the cursor during fast typing or IME composition. Nobody has seen it happen in LoyScan; #60 is preventive.

## Options considered

- **`TextFieldState`** in the ViewModel, with Material 3's state-based field. The newer API, but the ViewModel's own
  writes (the card list clears its search when the last card goes) become writes into the field's state, and every
  test types through it.
- **`MutableState` through `SavedStateHandle.saveable`, flows from `snapshotFlow`** (what #60 first decided).
- **`MutableState` written through to a `SavedStateHandle` key**, flows from the key's `getStateFlow` (chosen).

## Decision

The third: `var query by mutableStateOf(savedStateHandle[QUERY] ?: "")` with a `private set`, and one setter that
writes it and `savedStateHandle[QUERY]`, one per field. Every write of typed text goes through that setter, the
ViewModel's own included, so the field and the derived flows agree. Text that isn't typed writes only the state and
leaves the key `null` (Consequences): the once-only seed from a loaded store or card, and the card form's untouched
number, which follows the shown number. The fields keep `value` / `onValueChange`.

## Why

- **Not `snapshotFlow`.** It emits only after a global snapshot apply notification. In the app Compose's frame loop
  sends them; in a plain ViewModel test nothing does, so a test that changes the query and waits for the narrowed
  list would hang.
- **Not `saveable`.** It keeps the value in a saved-state provider: `SavedStateHandle.keys()` lists it, but `get`
  doesn't return it, so the restore tests (a new handle from `keys()` and `get`, as
  `CardListViewModelTest.theQuery_isRestoredAfterProcessDeath` does) can't see it without the restricted
  `savedStateProvider()`. It also needs `lifecycle-viewmodel-compose`, which the app only has transitively.
- **Not `TextFieldState`.** A larger change for the same effect: the field gets each keystroke at once either way.

## Consequences

- A test proves the text is Compose state through `Snapshot.observe`: `onQueryChange` is seen writing a state object,
  and reading `query` is seen reading one (`CardListViewModelTest.theQuery_isComposeState_writtenAndReadBackAtOnce`,
  `StorePickerViewModelTest.theQuery_isComposeState_writtenAndReadBackAtOnce`; [[tdd]]).
- The store picker's search now survives process death too: it had been a plain `MutableStateFlow`
  (`StorePickerViewModelRestoreTest.theQuery_isKeptInTheNavigationEntrysHandle_andRestoredFromIt`, [[store-picker]]).
- A field that starts from a loaded store is seeded from it once (`CustomStoreViewModel.name`, #60): the first time
  the store is found, and only while the field's saved key is `null`. The key stays `null` until the user edits, so
  "untouched" still means `null` ([[2026-11-26-unsaved-changes-on-back]], [[edit-store]]), and a later store-list
  update (a logo set) never overwrites what is being typed
  (`CustomStoreViewModelTest.aTypedName_isNotOverwritten_whenTheStoreListChanges`,
  `CustomStoreViewModelTest.aNameClearedToEmpty_staysEmpty_onTheEditForm`). The flows derived from the name still read
  the key, falling back to the stored name. The card form's label and note are seeded the same way from the loaded card
  (`CardFormViewModelTest.aTypedLabelAndNote_areNotOverwritten_whenTheCardChanges`,
  `CardFormViewModelTest.aLabelAndNoteTypedBeforeTheCardLoads_winOverTheSeeding`,
  `CardFormViewModelTest.anUntouchedEdit_isRestoredAsTheCard`).
- The trade-off of seeding once: an untouched field keeps the text it was seeded with, while the flows derived from it
  follow the store or card. If that changes elsewhere while the form is open, the field and what Save writes differ
  until the user types (`CardFormViewModelTest.anUntouchedLabelAndNote_keepTheirSeededText_whenTheCardChanges`). Both
  forms accept it: another edit of the same card or store while its form is open is rare.
- The card form's number can't be seeded once: an untouched scan shows what the current store's rule reads from it, so
  `switchStore` changes the shown number. Its state is always the field's text: while its saved key `typedNumber` is
  `null` (an untouched scan, an edited typed card's own number, an add form's empty one), a collector on
  `CardFormViewModel.state` rewrites it with `CardFormState.number`, the shown number, which stays derived. A derived
  text is rewritten with its source; a typed one never is. The key is checked at each write, so a typed or restored
  typed number is never overwritten, not even by the not-yet-loaded state's empty number
  (`CardFormViewModelTest.anUntouchedScan_followsTheStoresReading_whenTheStoreIsSwitched`,
  `CardFormViewModelTest.anUntouchedTypedNumber_followsTheCard_whenItChanges`,
  `CardFormViewModelTest.aTypedNumber_isNotRewritten_byACardOrStoreUpdate_orAStoreSwitch`,
  `CardFormViewModelTest.aRestoredTypedNumber_isNotRewritten_byTheStateBeforeTheFormLoads`,
  `CardFormViewModelTest.anUntouchedScannedEdit_isRestoredAsItsShownScan`). It also follows the not-loaded state, so
  while the card or store is gone the untouched number reads ""; the form shows no field then.
