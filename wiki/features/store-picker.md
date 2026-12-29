# Store picker

The first step of [[add-card]]: which store the card is for. It lists every store in the database, catalogue and custom,
sorted by name, with a search field, and offers likely stores first. It also asks which store a shared logo is for (logo
mode, below).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`): `StorePickerScreen.kt`, `StorePickerViewModel.kt`; the
search field, rows and badge in `StoreList.kt` (`StoreSearchList`, `StoreBadge`, shared with the edit form's "Change
store", [[edit-card]]); search, order and `frequentlyAddedIn` in `domain/StoreSearch.kt`; the country in
`data/device/UserCountry.kt`; route `StorePicker` and `storePickerDirections` in `Navigation.kt`.

## Behaviour

- **Search** narrows the list to stores whose name or an alias contains the text, ignoring case and accents (`search`:
  NFD, combining marks removed), so "mobelix" finds "Möbelix". Sorting uses the same key. With no match the screen says
  "No store matches “…”". The search is kept in the saved state, so it survives process death (#60,
  [[2026-12-19-text-field-state-in-the-viewmodel]]).
- **A tap on a store** opens the scanner for it, or its card form when the picker already holds a barcode
  ([[add-card]] → How the steps connect).
- **"Other card"**, first in the list and shown whatever the search, is for a store that isn't listed:
  [[new-store-form]].
- **Frequently added** (step 1 of #6, [[2026-10-30-frequently-added-stores]]), while nothing is searched: the catalogue
  stores flagged `frequentlyAdded` whose `countryCodes` contain the user's country (`UserCountry`: SIM, then network, then
  locale), by name.
- **Suggested** (#77), above "Frequently added", when the picker holds a shared picture's or a Wallet pass's barcode and
  nothing is searched: the stores whose card-number rule reads it, ranked as the card form ranks the stores it offers
  (`matchingScan`, [[2026-10-22-store-suggestion-trigger]]). Nothing is picked for the user.
- Stores in either section stay in the full list too, which then gets an "All stores" heading. An empty section has no
  heading.
- **A row's own action:** a custom store has an Edit button ([[edit-store]]), a catalogue store a logo button
  ([[store-logo]], #151), in every section. Editing a store from a picker that holds a barcode doesn't carry it.
- **The badge** (`StoreBadge`, #186) starts each row: a 40dp circle in the brand colour with the store's logo fitted
  inside, drawn the way the user chose for the store (#240, [[store-logo]]), else its initials, as the My cards tile shows
  a store (the owner's choice, 2026-11-24, in place of a colour dot). A logo that can't be loaded or whose file is missing
  shows the initials (the image loader's error, not `CardPhotos.withoutMissing`); while it loads, only the colour. Every
  row has a badge, so names line up. A badge whose colour blends into the screen (white on a light theme) has a thin
  outline ([[design-system]], #340). The initials are kept out of the row's merged semantics (`clearAndSetSemantics`), so
  TalkBack reads the row as the store's name only.

## Logo mode

`StorePicker(logoPicture = <staged name>)` asks "Logo for which store?" for a picture shared to LoyScan as a store logo
(`StorePickerViewModel.logoMode`, #151, [[store-logo]]). It lists the same stores and sections, without "Other card" and
without the rows' Edit and logo buttons. A tap on a store replaces the picker with that store's logo screen,
`StoreLogo(storeId, picture)`, so Back from there returns to the list.

## Tests

- `domain/StoreSearchTest`: matching and order; stores whose rule reads a scan, incl. a GS1 scan against a plain rule and
  the reverse (#47). `data/device/DeviceUserCountryTest`: SIM, network, locale, none.
- `StorePickerViewModelTest`, `StorePickerScreenTest`: the sections, logo mode and the badge.
  `StorePickerViewModelRestoreTest.theQuery_isKeptInTheNavigationEntrysHandle_andRestoredFromIt` restores through the
  navigation entry's own handle.
- The initials are in the unmerged tree, so the Hungarian test counts them as data and the font-scale test as auto-sized
  (`fitsByDesign`).
