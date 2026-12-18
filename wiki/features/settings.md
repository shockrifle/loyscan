# Settings

The Settings screen, opened from the gear in the card list's top bar. It holds the app lock's switch ([[app-lock]]),
backup and restore of the cards ([[backup-and-restore]]) and the About entry, moved there from the list's top bar when the screen was built ([[about]]). Issue [#19](https://github.com/shockrifle/loyscan/issues/19).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `CardListScreen.kt` (`CardListScreen`'s top bar): the Settings icon → `CardListDirections.toSettings` → `navigate(Settings)` while
  the list is current (`cardListDirections` in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt`). It was a no-op until
  #19.
- `SettingsScreen.kt`: the screen; route `Settings`, `SettingsDirections.toBack` → `navigateUp()` and
  `SettingsDirections.toAbout` → `navigate(About)`, each only while Settings is current (`settingsDirections` in
  `app/src/main/java/app/bdaniel/loyscan/Navigation.kt`); registered in `AppNavigation`
  (`app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`).

## Behavior

- A Back arrow and the title "Settings", then the app lock (#20): an "App lock" switch (while it is on, its note
  also says LoyScan is hidden in recent apps and screenshots are blocked) and, while it is on, a "Lock
  after" row that opens a dialog of four times ([[app-lock]]), a divider, then a "Back up and restore" section ("Export cards", "Import cards", and the
  last result under them; [[backup-and-restore]]) and a "Back up to Google" switch ([[google-backup]]), a divider, and "About" with the Info icon → [[about]].
- `SettingsScreen` takes its `SettingsViewModel`, the two system pickers and the phone's prompt (`Authenticator`,
  `LocalAuthenticator` from `MainActivity` by default) as parameters.
- The page scrolls, so every row stays reachable at a large font scale. Portrait on a phone, like every screen but the
  card ([[2026-10-28-portrait-on-phones]]).
- Texts are string resources in English and Hungarian (`settings`, `about`; [[add-a-string]]).

## Tests

- `SettingsScreenTest`: the About row calls `toAbout`, Back calls `toBack`, nothing clips at 2× font on a 320dp screen,
  in Hungarian every text is translated; the backup rows: [[backup-and-restore]], [[google-backup]]; the app lock's rows: [[app-lock]].
- `CardListScreenTest.theSettingsIcon_opensSettings`.
- `SettingsDirectionsTest`: Settings opens over the list, Back returns to it; About opens over Settings; a second tap
  opens one screen (#69).
- End to end: `AppNavigationTest.about_opensFromSettings_saysLoyScanIsNotAffiliated_andBackReturnsToSettings_thenTheList`.
